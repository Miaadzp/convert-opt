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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ir.miaad.optionheatmap.core.alerts.AlertEntry
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@Composable
fun AlertHistoryScreen(entries: List<AlertEntry>, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().background(MonitorColors.Dark).padding(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("تاریخچه هشدارها", color = MonitorColors.TextMain, fontSize = 17.sp)
            Button(onClick = onBack) { Text("بازگشت") }
        }
        if (entries.isEmpty()) Text("هنوز هشداری ثبت نشده است", color = MonitorColors.TextDim)
        else LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(entries, key = { it.id }) { e ->
                Column(Modifier.fillMaxWidth().background(MonitorColors.Light).padding(10.dp)) {
                    Text("${e.alert.code.value} | ${e.alert.text}", color = MonitorColors.TextMain, fontSize = 12.sp)
                    Text(SimpleDateFormat("yyyy/MM/dd HH:mm:ss", Locale.US)
                        .apply { timeZone = TimeZone.getTimeZone("Asia/Tehran") }
                        .format(Date(e.alert.timeMs)), color = MonitorColors.TextDim, fontSize = 10.sp)
                }
            }
        }
    }
}
