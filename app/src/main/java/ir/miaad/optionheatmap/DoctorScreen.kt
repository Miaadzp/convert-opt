package ir.miaad.optionheatmap

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ir.miaad.optionheatmap.core.archive.ArchiveDiagnosticsRepository
import ir.miaad.optionheatmap.core.archive.ArchiveDiagnosticsSnapshot
import ir.miaad.optionheatmap.core.archive.ArchiveOutboxCapacityPolicy
import ir.miaad.optionheatmap.core.archive.ArchiveOutboxDrainHealth
import ir.miaad.optionheatmap.core.diagnostics.DiagnosticEvent
import ir.miaad.optionheatmap.core.diagnostics.DiagnosticHealthLevel
import ir.miaad.optionheatmap.core.diagnostics.DiagnosticIssue
import ir.miaad.optionheatmap.core.diagnostics.DiagnosticSeverity
import ir.miaad.optionheatmap.core.diagnostics.DiagnosticStatusCenter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun DoctorScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val status by DiagnosticStatusCenter.status.collectAsStateWithLifecycle()
    val history by DiagnosticStatusCenter.history.collectAsStateWithLifecycle()
    var archiveLoading by remember { mutableStateOf(false) }
    var archiveText by remember { mutableStateOf<String?>(null) }
    var archiveError by remember { mutableStateOf<String?>(null) }

    val overall = when {
        !status.initialized -> "در حال بررسی"
        status.level == DiagnosticHealthLevel.BROKEN -> "اختلال"
        status.level == DiagnosticHealthLevel.DELAYED -> "نیازمند بررسی"
        status.level == DiagnosticHealthLevel.STOPPED -> "رصد خاموش"
        else -> "سالم"
    }
    val overallColor = when (status.level) {
        DiagnosticHealthLevel.BROKEN -> Color(0xFFE34B4B)
        DiagnosticHealthLevel.DELAYED -> Color(0xFFFFC247)
        DiagnosticHealthLevel.STOPPED -> Color(0xFFB7C9D8)
        DiagnosticHealthLevel.GOOD -> Color(0xFF35C878)
    }
    val resolved = history.filter { it.resolvedAtMs != null }

    LazyColumn(
        modifier = Modifier.fillMaxSize()
            .background(Color(0xFF0B1F33))
            .padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "header") {
            Row(
                Modifier.fillMaxWidth().padding(top = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "پزشک برنامه",
                    color = Color.White,
                    fontSize = 20.sp,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onBack) { Text("بازگشت") }
            }
        }

        item(key = "status") {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF16334D))) {
                Column(
                    Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text("وضعیت کلی: $overall", color = overallColor, fontSize = 18.sp)
                    val primary = status.primaryIssue
                    if (primary == null && status.initialized) {
                        Text("وضعیت عادی است.", color = Color.White, fontSize = 13.sp)
                    } else if (primary != null) {
                        Text(primary.title, color = severityColor(primary.severity), fontSize = 14.sp)
                        Text(primary.detail, color = Color.White, fontSize = 12.sp)
                        if (status.issues.size > 1) {
                            Text(
                                "${status.issues.size - 1} مورد دیگر نیز فعال است.",
                                color = Color(0xFFB7C9D8),
                                fontSize = 11.sp
                            )
                        }
                    }
                    Text(
                        "سوابق رفع‌شده فقط یک ساعت نگهداری می‌شوند.",
                        color = Color(0xFFB7C9D8),
                        fontSize = 11.sp
                    )
                }
            }
        }

        item(key = "active-title") {
            Text("مشکلات فعال", color = Color.White, fontSize = 16.sp)
        }
        if (status.issues.isEmpty()) {
            item(key = "active-empty") {
                Text("مورد فعالی شناسایی نشده است.", color = Color(0xFFB7C9D8))
            }
        } else {
            items(status.issues, key = { "active-${it.id}" }) { issue ->
                DoctorIssueCard(issue)
            }
        }

        item(key = "archive-title") {
            Text("ذخیره‌سازی و آرشیو", color = Color.White, fontSize = 16.sp)
        }
        item(key = "archive-check") {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF16334D))) {
                Column(
                    Modifier.fillMaxWidth().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "بررسی عمیق آرشیو فقط با درخواست شما اجرا می‌شود.",
                        color = Color(0xFFB7C9D8),
                        fontSize = 12.sp
                    )
                    Button(
                        enabled = !archiveLoading,
                        onClick = {
                            archiveLoading = true
                            archiveError = null
                            scope.launch {
                                try {
                                    val archive = withContext(Dispatchers.IO) {
                                        ArchiveDiagnosticsRepository.read(context)
                                    }
                                    archiveText = archiveSummary(archive)
                                } catch (error: Exception) {
                                    archiveError =
                                        "بررسی آرشیو ناموفق بود: ${error.message ?: "خطای نامشخص"}"
                                } finally {
                                    archiveLoading = false
                                }
                            }
                        }
                    ) {
                        Text(if (archiveLoading) "در حال بررسی..." else "بررسی عمیق آرشیو")
                    }
                    archiveText?.let { Text(it, color = Color.White, fontSize = 12.sp) }
                    archiveError?.let { Text(it, color = Color(0xFFFF7777), fontSize = 12.sp) }
                }
            }
        }

        item(key = "resolved-title") {
            Text("مشکلات رفع‌شده در یک ساعت اخیر", color = Color.White, fontSize = 16.sp)
        }
        if (resolved.isEmpty()) {
            item(key = "resolved-empty") {
                Text("سابقه‌ای ثبت نشده است.", color = Color(0xFFB7C9D8))
            }
        } else {
            items(resolved, key = { "resolved-${it.id}" }) { event ->
                DoctorEventCard(event)
            }
        }
        item(key = "bottom-space") {
            Column(Modifier.padding(bottom = 14.dp)) {}
        }
    }
}

@Composable
private fun DoctorIssueCard(issue: DiagnosticIssue) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF16334D)),
        shape = RoundedCornerShape(10.dp)
    ) {
        Column(
            Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(issue.title, color = severityColor(issue.severity), fontSize = 14.sp)
            Text(issue.component, color = Color(0xFFB7C9D8), fontSize = 11.sp)
            Text(issue.detail, color = Color.White, fontSize = 12.sp)
        }
    }
}

@Composable
private fun DoctorEventCard(event: DiagnosticEvent) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF16334D)),
        shape = RoundedCornerShape(10.dp)
    ) {
        Column(
            Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(event.title, color = severityColor(event.severity), fontSize = 14.sp)
            Text(event.component, color = Color(0xFFB7C9D8), fontSize = 11.sp)
            Text(event.detail, color = Color.White, fontSize = 12.sp)
            Text(
                "شروع: ${event.startedAtMs.doctorTime()}",
                color = Color(0xFFB7C9D8),
                fontSize = 10.sp
            )
            event.resolvedAtMs?.let {
                Text("رفع شد: ${it.doctorTime()}", color = Color(0xFF75D69B), fontSize = 10.sp)
            }
        }
    }
}

private fun severityColor(severity: DiagnosticSeverity): Color = when (severity) {
    DiagnosticSeverity.ERROR -> Color(0xFFFF7777)
    DiagnosticSeverity.WARNING -> Color(0xFFFFC247)
    DiagnosticSeverity.INFO -> Color(0xFF8CC8FF)
}

private fun Long.doctorTime(): String =
    SimpleDateFormat("yyyy/MM/dd HH:mm:ss", Locale.US).format(Date(this))

private fun archiveSummary(archive: ArchiveDiagnosticsSnapshot): String {
    val nowMs = System.currentTimeMillis()
    val drainHealth = ArchiveDiagnosticsRepository.outboxDrainHealth(
        archive.pendingCount,
        archive.drainRuntime,
        nowMs
    )
    val integrityLabel = if (archive.dataIntegrity.isHealthy) "سالم" else "ناسالم"
    val drainLabel = when (drainHealth) {
        ArchiveOutboxDrainHealth.IDLE -> "صف خالی"
        ArchiveOutboxDrainHealth.WAITING_FOR_WORKER -> "در انتظار شروع تخلیه"
        ArchiveOutboxDrainHealth.ACTIVE -> "فعال"
        ArchiveOutboxDrainHealth.STOPPED_WITH_PENDING -> "متوقف با رکورد معوق"
        ArchiveOutboxDrainHealth.STALLED -> "بدون پیشرفت"
    }
    return "سلامت پایگاه داده: $integrityLabel\n" +
        "تخلیه صف: $drainLabel\n" +
        "روزهای آرشیوشده: ${archive.archiveDayCount}\n" +
        "رکوردهای منتظر: ${archive.pendingCount}\n" +
        "مصرف صف: ${bytesLabel(archive.pendingBytes)} از " +
        bytesLabel(ArchiveOutboxCapacityPolicy.CAPACITY_BYTES)
}

private fun bytesLabel(value: Long): String =
    String.format(Locale.US, "%.1f MB", value / 1_000_000.0)
