package ir.miaad.optionheatmap.core.diagnostics

import android.content.Context
import android.net.Uri
import android.util.Log
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Executors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Writes timestamped diagnostics in hourly files and retains an exact rolling 1-hour window. */
object DiagnosticLog {
    private const val TAG = "OH-DIAG-File"
    private const val FILE_NAME = "optionheatmap-diagnostic.log"
    private const val HOURLY_PREFIX = "optionheatmap-diagnostic-"
    private const val RETENTION_HOURS = 1
    private const val RETENTION_MS = RETENTION_HOURS * 60L * 60L * 1_000L
    private const val HOUR_MS = 60L * 60L * 1_000L
    private val lock = Any()
    private val ioExecutor = Executors.newSingleThreadExecutor { task ->
        Thread(task, "diagnostic-io").apply { isDaemon = true }
    }
    @Volatile private var directory: File? = null
    private var initializedDirectoryPath: String? = null
    @Volatile private var crashHandlerInstalled = false

    fun initialize(context: Context) {
        val appContext = context.applicationContext
        val target = File(appContext.filesDir, "diagnostics")
        directory = target
        ioExecutor.execute {
            synchronized(lock) {
                if (!target.exists() && !target.mkdirs()) {
                    Log.e(TAG, "Could not create diagnostics directory")
                    return@synchronized
                }
                val firstInitialization = initializedDirectoryPath != target.absolutePath
                initializedDirectoryPath = target.absolutePath
                DiagnosticEventStore.initialize(appContext)
                if (firstInitialization) {
                    migrateLegacyLogsLocked(target, System.currentTimeMillis())
                    pruneExpiredLocked(target, System.currentTimeMillis())
                    appendLocked("INFO", TAG, "DIAGNOSTIC_SESSION_START appVersion=1.0 retentionHours=$RETENTION_HOURS")
                }
            }
        }
        installCrashHandler()
    }

    fun i(tag: String, message: String) {
        Log.i(tag, message)
        append("INFO", tag, message)
    }

    fun w(tag: String, message: String) {
        Log.w(tag, message)
        append("WARN", tag, message)
    }

    fun e(tag: String, message: String, error: Throwable? = null) {
        Log.e(tag, message, error)
        val detail = if (error == null) message else "$message\n${Log.getStackTraceString(error)}"
        append("ERROR", tag, detail)
        ioExecutor.execute {
            DiagnosticEventStore.recordOccurrence(
                DiagnosticIssue(
                    id = "log.error",
                    component = tag,
                    severity = DiagnosticSeverity.ERROR,
                    title = message.take(180),
                    detail = detail.take(4_000)
                )
            )
        }
    }

    fun stackTrace(error: Throwable): String = Log.getStackTraceString(error)

    /** Exports every diagnostic record whose timestamp falls inside the last 1 hour. */
    suspend fun export(context: Context, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        try {
            val snapshot = synchronized(lock) {
                val target = directory ?: File(context.applicationContext.filesDir, "diagnostics")
                if (!target.exists()) return@withContext false
                val now = System.currentTimeMillis()
                val cutoff = now - RETENTION_MS
                pruneExpiredLocked(target, now)
                val retainedLines = ArrayList<String>()
                val files = target.listFiles()
                    ?.filter { it.isFile && parseHourStart(it.name) != null }
                    ?.sortedBy { it.name }
                    .orEmpty()
                files.forEach { file ->
                    var includeCurrentRecord = false
                    file.forEachLine(Charsets.UTF_8) { line ->
                        val timestamp = parseLineTimestamp(line)
                        if (timestamp != null) includeCurrentRecord = timestamp >= cutoff
                        if (includeCurrentRecord) retainedLines.add(line)
                    }
                }
                val eventPattern = Regex(" (INFO|WARN|ERROR)/([^:]+): ")
                val counts = retainedLines.mapNotNull { line ->
                    eventPattern.find(line)?.let { "${it.groupValues[1]}/${it.groupValues[2]}" }
                }.groupingBy { it }.eachCount()
                val output = StringBuilder()
                output.append("OptionHeatmap diagnostic report\n")
                output.append("retentionHours=$RETENTION_HOURS\n")
                output.append("generatedAt=${formatTimestamp(now)}\n")
                output.append("windowStart=${formatTimestamp(cutoff)}\n")
                output.append("totalEvents=${counts.values.sum()}\n")
                output.append("severitySummary:\n")
                if (counts.isEmpty()) {
                    output.append("  no diagnostic events in retention window\n")
                } else {
                    counts.toSortedMap().forEach { (component, count) ->
                        output.append("  $component=$count\n")
                    }
                }
                output.append("\n---- chronological events ----\n")
                retainedLines.forEach { output.append(it).append('\n') }
                output.toString()
            }
            context.contentResolver.openOutputStream(uri, "wt")?.bufferedWriter(Charsets.UTF_8)?.use {
                it.write(snapshot)
            } ?: return@withContext false
            true
        } catch (error: Exception) {
            Log.e(TAG, "Diagnostic export failed", error)
            false
        }
    }

    private fun append(level: String, tag: String, message: String) {
        ioExecutor.execute {
            synchronized(lock) { appendLocked(level, tag, message) }
        }
    }

    private fun appendLocked(level: String, tag: String, message: String) {
        val target = directory ?: return
        try {
            val now = System.currentTimeMillis()
            pruneExpiredLocked(target, now)
            val file = File(target, "$HOURLY_PREFIX${hourKey(now)}.log")
            file.appendText("${formatTimestamp(now)} $level/$tag: $message\n", Charsets.UTF_8)
        } catch (error: IOException) {
            Log.e(TAG, "Could not write diagnostic log", error)
        } catch (error: SecurityException) {
            Log.e(TAG, "No permission to write diagnostic log", error)
        }
    }

    private fun pruneExpiredLocked(target: File, now: Long) {
        val cutoff = now - RETENTION_MS
        target.listFiles()?.forEach { file ->
            val hourStart = parseHourStart(file.name)
            if (hourStart != null && hourStart + HOUR_MS <= cutoff) {
                if (!file.delete()) Log.w(TAG, "Could not delete expired diagnostic file: ${file.name}")
            }
        }
    }

    /** Migrates the old single-file and one-backup format without dropping multiline stack traces. */
    private fun migrateLegacyLogsLocked(target: File, now: Long) {
        val cutoff = now - RETENTION_MS
        listOf(File(target, "$FILE_NAME.1"), File(target, FILE_NAME)).forEach { source ->
            if (!source.isFile) return@forEach
            var recordTimestamp: Long? = null
            var record = StringBuilder()
            fun flushRecord() {
                val timestamp = recordTimestamp
                if (timestamp != null && timestamp >= cutoff && record.isNotEmpty()) {
                    val destination = File(target, "$HOURLY_PREFIX${hourKey(timestamp)}.log")
                    destination.appendText(record.toString().trimEnd() + "\n", Charsets.UTF_8)
                }
                recordTimestamp = null
                record = StringBuilder()
            }
            try {
                source.forEachLine(Charsets.UTF_8) { line ->
                    val timestamp = parseLineTimestamp(line)
                    if (timestamp != null) {
                        flushRecord()
                        recordTimestamp = timestamp
                        record.append(line)
                    } else if (record.isNotEmpty()) {
                        record.append('\n').append(line)
                    }
                }
                flushRecord()
                if (!source.delete()) Log.w(TAG, "Could not remove migrated legacy log: ${source.name}")
            } catch (error: Exception) {
                Log.e(TAG, "Could not migrate legacy diagnostic log: ${source.name}", error)
            }
        }
    }

    private fun hourKey(timestamp: Long): String =
        SimpleDateFormat("yyyyMMdd-HH", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("Asia/Tehran") }
            .format(Date(timestamp))

    private fun parseHourStart(name: String): Long? {
        if (!name.startsWith(HOURLY_PREFIX) || !name.endsWith(".log")) return null
        val key = name.removePrefix(HOURLY_PREFIX).removeSuffix(".log")
        return runCatching {
            SimpleDateFormat("yyyyMMdd-HH", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("Asia/Tehran")
                isLenient = false
            }.parse(key)?.time
        }.getOrNull()
    }

    private fun formatTimestamp(timestamp: Long): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("Asia/Tehran") }
            .format(Date(timestamp))

    private fun parseLineTimestamp(line: String): Long? {
        val token = line.substringBefore(' ')
        return runCatching {
            SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", Locale.US).apply {
                isLenient = false
            }.parse(token)?.time
        }.getOrNull()
    }

    private fun installCrashHandler() {
        if (crashHandlerInstalled) return
        synchronized(lock) {
            if (crashHandlerInstalled) return
            val previous = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, error ->
                e("OH-CRASH", "UNCAUGHT_EXCEPTION thread=${thread.name}", error)
                previous?.uncaughtException(thread, error)
            }
            crashHandlerInstalled = true
        }
    }
}
