package ir.miaad.optionheatmap

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.sp
import ir.miaad.optionheatmap.core.notifications.AlertNotificationStatus
import ir.miaad.optionheatmap.core.alerts.AlertCatalog
import ir.miaad.optionheatmap.core.settings.AppSettings
import java.util.Locale

@Composable
fun SettingsScreen(
    settings: AppSettings,
    notificationStatus: AlertNotificationStatus,
    onOpenNotificationSettings: () -> Unit,
    onOpenCalendar: () -> Unit,
    onExportDiagnostic: () -> Unit,
    onSave: (AppSettings) -> Unit,
    onClose: () -> Unit
) {
    var tab by remember { mutableIntStateOf(0) }
    var draft by remember(settings) { mutableStateOf(settings) }
    var flowRefreshText by remember(settings.flowRefreshSeconds) { mutableStateOf(settings.flowRefreshSeconds.toString()) }
    var smartRefreshText by remember(settings.smartRefreshSeconds) { mutableStateOf(settings.smartRefreshSeconds.toString()) }
    var flowMidRefreshText by remember(settings.flowMidRefreshSeconds) { mutableStateOf(settings.flowMidRefreshSeconds.toString()) }
    var smartMidRefreshText by remember(settings.smartMidRefreshSeconds) { mutableStateOf(settings.smartMidRefreshSeconds.toString()) }
    val flowRefreshValue = flowRefreshText.toEnglishDigits().toIntOrNull()
    val smartRefreshValue = smartRefreshText.toEnglishDigits().toIntOrNull()
    val flowMidRefreshValue = flowMidRefreshText.toEnglishDigits().toIntOrNull()
    val smartMidRefreshValue = smartMidRefreshText.toEnglishDigits().toIntOrNull()
    val flowRefreshError = when {
        flowRefreshValue == null -> "عدد صحیح وارد کنید"
        flowRefreshValue !in 5..120 -> "مقدار مجاز: 5 تا 120 ثانیه"
        else -> null
    }
    val smartRefreshError = when {
        smartRefreshValue == null -> "عدد صحیح وارد کنید"
        smartRefreshValue !in 10..120 -> "مقدار مجاز: 10 تا 120 ثانیه"
        else -> null
    }
    val flowMidRefreshError = when {
        flowMidRefreshValue == null -> "عدد صحیح وارد کنید"
        flowMidRefreshValue !in 30..300 -> "مقدار مجاز: 30 تا 300 ثانیه"
        else -> null
    }
    val smartMidRefreshError = when {
        smartMidRefreshValue == null -> "عدد صحیح وارد کنید"
        smartMidRefreshValue !in 30..300 -> "مقدار مجاز: 30 تا 300 ثانیه"
        else -> null
    }
    val labels = listOf("هشدارها", "اعلانات", "نمایش", "داده‌ها", "Help")
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("تنظیمات", fontSize = 18.sp)
            TextButton(onClick = onClose) { Text("بستن") }
        }
        SettingSwitch("رصد روشن / خاموش", draft.monitoringRequested) {
            draft = draft.copy(monitoringRequested = it)
        }
        Button(onClick = onOpenCalendar, modifier = Modifier.fillMaxWidth()) {
            Text("تقویم تعطیلات")
        }
        Button(onClick = onExportDiagnostic, modifier = Modifier.fillMaxWidth()) {
            Text("ذخیره گزارش تشخیصی")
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
            1 -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("این گزینه‌ها فقط اعلان سیستمی را کنترل می‌کنند؛ تولید هشدار داخل اپ مستقل است.", fontSize = 11.sp)
                SettingSwitch("اعلان‌های سیستمی", draft.notificationsEnabled) { draft = draft.copy(notificationsEnabled = it) }
                SettingSwitch("افت صف خرید", draft.notifyQueueBuyDrop) { draft = draft.copy(notifyQueueBuyDrop = it) }
                SettingSwitch("افت صف فروش", draft.notifyQueueSellDrop) { draft = draft.copy(notifyQueueSellDrop = it) }
                SettingSwitch("تمام‌شدن صف", draft.notifyQueueGone) { draft = draft.copy(notifyQueueGone = it) }
                SettingSwitch("جهش حجم معاملات", draft.notifyVolumeSpike) { draft = draft.copy(notifyVolumeSpike = it) }
                SettingSwitch("صدای هشدار", draft.soundEnabled) { draft = draft.copy(soundEnabled = it) }
                SettingSwitch("لرزش هشدار", draft.vibrationEnabled) { draft = draft.copy(vibrationEnabled = it) }
                Text("صدا و لرزش مستقل از اعلان سیستمی و مستقل از یکدیگرند.", fontSize = 10.sp)
                Text(
                    if (notificationStatus.notificationsAllowed) "مجوز اعلان برنامه: فعال" else "مجوز اعلان برنامه: مسدود یا صادرنشده",
                    fontSize = 11.sp
                )
                Text(
                    if (notificationStatus.channelBlocked) "کانال هشدارها: مسدود در تنظیمات اندروید" else "کانال هشدارها: مسدود نیست",
                    fontSize = 11.sp
                )
                Button(onClick = onOpenNotificationSettings, modifier = Modifier.fillMaxWidth()) {
                    Text("تنظیمات اعلان اندروید")
                }
            }
            2 -> Column {
                SettingSlider("تعداد هشدار قابل نمایش", "${draft.visibleAlertCount}", draft.visibleAlertCount.toFloat(), 1f..5f, 3) {
                    draft = draft.copy(visibleAlertCount = it.toInt().coerceIn(1, 5))
                }
                Text("سقف نمایش همیشه ۵ هشدار است.", fontSize = 11.sp)
            }
            3 -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("فاصله اجرای مستقل موتورهای کوتاه", fontSize = 12.sp)
                OutlinedTextField(
                    value = flowRefreshText,
                    onValueChange = { flowRefreshText = it.filter(Char::isDigit) },
                    label = { Text("جریان سفارش (ثانیه)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    isError = flowRefreshError != null,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                flowRefreshError?.let { Text(it, color = androidx.compose.material3.MaterialTheme.colorScheme.error, fontSize = 10.sp) }
                OutlinedTextField(
                    value = smartRefreshText,
                    onValueChange = { smartRefreshText = it.filter(Char::isDigit) },
                    label = { Text("پول هوشمند (ثانیه)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    isError = smartRefreshError != null,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                smartRefreshError?.let { Text(it, color = androidx.compose.material3.MaterialTheme.colorScheme.error, fontSize = 10.sp) }
                Text("جریان سفارش: پیش‌فرض 10، محدوده 5 تا 120", fontSize = 10.sp)
                Text("پول هوشمند: پیش‌فرض 15، محدوده 10 تا 120", fontSize = 10.sp)
                Text("فاصله ثبت نمونه در موتورهای میان‌مدت", fontSize = 12.sp)
                OutlinedTextField(value = flowMidRefreshText, onValueChange = { flowMidRefreshText = it.filter(Char::isDigit) }, label = { Text("جریان سفارش میان‌مدت (ثانیه)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), isError = flowMidRefreshError != null, singleLine = true, modifier = Modifier.fillMaxWidth())
                flowMidRefreshError?.let { Text(it, color = androidx.compose.material3.MaterialTheme.colorScheme.error, fontSize = 10.sp) }
                OutlinedTextField(value = smartMidRefreshText, onValueChange = { smartMidRefreshText = it.filter(Char::isDigit) }, label = { Text("پول هوشمند میان‌مدت (ثانیه)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), isError = smartMidRefreshError != null, singleLine = true, modifier = Modifier.fillMaxWidth())
                smartMidRefreshError?.let { Text(it, color = androidx.compose.material3.MaterialTheme.colorScheme.error, fontSize = 10.sp) }
                Text("هر دو موتور میان‌مدت: پیش‌فرض 60، محدوده 30 تا 300", fontSize = 10.sp)
                Text("این فاصله فقط ثبت نمونه را تنظیم می‌کند؛ دریافت داده از موتور کوتاه است.", fontSize = 10.sp)
            }
            else -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("راهنمای کدهای هشدار", fontSize = 15.sp)
                AlertCatalog.definitions.forEach { definition ->
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(definition.code.value, fontSize = 13.sp)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("${definition.type} — ${definition.description}", fontSize = 11.sp)
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Button(
                enabled = flowRefreshError == null && smartRefreshError == null && flowMidRefreshError == null && smartMidRefreshError == null,
                onClick = {
                    onSave(draft.copy(
                        flowRefreshSeconds = requireNotNull(flowRefreshValue),
                        smartRefreshSeconds = requireNotNull(smartRefreshValue),
                        flowMidRefreshSeconds = requireNotNull(flowMidRefreshValue),
                        smartMidRefreshSeconds = requireNotNull(smartMidRefreshValue)
                    ))
                }
            ) { Text("ذخیره") }
        }
    }
}

@Composable
private fun SettingSwitch(title: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(title, fontSize = 12.sp)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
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


private fun String.toEnglishDigits(): String = map { char ->
    when (char) {
        in '۰'..'۹' -> '0' + (char - '۰')
        in '٠'..'٩' -> '0' + (char - '٠')
        else -> char
    }
}.joinToString("")
