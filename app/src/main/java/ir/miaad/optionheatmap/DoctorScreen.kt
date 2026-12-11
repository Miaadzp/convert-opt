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
import ir.miaad.optionheatmap.core.archive.ArchiveDatabase
import ir.miaad.optionheatmap.core.archive.ArchiveEngineType
import ir.miaad.optionheatmap.core.archive.ArchiveOutboxCapacityPolicy
import ir.miaad.optionheatmap.core.diagnostics.*

@Composable
fun DoctorScreen(currentIssues: List<DiagnosticIssue>, onBack: () -> Unit) {
    val context = LocalContext.current
    var history by remember { mutableStateOf(emptyList<DiagnosticEvent>()) }
    var archiveText by remember { mutableStateOf("در حال بررسی صف‌های آرشیو...") }
    var archiveError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(context, currentIssues) {
        DiagnosticEventStore.initialize(context)
        DiagnosticEventStore.updateActiveIssues(currentIssues)
        try {
            val dao = ArchiveDatabase.getInstance(context).archiveDao()
            val bytes = dao.sumPendingOutboxBytes()
            val lanes = ArchiveEngineType.values().map { it.name to dao.countPendingOutbox(it.name) }
            archiveText = "مصرف صف: ${bytesLabel(bytes)} از ${bytesLabel(ArchiveOutboxCapacityPolicy.CAPACITY_BYTES)}\n" +
                lanes.joinToString(" • ") { "${laneName(it.first)}: ${it.second}" }
            DiagnosticEventStore.resolve("archive.database.read")
            if (bytes >= ArchiveOutboxCapacityPolicy.WARNING_BYTES) {
                archiveError = "صف آرشیو به آستانه هشدار رسیده است."
                DiagnosticEventStore.report(DiagnosticIssue("archive.capacity.warning", "ذخیره‌سازی و آرشیو",
                    DiagnosticSeverity.WARNING, "ظرفیت صف آرشیو رو به تکمیل است", archiveError.orEmpty()))
            } else {
                archiveError = null
                DiagnosticEventStore.resolve("archive.capacity.warning")
            }
        } catch (error: Exception) {
            archiveError = "خواندن پایگاه داده آرشیو ناموفق بود: ${error.message ?: "خطای نامشخص"}"
            DiagnosticEventStore.report(
                DiagnosticIssue("archive.database.read", "ذخیره‌سازی و آرشیو", DiagnosticSeverity.ERROR,
                    "دسترسی به پایگاه داده آرشیو ناموفق است", archiveError.orEmpty())
            )
        }
        history = DiagnosticEventStore.snapshot()
    }

    val active = history.filter { it.resolvedAtMs == null }
    val resolved = history.filter { it.resolvedAtMs != null }
    val overall = when {
        active.any { it.severity == DiagnosticSeverity.ERROR } -> "اختلال"
        active.any { it.severity == DiagnosticSeverity.WARNING } -> "نیازمند بررسی"
        active.any { it.id == "monitoring.off" } -> "رصد خاموش"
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
                Text("وضعیت کلی: $overall", color = overallColor, fontSize = 18.sp)
                Text("مشکلات فعال: ${active.size}  •  سوابق ۷ روز اخیر: ${history.size}", color = Color.White, fontSize = 13.sp)
                Text("سوابق رفع‌شده پس از ۷ روز خودکار پاک می‌شوند.", color = Color(0xFFB7C9D8), fontSize = 11.sp)
            }
        }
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

private fun bytesLabel(value: Long): String =
    String.format(java.util.Locale.US, "%.1f MB", value / 1_000_000.0)

private fun laneName(value: String): String = when (value) {
    "FLOW_SHORT" -> "جریان کوتاه"
    "FLOW_MID" -> "جریان میانی"
    "SMART_MONEY_SHORT" -> "پول هوشمند کوتاه"
    else -> "پول هوشمند میانی"
}
