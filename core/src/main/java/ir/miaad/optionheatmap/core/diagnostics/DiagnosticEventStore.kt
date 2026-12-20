package ir.miaad.optionheatmap.core.diagnostics

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

enum class DiagnosticSeverity { INFO, WARNING, ERROR }

data class DiagnosticIssue(
    val id: String,
    val component: String,
    val severity: DiagnosticSeverity,
    val title: String,
    val detail: String
)

data class DiagnosticEvent(
    val id: String,
    val component: String,
    val severity: DiagnosticSeverity,
    val title: String,
    val detail: String,
    val startedAtMs: Long,
    val lastSeenAtMs: Long,
    val resolvedAtMs: Long?,
    /** Stable reason code; [id] identifies this particular active period. */
    val issueId: String = id
)

/**
 * Persists user-facing status transitions. Raw technical errors belong in
 * [DiagnosticLog] and must not be added here one occurrence at a time.
 */
object DiagnosticEventStore {
    private const val FILE_NAME = "structured-events.json"
    private const val RETENTION_HOURS = 1
    private const val RETENTION_MS = RETENTION_HOURS * 60L * 60L * 1_000L
    internal const val MAX_EVENTS = 200
    private const val TAG = "OH-DiagnosticStore"
    private val lock = Any()
    @Volatile private var file: File? = null
    private var readFailed = false

    fun initialize(context: Context) = synchronized(lock) {
        val directory = File(context.applicationContext.filesDir, "diagnostics")
        if (!directory.exists() && !directory.mkdirs()) {
            Log.e(TAG, "Could not create structured diagnostics directory")
            return@synchronized
        }
        val target = File(directory, FILE_NAME)
        if (file?.absolutePath != target.absolutePath) readFailed = false
        file = target
        val existing = readLocked(target)
        val retained = retainWindow(existing, System.currentTimeMillis())
        if (retained != existing) writeLocked(target, retained)
    }

    /**
     * Reconciles the complete active issue set. Repeating an unchanged issue is
     * a no-op; resolving and later reactivating it creates two distinct periods.
     */
    fun replaceActiveIssues(
        issues: List<DiagnosticIssue>,
        now: Long = System.currentTimeMillis()
    ): List<DiagnosticEvent> = synchronized(lock) {
        val target = file ?: return@synchronized emptyList()
        val existing = readLocked(target)
        val updated = reconcileEvents(existing, issues, now)
        if (updated != existing) writeLocked(target, updated)
        updated
    }

    fun snapshot(now: Long = System.currentTimeMillis()): List<DiagnosticEvent> = synchronized(lock) {
        val target = file ?: return@synchronized emptyList()
        val existing = readLocked(target)
        val retained = retainWindow(existing, now)
        if (retained != existing) writeLocked(target, retained)
        retained
    }

    internal fun reconcileEvents(
        existing: List<DiagnosticEvent>,
        activeIssues: List<DiagnosticIssue>,
        now: Long
    ): List<DiagnosticEvent> {
        val wanted = LinkedHashMap<String, DiagnosticIssue>()
        activeIssues.forEach { issue -> wanted.putIfAbsent(issue.id, issue) }

        val resolved = existing.filter { it.resolvedAtMs != null }.toMutableList()
        existing.filter { it.resolvedAtMs == null }
            .groupBy { it.issueId }
            .forEach { (issueId, periods) ->
                val currentPeriod = periods.maxByOrNull { it.startedAtMs } ?: return@forEach
                periods.filterNot { it.id == currentPeriod.id }.forEach { duplicate ->
                    resolved += duplicate.copy(lastSeenAtMs = now, resolvedAtMs = now)
                }

                val issue = wanted.remove(issueId)
                if (issue == null) {
                    resolved += currentPeriod.copy(lastSeenAtMs = now, resolvedAtMs = now)
                } else {
                    val metadataChanged =
                        currentPeriod.component != issue.component ||
                            currentPeriod.severity != issue.severity ||
                            currentPeriod.title != issue.title ||
                            currentPeriod.detail != issue.detail
                    if (metadataChanged) {
                        resolved += currentPeriod.copy(lastSeenAtMs = now, resolvedAtMs = now)
                        resolved += newEvent(issue, now)
                    } else {
                        resolved += currentPeriod
                    }
                }
            }

        wanted.values.forEach { issue ->
            resolved += newEvent(issue, now)
        }
        return retainWindow(resolved, now)
    }

    private fun newEvent(issue: DiagnosticIssue, now: Long) = DiagnosticEvent(
        id = "${issue.id}.${UUID.randomUUID()}",
        issueId = issue.id,
        component = issue.component,
        severity = issue.severity,
        title = issue.title,
        detail = issue.detail,
        startedAtMs = now,
        lastSeenAtMs = now,
        resolvedAtMs = null
    )

    private fun retainWindow(
        events: List<DiagnosticEvent>,
        now: Long
    ): List<DiagnosticEvent> {
        val cutoff = now - RETENTION_MS
        val active = events.filter { it.resolvedAtMs == null }
            .sortedByDescending { it.startedAtMs }
        val resolvedCapacity = (MAX_EVENTS - active.size).coerceAtLeast(0)
        val resolved = events.asSequence()
            .filter { event ->
                val resolvedAt = event.resolvedAtMs
                resolvedAt != null && maxOf(event.lastSeenAtMs, resolvedAt) >= cutoff
            }
            .sortedByDescending { it.resolvedAtMs }
            .take(resolvedCapacity)
            .toList()
        // Active problems are never hidden merely because they started over an hour ago.
        return (active + resolved).sortedByDescending { it.startedAtMs }
    }

    private fun readLocked(target: File): List<DiagnosticEvent> {
        if (!target.isFile) return emptyList()
        return runCatching {
            val bytes = AtomicFile(target).openRead().use { it.readBytes() }
            decodePayload(String(bytes, StandardCharsets.UTF_8))
        }.getOrElse {
            readFailed = true
            Log.e(
                TAG,
                "Could not read structured diagnostic history; writes are suspended to protect the existing file",
                it
            )
            emptyList()
        }
    }

    internal fun decodePayload(payload: String): List<DiagnosticEvent> {
        val array = JSONArray(payload)
        val events = ArrayList<DiagnosticEvent>(array.length())
        val seenIds = HashSet<String>()
        for (index in 0 until array.length()) {
            val item = array.opt(index) as? JSONObject
                ?: throw org.json.JSONException("Event at index $index is not an object")
            val id = requiredString(item, "id")
            val issueId = optionalString(item, "issueId") ?: id
            val component = requiredString(item, "component")
            val severityName = requiredString(item, "severity")
            val severity = runCatching { DiagnosticSeverity.valueOf(severityName) }
                .getOrElse {
                    throw org.json.JSONException("Invalid severity at index $index: $severityName")
                }
            val title = requiredString(item, "title")
            val detail = requiredString(item, "detail", allowBlank = true)
            val startedAtMs = requiredTimestamp(item, "startedAtMs")
            val lastSeenAtMs = requiredTimestamp(item, "lastSeenAtMs")
            if (!item.has("resolvedAtMs")) {
                throw org.json.JSONException("Missing resolvedAtMs at index $index")
            }
            val resolvedAtMs = if (item.isNull("resolvedAtMs")) null
                else requiredTimestamp(item, "resolvedAtMs")
            if (!seenIds.add(id)) {
                throw org.json.JSONException("Duplicate event id at index $index: $id")
            }
            events += DiagnosticEvent(
                id = id,
                issueId = issueId,
                component = component,
                severity = severity,
                title = title,
                detail = detail,
                startedAtMs = startedAtMs,
                lastSeenAtMs = lastSeenAtMs,
                resolvedAtMs = resolvedAtMs
            )
        }
        return events
    }

    private fun optionalString(item: JSONObject, name: String): String? =
        (item.opt(name) as? String)?.takeIf { it.isNotBlank() }

    private fun requiredString(
        item: JSONObject,
        name: String,
        allowBlank: Boolean = false
    ): String {
        val value = item.opt(name) as? String
            ?: throw org.json.JSONException("Missing or invalid string field: $name")
        if (!allowBlank && value.isBlank()) {
            throw org.json.JSONException("Blank required string field: $name")
        }
        return value
    }

    private fun requiredTimestamp(item: JSONObject, name: String): Long {
        val value = item.opt(name) as? Number
            ?: throw org.json.JSONException("Missing or invalid numeric field: $name")
        val timestamp = value.toLong()
        if (timestamp <= 0L || value.toDouble() != timestamp.toDouble()) {
            throw org.json.JSONException("Invalid timestamp field: $name")
        }
        return timestamp
    }

    private fun writeLocked(target: File, events: List<DiagnosticEvent>) {
        if (readFailed) {
            Log.e(
                TAG,
                "Structured diagnostic history was not changed because its existing file could not be read"
            )
            return
        }
        val payload = runCatching {
            val array = JSONArray()
            events.forEach { event ->
                array.put(JSONObject().apply {
                    put("id", event.id)
                    put("issueId", event.issueId)
                    put("component", event.component)
                    put("severity", event.severity.name)
                    put("title", event.title)
                    put("detail", event.detail)
                    put("startedAtMs", event.startedAtMs)
                    put("lastSeenAtMs", event.lastSeenAtMs)
                    put("resolvedAtMs", event.resolvedAtMs ?: JSONObject.NULL)
                })
            }
            array.toString().toByteArray(StandardCharsets.UTF_8)
        }.getOrElse {
            Log.e(TAG, "Could not serialize structured diagnostic history", it)
            return
        }

        val atomicFile = AtomicFile(target)
        var stream: java.io.FileOutputStream? = null
        try {
            stream = atomicFile.startWrite()
            stream.write(payload)
            atomicFile.finishWrite(stream)
        } catch (error: Exception) {
            stream?.let(atomicFile::failWrite)
            Log.e(TAG, "Could not persist structured diagnostic history", error)
        }
    }
}
