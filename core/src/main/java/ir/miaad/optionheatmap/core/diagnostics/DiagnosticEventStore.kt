package ir.miaad.optionheatmap.core.diagnostics

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.charset.StandardCharsets

enum class DiagnosticSeverity { INFO, WARNING, ERROR }
data class DiagnosticIssue(val id: String, val component: String, val severity: DiagnosticSeverity, val title: String, val detail: String)
data class DiagnosticEvent(
    val id: String, val component: String, val severity: DiagnosticSeverity,
    val title: String, val detail: String, val startedAtMs: Long,
    val lastSeenAtMs: Long, val resolvedAtMs: Long?
)

object DiagnosticEventStore {
    private const val FILE_NAME = "structured-events.json"
    private const val RETENTION_HOURS = 1
    private const val RETENTION_MS = RETENTION_HOURS * 60L * 60L * 1_000L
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
        pruneLocked(System.currentTimeMillis())
    }

    fun updateActiveIssues(issues: List<DiagnosticIssue>) = synchronized(lock) {
        val target = file ?: return@synchronized
        val now = System.currentTimeMillis()
        val events = readLocked(target).associateBy { it.id }.toMutableMap()
        val activeIds = issues.map { it.id }.toSet()
        issues.forEach { issue ->
            val oldActive = events[issue.id]?.takeIf { it.resolvedAtMs == null }
            events[issue.id] = DiagnosticEvent(
                issue.id, issue.component, issue.severity, issue.title, issue.detail,
                oldActive?.startedAtMs ?: now, now, null
            )
        }
        events.values.toList().forEach { event ->
            if (event.resolvedAtMs == null && !event.id.startsWith("archive.") && event.id !in activeIds) {
                events[event.id] = event.copy(resolvedAtMs = now)
            }
        }
        writeLocked(target, retainLocked(events.values, now))
    }

    fun report(issue: DiagnosticIssue) = synchronized(lock) {
        val target = file ?: return@synchronized
        val now = System.currentTimeMillis()
        val events = readLocked(target).associateBy { it.id }.toMutableMap()
        val oldActive = events[issue.id]?.takeIf { it.resolvedAtMs == null }
        events[issue.id] = DiagnosticEvent(
            issue.id, issue.component, issue.severity, issue.title, issue.detail,
            oldActive?.startedAtMs ?: now, now, null
        )
        writeLocked(target, retainLocked(events.values, now))
    }

    fun recordOccurrence(issue: DiagnosticIssue) = synchronized(lock) {
        val target = file ?: return@synchronized
        val now = System.currentTimeMillis()
        val events = readLocked(target).toMutableList()
        events += DiagnosticEvent(
            "${issue.id}.${java.util.UUID.randomUUID()}", issue.component, issue.severity,
            issue.title, issue.detail, now, now, now
        )
        writeLocked(target, retainLocked(events, now))
    }

    fun resolve(id: String) = synchronized(lock) {
        val target = file ?: return@synchronized
        val now = System.currentTimeMillis()
        val updated = readLocked(target).map {
            if (it.id == id && it.resolvedAtMs == null) it.copy(resolvedAtMs = now) else it
        }
        writeLocked(target, retainLocked(updated, now))
    }

    fun snapshot(): List<DiagnosticEvent> = synchronized(lock) {
        val target = file ?: return@synchronized emptyList()
        pruneLocked(System.currentTimeMillis())
        readLocked(target).sortedByDescending { it.startedAtMs }
    }

    private fun retainLocked(events: Collection<DiagnosticEvent>, now: Long): List<DiagnosticEvent> {
        val cutoff = now - RETENTION_MS
        return events.filter { maxOf(it.lastSeenAtMs, it.resolvedAtMs ?: 0L) >= cutoff }
    }

    private fun pruneLocked(now: Long) {
        val target = file ?: return
        writeLocked(target, retainLocked(readLocked(target), now))
    }

    private fun readLocked(target: File): List<DiagnosticEvent> {
        if (!target.isFile) return emptyList()
        return runCatching {
            val bytes = AtomicFile(target).openRead().use { it.readBytes() }
            decodePayload(String(bytes, StandardCharsets.UTF_8))
        }.getOrElse {
            readFailed = true
            Log.e(TAG, "Could not read structured diagnostic history; writes are suspended to protect the existing file", it)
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
            val component = requiredString(item, "component")
            val severityName = requiredString(item, "severity")
            val severity = runCatching { DiagnosticSeverity.valueOf(severityName) }
                .getOrElse { throw org.json.JSONException("Invalid severity at index $index: $severityName") }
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
                id, component, severity, title, detail,
                startedAtMs, lastSeenAtMs, resolvedAtMs
            )
        }
        return events
    }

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
            Log.e(TAG, "Structured diagnostic history was not changed because its existing file could not be read")
            return
        }
        val payload = runCatching {
            val array = JSONArray()
            events.forEach { event ->
                array.put(JSONObject().apply {
                    put("id", event.id)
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
