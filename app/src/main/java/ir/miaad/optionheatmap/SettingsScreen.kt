package ir.miaad.optionheatmap

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.Slider
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ir.miaad.optionheatmap.core.settings.AppSettings
import java.util.Locale

@Composable
fun SettingsScreen(settings: AppSettings, onSave: (AppSettings) -> Unit, onClose: () -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    var draft by remember(settings) { mutableStateOf(settings) }
    val labels = listOf("هشدارها", "اعلانات", "نمایش", "داده‌ها")
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("تنظیمات", fontSize = 18.sp)
            TextButton(onClick = onClose) { Text("بستن") }
        }
        TabRow(selectedTabIndex = tab) {
            labels.forEachIndexed { i, label -> Tab(selected = tab == i, onClick = { tab = i }, text = { Text(label, fontSize = 10.sp) }) }
        }
        when (tab) {
            0 -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SettingSlider("افت کوتاه‌مدت صف", "${draft.dropShortPct.toInt()}٪", draft.dropShortPct.toFloat(), 1f..50f) { draft = draft.copy(dropShortPct = it.toDouble()) }
                SettingSlider("افت از اوج یک دقیقه", "${draft.dropPeakPct.toInt()}٪", draft.dropPeakPct.toFloat(), 1f..100f) { draft = draft.copy(dropPeakPct = it.toDouble()) }
                SettingSlider("جهش حجم معاملات", String.format(Locale.US, "%.1fx", draft.volumeMultiple), draft.volumeMultiple.toFloat(), 1.1f..10f) { draft = draft.copy(volumeMultiple = it.toDouble()) }
                SettingSlider("فاصله تکرار", "${draft.cooldownMs / 1000} ثانیه", draft.cooldownMs / 1000f, 5f..120f) { draft = draft.copy(cooldownMs = (it * 1000).toLong()) }
            }
            1 -> Text("تنظیم اعلان، صدا و لرزش در بخش‌های بعدی فعال می‌شود.")
            2 -> Column {
                SettingSlider("تعداد هشدار قابل نمایش", "${draft.visibleAlertCount}", draft.visibleAlertCount.toFloat(), 1f..5f, 3) {
                    draft = draft.copy(visibleAlertCount = it.toInt().coerceIn(1, 5))
                }
                Text("سقف نمایش همیشه ۵ هشدار است.", fontSize = 11.sp)
            }
            else -> Text("تنظیمات داده‌ها در توسعه‌های آینده اضافه می‌شوند.")
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Button(onClick = { onSave(draft) }) { Text("ذخیره") }
        }
    }
}

@Composable
private fun SettingSlider(title: String, valueText: String, value: Float, range: ClosedFloatingPointRange<Float>, steps: Int = 0, onChange: (Float) -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, fontSize = 12.sp)
            Text(valueText, fontSize = 12.sp)
        }
        Slider(value = value.coerceIn(range), onValueChange = onChange, valueRange = range, steps = steps)
    }
}
