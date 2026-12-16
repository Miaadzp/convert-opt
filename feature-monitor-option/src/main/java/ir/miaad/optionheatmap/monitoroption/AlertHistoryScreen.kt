package ir.miaad.optionheatmap.monitoroption

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ir.miaad.optionheatmap.core.alerts.AlertEntry
import ir.miaad.optionheatmap.core.calendar.WorkCalendarRepository
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@Composable
fun AlertHistoryScreen(entries: List<AlertEntry>, onBack: () -> Unit) {
    val dayKeys = remember(entries) {
        entries.sortedByDescending { it.alert.timeMs }
            .map { WorkCalendarRepository.jalaliDateAt(it.alert.timeMs).key() }
            .distinct()
    }
    var selectedDayKey by remember { mutableStateOf<String?>(null) }
    val selectedIndex = dayKeys.indexOf(selectedDayKey).takeIf { it >= 0 } ?: 0
    val currentDayKey = dayKeys.getOrNull(selectedIndex)
    val selectedEntries = remember(entries, currentDayKey) {
        if (currentDayKey == null) emptyList()
        else entries.filter { WorkCalendarRepository.jalaliDateAt(it.alert.timeMs).key() == currentDayKey }
    }

    Column(Modifier.fillMaxSize().background(MonitorColors.Dark).padding(12.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("تاریخچه هشدارها", color = MonitorColors.TextMain, fontSize = 17.sp)
            Button(onClick = onBack) { Text("بازگشت") }
        }
        if (currentDayKey != null) {
            Text("تاریخ: $currentDayKey", color = MonitorColors.TextMain, fontSize = 13.sp)
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    enabled = selectedIndex > 0,
                    onClick = { selectedDayKey = dayKeys[selectedIndex - 1] }
                ) { Text("روز جدیدتر") }
                Text("${selectedIndex + 1} از ${dayKeys.size}", color = MonitorColors.TextDim, fontSize = 11.sp)
                Button(
                    enabled = selectedIndex < dayKeys.lastIndex,
                    onClick = { selectedDayKey = dayKeys[selectedIndex + 1] }
                ) { Text("روز قدیمی‌تر") }
            }
        }
        if (selectedEntries.isEmpty()) {
            Text("برای این بازه هشداری ثبت نشده است", color = MonitorColors.TextDim)
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(selectedEntries, key = { it.id }) { entry ->
                    Column(Modifier.fillMaxWidth().background(MonitorColors.Light).padding(10.dp)) {
                        Text(
                            "${entry.alert.code.value} | ${entry.alert.text}",
                            color = MonitorColors.TextMain,
                            fontSize = 12.sp
                        )
                        Text(
                            SimpleDateFormat("yyyy/MM/dd HH:mm:ss", Locale.US)
                                .apply { timeZone = TimeZone.getTimeZone("Asia/Tehran") }
                                .format(Date(entry.alert.timeMs)),
                            color = MonitorColors.TextDim,
                            fontSize = 10.sp
                        )
                    }
                }
            }
        }
    }
}
