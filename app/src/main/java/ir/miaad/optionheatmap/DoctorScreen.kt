package ir.miaad.optionheatmap

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ir.miaad.optionheatmap.core.archive.ArchiveDiagnosticsRepository
import ir.miaad.optionheatmap.core.archive.ArchiveOutboxCapacityPolicy
import ir.miaad.optionheatmap.core.diagnostics.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

@Composable
fun DoctorScreen(currentIssues: List<DiagnosticIssue>, onBack: () -> Unit) {
    val context = LocalContext.current
    var history by remember { mutableStateOf(emptyList<DiagnosticEvent>()) }
    var archiveText by remember { mutableStateOf("در حال بررسی صف‌های آرشیو...") }
    var archiveError by remember { mutableStateOf<String?>(null) }
    val monitoringOff = currentIssues.any { it.id == "monitoring.off" }

    LaunchedEffect(context, currentIssues) {
        while (isActive) {
            withContext(Dispatchers.IO) {
                DiagnosticEventStore.initialize(context)
                DiagnosticEventStore.updateActiveIssues(currentIssues)
            }

            if (monitoringOff) {
                archiveText = "رصد خاموش است"
                archiveError = null
            } else {
                try {
                    val archive = withContext(Dispatchers.IO) {
                        ArchiveDiagnosticsRepository.read(context)
                    }
                    val nowMs = System.currentTimeMillis()
                    val integrity = archive.dataIntegrity
                    val drainHealth = ArchiveDiagnosticsRepository.outboxDrainHealth(
                        archive.pendingCount, archive.drainRuntime, nowMs
                    )
                    val oldestAgeMs = archive.oldestPendingQueuedAtMs?.let { (nowMs - it).coerceAtLeast(0L) }
                    val integrityLabel = if (integrity.isHealthy) "سالم" else "ناسالم"
                    val drainLabel = when (drainHealth) {
                        ir.miaad.optionheatmap.core.archive.ArchiveOutboxDrainHealth.IDLE -> "صف خالی"
                        ir.miaad.optionheatmap.core.archive.ArchiveOutboxDrainHealth.WAITING_FOR_WORKER -> "در انتظار شروع تخلیه"
                        ir.miaad.optionheatmap.core.archive.ArchiveOutboxDrainHealth.ACTIVE -> "فعال"
                        ir.miaad.optionheatmap.core.archive.ArchiveOutboxDrainHealth.STOPPED_WITH_PENDING -> "متوقف با رکورد معوق"
                        ir.miaad.optionheatmap.core.archive.ArchiveOutboxDrainHealth.STALLED -> "بدون پیشرفت؛ احتمال گیرکردن"
                    }
                    archiveText = "سلامت پایگاه داده و آرشیو: $integrityLabel\\n" +
                        "روزهای آرشیوشده: ${archive.archiveDayCount} • خانه‌های دقیقه‌ای: ${archive.archiveMinuteCount}\\n" +
                        "آخرین روز آرشیوشده: ${archive.latestArchivedDayKey ?: "ندارد"}\\n" +
                        "تخلیه صف: $drainLabel\\n" +
                        "قدیمی‌ترین رکورد منتظر: ${oldestAgeMs?.let(::durationLabel) ?: "ندارد"}\\n" +
                        "مصرف صف: ${bytesLabel(archive.pendingBytes)} از ${bytesLabel(ArchiveOutboxCapacityPolicy.CAPACITY_BYTES)}\\n" +
                        archive.pendingCounts.entries.joinToString(" • ") { "${laneName(it.key)}: ${it.value}" } +
                        if (integrity.isHealthy) "" else "\\nمغایرت‌ها: FK=${integrity.foreignKeyViolations}، روز=${integrity.invalidDayRows}، دقیقه=${integrity.invalidMinuteRows}، تجمیع=${integrity.inconsistentMinuteAggregates}، رسید یتیم=${integrity.orphanReceipts}، SQLite=${integrity.sqliteIntegrity}"
                    withContext(Dispatchers.IO) {
                        DiagnosticEventStore.resolve("archive.database.read")
                        if (!integrity.isHealthy) {
                            DiagnosticEventStore.report(DiagnosticIssue(
                                "archive.integrity", "ذخیره‌سازی و آرشیو", DiagnosticSeverity.ERROR,
                                "سلامت اطلاعات آرشیو تأیید نشد",
                                "SQLite=${integrity.sqliteIntegrity}; foreignKeys=${integrity.foreignKeyViolations}; invalidDays=${integrity.invalidDayRows}; invalidMinutes=${integrity.invalidMinuteRows}; inconsistentAggregates=${integrity.inconsistentMinuteAggregates}; orphanReceipts=${integrity.orphanReceipts}"
                            ))
                        } else {
                            DiagnosticEventStore.resolve("archive.integrity")
                        }
                        when (drainHealth) {
                            ir.miaad.optionheatmap.core.archive.ArchiveOutboxDrainHealth.STOPPED_WITH_PENDING -> DiagnosticEventStore.report(DiagnosticIssue(
                                "archive.outbox.drain", "ذخیره‌سازی و آرشیو", DiagnosticSeverity.ERROR,
                                "فرایند تخلیه صف متوقف شده است", "رکوردهای معوق وجود دارند، اما Worker تخلیه فعال نیست."
                            ))
                            ir.miaad.optionheatmap.core.archive.ArchiveOutboxDrainHealth.STALLED -> DiagnosticEventStore.report(DiagnosticIssue(
                                "archive.outbox.drain", "ذخیره‌سازی و آرشیو", DiagnosticSeverity.ERROR,
                                "فرایند تخلیه صف پیشرفتی ندارد", "در چرخه فعال، بیش از دو فاصله تخلیه هیچ رکوردی پردازش نشده است."
                            ))
                            else -> DiagnosticEventStore.resolve("archive.outbox.drain")
                        }
                        if (archive.pendingBytes >= ArchiveOutboxCapacityPolicy.WARNING_BYTES) {
                            DiagnosticEventStore.report(DiagnosticIssue(
                                "archive.capacity.warning", "ذخیره‌سازی و آرشیو", DiagnosticSeverity.WARNING,
                                "ظرفیت صف آرشیو رو به تکمیل است", "صف آرشیو به آستانه هشدار رسیده است."
                            ))
                        } else {
                            DiagnosticEventStore.resolve("archive.capacity.warning")
                        }
                    }
                    archiveError = when {
                        !integrity.isHealthy -> "سلامت اطلاعات آرشیو نیازمند بررسی است."
                        drainHealth == ir.miaad.optionheatmap.core.archive.ArchiveOutboxDrainHealth.STOPPED_WITH_PENDING ||
                            drainHealth == ir.miaad.optionheatmap.core.archive.ArchiveOutboxDrainHealth.STALLED ->
                            "فرایند تخلیه صف متوقف شده یا پیشرفتی ندارد."
                        archive.pendingBytes >= ArchiveOutboxCapacityPolicy.WARNING_BYTES ->
                            "صف آرشیو به آستانه هشدار رسیده است."
                        else -> null
                    }
                } catch (error: Exception) {
                    archiveError = "خواندن پایگاه داده آرشیو ناموفق بود: ${error.message ?: "خطای نامشخص"}"
                    withContext(Dispatchers.IO) {
                        DiagnosticEventStore.report(DiagnosticIssue(
                            "archive.database.read", "ذخیره‌سازی و آرشیو", DiagnosticSeverity.ERROR,
                            "دسترسی به پایگاه داده آرشیو ناموفق است", archiveError.orEmpty()
                        ))
                    }
                }
            }

            history = withContext(Dispatchers.IO) { DiagnosticEventStore.snapshot() }
            delay(10_000L)
        }
    }

    val active = history.filter { it.resolvedAtMs == null }.let { events ->
        if (monitoringOff) events.filter { it.id == "monitoring.off" } else events
    }
    val resolved = history.filter { it.resolvedAtMs != null }
    val overall = when {
        monitoringOff -> "رصد خاموش"
        active.any { it.severity == DiagnosticSeverity.ERROR } -> "اختلال"
        active.any { it.severity == DiagnosticSeverity.WARNING } -> "نیازمند بررسی"
        else -> "سالم"
    }
    val overallColor = when (overall) {
        "اختلال" -> Color(0xFFE34B4B)
        "نیازمند بررسی" -> Color(0xFFFFC247)
        "رصد خاموش" -> Color(0xFFB7C9D8)
        else -> Color(0xFF35C878)
    }

    Column(
        Modifier.fillMaxSize().background(Color(0xFF0B1F33)).verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("پزشک برنامه", color = Color.White, fontSize = 20.sp, modifier = Modifier.weight(1f))
            TextButton(onClick = onBack) { Text("بازگشت") }
        }
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF16334D))) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(if (monitoringOff) "رصد خاموش است" else "وضعیت کلی: $overall", color = overallColor, fontSize = 18.sp)
                if (!monitoringOff) {
                    Text("مشکلات فعال: ${active.size}  •  سوابق ۷ روز اخیر: ${history.size}", color = Color.White, fontSize = 13.sp)
                    Text("سوابق رفع‌شده پس از ۷ روز خودکار پاک می‌شوند.", color = Color(0xFFB7C9D8), fontSize = 11.sp)
                }
            }
        }
        if (!monitoringOff) {
            Text("مشکلات فعال", color = Color.White, fontSize = 16.sp)
            if (active.isEmpty()) Text("مورد فعالی شناسایی نشده است.", color = Color(0xFFB7C9D8))
            active.forEach { DoctorEventCard(it) }
            Text("ذخیره‌سازی و آرشیو", color = Color.White, fontSize = 16.sp)
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF16334D))) {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    Text(archiveText, color = Color.White, fontSize = 13.sp)
                    archiveError?.let { Text(it, color = Color(0xFFFF7777), fontSize = 12.sp) }
                }
            }
        }
        Text("سوابق و مشکلات رفع‌شده", color = Color.White, fontSize = 16.sp)
        if (resolved.isEmpty()) Text("هنوز سابقه‌ای ثبت نشده است.", color = Color(0xFFB7C9D8))
        resolved.forEach { DoctorEventCard(it) }
    }
}

@Composable
private fun DoctorEventCard(event: DiagnosticEvent) {
    val color = when (event.severity) {
        DiagnosticSeverity.ERROR -> Color(0xFFFF7777)
        DiagnosticSeverity.WARNING -> Color(0xFFFFC247)
        DiagnosticSeverity.INFO -> Color(0xFF8CC8FF)
    }
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF16334D)), shape = RoundedCornerShape(10.dp)) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(event.title, color = color, fontSize = 14.sp)
            Text(event.component, color = Color(0xFFB7C9D8), fontSize = 11.sp)
            Text(event.detail, color = Color.White, fontSize = 12.sp)
            Text("شروع: ${event.startedAtMs.doctorTime()}", color = Color(0xFFB7C9D8), fontSize = 10.sp)
            Text("آخرین مشاهده: ${event.lastSeenAtMs.doctorTime()}", color = Color(0xFFB7C9D8), fontSize = 10.sp)
            event.resolvedAtMs?.let { Text("رفع شد: ${it.doctorTime()}", color = Color(0xFF75D69B), fontSize = 10.sp) }
        }
    }
}

private fun Long.doctorTime(): String =
    java.text.SimpleDateFormat("yyyy/MM/dd HH:mm:ss", java.util.Locale.US).format(java.util.Date(this))

private fun durationLabel(valueMs: Long): String {
    val seconds = valueMs / 1_000L
    val hours = seconds / 3_600L
    val minutes = (seconds % 3_600L) / 60L
    val remainingSeconds = seconds % 60L
    return when {
        hours > 0L -> "${hours}ساعت و ${minutes}دقیقه"
        minutes > 0L -> "${minutes}دقیقه و ${remainingSeconds}ثانیه"
        else -> "${remainingSeconds}ثانیه"
    }
}

private fun bytesLabel(value: Long): String =
    String.format(java.util.Locale.US, "%.1f MB", value / 1_000_000.0)

private fun laneName(value: String): String = when (value) {
    "FLOW_SHORT" -> "جریان کوتاه"
    "FLOW_MID" -> "جریان میانی"
    "SMART_MONEY_SHORT" -> "پول هوشمند کوتاه"
    else -> "پول هوشمند میانی"
}
