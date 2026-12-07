package ir.miaad.optionheatmap.core.diagnostics

import android.content.Context
import android.net.Uri
import android.util.Log
import ir.miaad.optionheatmap.core.alerts.AlertEntry
import java.io.File
import java.io.IOException
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Writes app diagnostics to private storage; export uses Android document picker. */
object DiagnosticLog {
    private const val TAG = "OH-DIAG-File"
    private const val MAX_BYTES = 2L * 1024L * 1024L
    private const val FILE_NAME = "optionheatmap-diagnostic.log"
    private const val WINDOW_MS = 24L * 60L * 60L * 1000L
    private val lock = Any()
    @Volatile private var logFile: File? = null
    private val recordPattern = Regex("^(\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3}[+-]\\d{2}:\\d{2}) (INFO|WARN|ERROR)/([^:]+): ?(.*)$")
    private val tehranZone = ZoneId.of("Asia/Tehran")
    private val dateTimeFormat = DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm:ss", Locale.US).withZone(tehranZone)
    private fun formatTime(timestampMs: Long): String = dateTimeFormat.format(java.time.Instant.ofEpochMilli(timestampMs))

    private data class LogRecord(val timestampMs: Long, val level: String, val tag: String, val message: String)

    fun initialize(context: Context) {
        synchronized(lock) {
            val directory = File(context.applicationContext.filesDir, "diagnostics")
            if (!directory.exists() && !directory.mkdirs()) { Log.e(TAG, "Could not create diagnostics directory"); return }
            logFile = File(directory, FILE_NAME)
            appendLocked("INFO", TAG, "DIAGNOSTIC_SESSION_START appVersion=1.0")
        }
    }

    fun i(tag: String, message: String) { Log.i(tag, message); append("INFO", tag, message) }
    fun w(tag: String, message: String) { Log.w(tag, message); append("WARN", tag, message) }
    fun e(tag: String, message: String, error: Throwable? = null) {
        Log.e(tag, message, error)
        val detail = if (error == null) message else "$message\n${Log.getStackTraceString(error)}"
        append("ERROR", tag, detail)
    }
    fun stackTrace(error: Throwable): String = Log.getStackTraceString(error)

    fun export(context: Context, uri: Uri): Boolean {
        val source = synchronized(lock) { logFile } ?: File(context.applicationContext.filesDir, "diagnostics/$FILE_NAME")
        return try {
            if (!source.exists()) return false
            context.contentResolver.openOutputStream(uri, "wt")?.bufferedWriter(Charsets.UTF_8)?.use { writer ->
                synchronized(lock) { writer.write(source.readText(Charsets.UTF_8)) }
            } ?: return false
            true
        } catch (error: Exception) { Log.e(TAG, "Diagnostic export failed", error); false }
    }

    /** Exports every diagnostic and persisted alert record still available from the last 24 hours. */
    fun exportRecentReport(context: Context, uri: Uri, alerts: List<AlertEntry>): Boolean {
        return try {
            val now = System.currentTimeMillis()
            val from = now - WINDOW_MS
            val records = synchronized(lock) {
                val current = logFile ?: File(context.applicationContext.filesDir, "diagnostics/$FILE_NAME")
                val files = listOf(File(current.parentFile, "$FILE_NAME.1"), current)
                files.filter { it.isFile }.flatMap { readRecords(it) }
                    .filter { it.timestampMs in from..now }
                    .distinctBy { "${it.timestampMs}|${it.level}|${it.tag}|${it.message}" }
                    .sortedBy { it.timestampMs }
            }
            val recentAlerts = alerts.filter { it.alert.timeMs in from..now }.sortedBy { it.alert.timeMs }
            val html = buildReportHtml(records, recentAlerts, from, now)
            context.contentResolver.openOutputStream(uri, "wt")?.bufferedWriter(Charsets.UTF_8)?.use { it.write(html) } ?: return false
            true
        } catch (error: Exception) {
            Log.e(TAG, "24-hour report export failed", error)
            false
        }
    }

    private fun readRecords(file: File): List<LogRecord> {
        val result = mutableListOf<LogRecord>()
        var timestamp: Long? = null
        var level = ""
        var tag = ""
        val message = StringBuilder()
        fun flush() {
            val time = timestamp ?: return
            result += LogRecord(time, level, tag, message.toString())
            timestamp = null
            message.setLength(0)
        }
        file.forEachLine(Charsets.UTF_8) { line ->
            val match = recordPattern.matchEntire(line)
            if (match != null) {
                flush()
                timestamp = runCatching { OffsetDateTime.parse(match.groupValues[1]).toInstant().toEpochMilli() }.getOrNull()
                level = match.groupValues[2]
                tag = match.groupValues[3]
                message.append(match.groupValues[4])
            } else if (timestamp != null) {
                message.append('\n').append(line)
            }
        }
        flush()
        return result
    }

    private fun buildReportHtml(records: List<LogRecord>, alerts: List<AlertEntry>, from: Long, to: Long): String {
        val errors = records.count { it.level == "ERROR" }
        val warnings = records.count { it.level == "WARN" }
        val info = records.count { it.level == "INFO" }
        val logRows = records.asReversed().joinToString("") { record ->
            val tone = when (record.level) { "ERROR" -> "error"; "WARN" -> "warning"; else -> "info" }
            """<article class="entry"><div class="entry-head"><span class="pill $tone">${escapeHtml(record.level)}</span><time>${formatTime(record.timestampMs)}</time><b>${escapeHtml(record.tag)}</b></div><pre>${escapeHtml(record.message)}</pre></article>"""
        }
        val alertRows = alerts.asReversed().joinToString("") { entry ->
            """<article class="entry alert"><div class="entry-head"><span class="pill alert-pill">${escapeHtml(entry.alert.kind.name)}</span><time>${formatTime(entry.alert.timeMs)}</time><b>${escapeHtml(entry.alert.symbol)}</b></div><p>${escapeHtml(entry.alert.text)}</p></article>"""
        }
        val formatter = dateTimeFormat
        return """<!doctype html>
<html lang="fa" dir="rtl"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>گزارش جامع وضعیت برنامه</title><style>
:root{color-scheme:dark;--bg:#101722;--panel:#192433;--line:#2a394b;--text:#edf3fa;--muted:#9aaabd;--gold:#f3c957;--green:#42c995;--red:#ff6677;--orange:#f3a94e}
*{box-sizing:border-box}body{margin:0;background:linear-gradient(145deg,#101722,#172438);color:var(--text);font-family:Tahoma,"Segoe UI",sans-serif;line-height:1.8}
main{max-width:1000px;margin:32px auto;padding:0 18px}.hero{padding:28px;border:1px solid var(--line);border-radius:22px;background:linear-gradient(120deg,#1d3046,#182331);box-shadow:0 16px 40px #0005}
h1{font-size:25px;margin:0 0 8px;color:#fff}.sub{color:var(--muted);font-size:13px}.stats{display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:10px;margin:18px 0}
.stat{background:var(--panel);border:1px solid var(--line);border-radius:14px;padding:14px}.stat strong{display:block;font-size:23px}.stat span{font-size:12px;color:var(--muted)}
section{margin-top:24px}.section-title{display:flex;align-items:center;justify-content:space-between;margin-bottom:12px}h2{font-size:18px;margin:0}.count{color:var(--muted);font-size:12px}
.entry{background:var(--panel);border:1px solid var(--line);border-radius:13px;padding:13px 15px;margin:9px 0;overflow-wrap:anywhere}
.entry-head{display:flex;align-items:center;gap:10px;flex-wrap:wrap;font-size:12px;color:var(--muted)}.entry-head b{color:var(--text)}time{direction:ltr}
.pill{border-radius:20px;padding:2px 9px;font-weight:bold;font-size:10px}.error{background:#572b37;color:#ff9aa6}.warning{background:#503d25;color:#ffd18b}.info{background:#203e51;color:#9bdcff}.alert-pill{background:#4b4022;color:#ffe08a}
pre{white-space:pre-wrap;word-break:break-word;direction:ltr;text-align:left;font:12px/1.7 Consolas,monospace;color:#d7e1ed;margin:10px 0 0}
p{margin:8px 0 0}.empty{padding:22px;text-align:center;color:var(--muted);background:var(--panel);border:1px dashed var(--line);border-radius:13px}
.note{margin-top:22px;padding:13px 15px;border-right:3px solid var(--gold);background:#2b2b25;border-radius:8px;color:#d8d1b8;font-size:12px}
footer{text-align:center;color:var(--muted);font-size:11px;padding:24px}
@media(max-width:620px){main{margin:14px auto}.hero{padding:20px}.stats{grid-template-columns:repeat(2,minmax(0,1fr))}h1{font-size:21px}}
@media print{body{background:#fff;color:#111}.hero,.stat,.entry,.empty{background:#fff;color:#111;box-shadow:none;border-color:#ccc}.sub,.stat span,.count,.entry-head{color:#555}pre{color:#222}.note{background:#fff8e8;color:#333}}
</style></head><body><main>
<header class="hero"><h1>گزارش جامع وضعیت برنامه</h1><div class="sub">خلاصه گزارش‌های تشخیصی و هشدارهای ذخیره‌شده در ۲۴ ساعت اخیر</div>
<div class="sub">از ${formatTime(from)} تا ${formatTime(to)} · منطقه زمانی تهران</div></header>
<div class="stats">
<div class="stat"><strong>${records.length}</strong><span>رویداد تشخیصی</span></div>
<div class="stat"><strong style="color:var(--red)">${errors}</strong><span>خطا</span></div>
<div class="stat"><strong style="color:var(--orange)">${warnings}</strong><span>هشدار سیستمی</span></div>
<div class="stat"><strong style="color:var(--green)">${alerts.length}</strong><span>هشدار ثبت‌شده بازار</span></div>
</div>
<section><div class="section-title"><h2>گزارش‌های تشخیصی برنامه</h2><span class="count">${info} اطلاع‌رسانی · ${warnings} هشدار · ${errors} خطا</span></div>
${if (logRows.isBlank()) "<div class=\"empty\">در این بازه گزارش تشخیصی ذخیره‌شده‌ای پیدا نشد.</div>" else logRows}</section>
<section><div class="section-title"><h2>هشدارهای ثبت‌شده</h2><span class="count">${alerts.size} مورد</span></div>
${if (alertRows.isBlank()) "<div class=\"empty\">در این بازه هشداری ثبت نشده است.</div>" else alertRows}</section>
<div class="note">محدوده خروجی: فایل گزارش جاری و فایل چرخشی قبلی، به‌علاوه تاریخچه هشدارهای ذخیره‌شده. فایل تشخیصی برنامه سقف حجمی و چرخش محدود دارد؛ بنابراین اگر داده‌ای پیش‌تر بر اثر این محدودیت‌ها حذف شده باشد، امکان بازیابی آن در این گزارش وجود ندارد. تاریخچه هشدار نیز مطابق ظرفیت ذخیره‌سازی داخلی برنامه محدود است.</div>
<footer>Option Heatmap · گزارش فقط‌خواندنی · تولیدشده در ${formatter.format(Date(to))}</footer>
</main></body></html>"""
    }

    private fun escapeHtml(value: String): String = value
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;").replace("'", "&#39;")

    private fun append(level: String, tag: String, message: String) { synchronized(lock) { appendLocked(level, tag, message) } }
    private fun appendLocked(level: String, tag: String, message: String) {
        val file = logFile ?: return
        try {
            if (file.exists() && file.length() >= MAX_BYTES) {
                val previous = File(file.parentFile, "$FILE_NAME.1")
                if (previous.exists()) previous.delete()
                if (!file.renameTo(previous)) file.writeText("", Charsets.UTF_8)
            }
            val timestamp = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", Locale.US)
                .apply { timeZone = TimeZone.getTimeZone("Asia/Tehran") }.format(Date())
            file.appendText("$timestamp $level/$tag: $message\n", Charsets.UTF_8)
        } catch (error: IOException) { Log.e(TAG, "Could not write diagnostic log", error) }
    }
}
