package ir.miaad.optionheatmap

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ir.miaad.optionheatmap.core.calendar.JalaliDate
import ir.miaad.optionheatmap.core.calendar.WorkCalendarRepository
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private val calendarMonthNames = listOf(
    "فروردین", "اردیبهشت", "خرداد", "تیر", "مرداد", "شهریور",
    "مهر", "آبان", "آذر", "دی", "بهمن", "اسفند"
)
private val calendarWeekNames = listOf("شنبه", "یکشنبه", "دوشنبه", "سه‌شنبه", "چهارشنبه", "پنجشنبه", "جمعه")

@Composable
fun CalendarScreen(onBack: () -> Unit) {
    val state by WorkCalendarRepository.state.collectAsStateWithLifecycle()
    val today = remember { WorkCalendarRepository.currentJalaliDate() }
    val scope = rememberCoroutineScope()
    var year by remember { mutableIntStateOf(today.year) }
    var month by remember { mutableIntStateOf(today.month) }

    LaunchedEffect(Unit) { WorkCalendarRepository.updateFromInternet() }

    Column(
        Modifier.fillMaxSize().background(Color(0xFF1F2630)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("تقویم تعطیلات", color = Color.White, fontSize = 18.sp)
            TextButton(onClick = onBack) { Text("بازگشت") }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = {
                if (month == 1) { month = 12; year-- } else month--
            }) { Text("ماه قبل") }
            Text("${calendarMonthNames[month - 1]} $year", color = Color.White, fontSize = 16.sp)
            TextButton(onClick = {
                if (month == 12) { month = 1; year++ } else month++
            }) { Text("ماه بعد") }
        }
        if (!WorkCalendarRepository.hasYear(year)) {
            Text(
                "اطلاعات تعطیلات رسمی سال $year هنوز در تقویم محلی موجود نیست؛ پس از انتشار فایل سالانه، به‌روزرسانی را انجام بده.",
                color = Color(0xFFFFC56E),
                fontSize = 10.sp
            )
        }
        Row(Modifier.fillMaxWidth()) {
            calendarWeekNames.forEach { name ->
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(name, color = Color(0xFF9BA7B5), fontSize = 10.sp)
                }
            }
        }
        val count = WorkCalendarRepository.monthLength(year, month)
        val offset = WorkCalendarRepository.firstWeekdayOffset(year, month)
        val cells: List<Int?> = (List(offset) { null } + (1..count).map { it }).let { values ->
            values + List((7 - values.size % 7) % 7) { null }
        }
        cells.chunked(7).forEach { week ->
            Row(Modifier.fillMaxWidth()) {
                week.forEach { day ->
                    if (day == null) {
                        Spacer(Modifier.weight(1f).height(42.dp))
                    } else {
                        val date = JalaliDate(year, month, day)
                        val key = date.key()
                        val manual = state.manualOverrides[key]
                        val holiday = WorkCalendarRepository.isHoliday(date)
                        val weekend = WorkCalendarRepository.isWeekend(date)
                        val bg = when {
                            weekend || holiday -> Color(0xFF7A2933)
                            manual == false -> Color(0xFF245B55)
                            else -> Color(0xFF293541)
                        }
                        Box(
                            Modifier.weight(1f).padding(2.dp).height(42.dp)
                                .background(bg, RoundedCornerShape(6.dp))
                                .pointerInput(key) {
                                    awaitEachGesture {
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        val longPressed = withTimeoutOrNull(1_000L) {
                                            while (true) {
                                                val event = awaitPointerEvent()
                                                val pressed = event.changes.firstOrNull { it.id == down.id }?.pressed == true
                                                if (!pressed) return@withTimeoutOrNull false
                                            }
                                            false
                                        } == null
                                        if (longPressed) {
                                            scope.launch { WorkCalendarRepository.toggleManualOverride(date) }
                                            waitForUpOrCancellation()
                                        }
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(day.toString(), color = Color.White, fontSize = 13.sp)
                                if (manual != null) Text(if (manual) "تعطیل دستی" else "کاری دستی", color = Color(0xFFFFD66B), fontSize = 7.sp)
                                else if (holiday && !weekend) Text("تعطیل", color = Color(0xFFFFB7BD), fontSize = 7.sp)
                            }
                        }
                    }
                }
            }
        }
        Text("برای تغییر دستی، انگشت را ۱ ثانیه روی روزهای شنبه تا چهارشنبه نگه دار. لمس دوباره، تغییر دستی را حذف می‌کند.", color = Color(0xFFB7C0CC), fontSize = 10.sp)
        Text("نسخه: ${state.version}", color = Color(0xFFB7C0CC), fontSize = 11.sp)
        Text(
            if (state.lastUpdatedMs > 0) "آخرین بررسی موفق تقویم: " + SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("Asia/Tehran")
            }.format(Date(state.lastUpdatedMs)) else "زمان به‌روزرسانی آنلاین هنوز ثبت نشده",
            color = Color(0xFFB7C0CC), fontSize = 10.sp
        )
        if (state.message.isNotBlank()) Text(state.message, color = Color(0xFF9BA7B5), fontSize = 10.sp)
        Button(
            onClick = { scope.launch { WorkCalendarRepository.updateFromInternet() } },
            enabled = !state.updating,
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (state.updating) "در حال به‌روزرسانی..." else "به‌روزرسانی تقویم") }
    }
}
