package ir.miaad.optionheatmap.core.calendar

import android.content.Context
import android.content.SharedPreferences
import ir.miaad.optionheatmap.core.diagnostics.DiagnosticLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

data class JalaliDate(val year: Int, val month: Int, val day: Int) {
    fun key(): String = String.format(Locale.US, "%04d/%02d/%02d", year, month, day)
}

data class CalendarUiState(
    val officialHolidays: Set<String> = emptySet(),
    val manualOverrides: Map<String, Boolean> = emptyMap(),
    val version: String = "نامشخص",
    val lastUpdatedMs: Long = 0L,
    val updating: Boolean = false,
    val message: String = ""
)

object WorkCalendarRepository {
    private const val PREFS = "work_calendar"
    private const val OFFICIAL_KEY = "official_holidays_by_year"
    private const val MANUAL_KEY = "manual_overrides"
    private const val VERSION_KEY = "version"
    private const val UPDATED_KEY = "updated_at"
    private const val MANIFEST_URL =
        "https://raw.githubusercontent.com/Miaadzp/convert-opt-calendar/main/calendar/manifest.json"
    private const val TAG = "OH-CALENDAR"
    private val lock = Any()
    private val updateMutex = Mutex()
    private var preferences: SharedPreferences? = null
    private val mutableState = MutableStateFlow(CalendarUiState())
    val state: StateFlow<CalendarUiState> = mutableState.asStateFlow()

    fun initialize(context: Context) = synchronized(lock) {
        if (preferences != null) return@synchronized
        preferences = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val prefs = preferences!!
        val officialByYear = readOfficial(prefs.getString(OFFICIAL_KEY, null))
        val manual = readManual(prefs.getString(MANUAL_KEY, null))
        mutableState.value = CalendarUiState(
            officialHolidays = officialByYear.values.flatten().toSet(),
            manualOverrides = manual,
            version = prefs.getString(VERSION_KEY, "نسخه اولیه") ?: "نسخه اولیه",
            lastUpdatedMs = prefs.getLong(UPDATED_KEY, 0L)
        )
        val bundledCalendar = runCatching {
            val json = context.applicationContext.assets.open("calendar/1405.json")
                .bufferedReader(Charsets.UTF_8).use { JSONObject(it.readText()) }
            val year = json.getInt("year")
            val version = json.optString("sourceDataVersion").takeIf { it.isNotBlank() }
                ?: "1405.2.2"
            Triple(year, validateYearFile(json, year), version)
        }.onFailure {
            DiagnosticLog.e(TAG, "Bundled calendar asset could not be loaded", it)
        }.getOrNull()

        if (bundledCalendar != null &&
            (officialByYear.isEmpty() ||
                isVersionOlder(prefs.getString(VERSION_KEY, null), bundledCalendar.third))
        ) {
            // Replace an older persisted holiday list with the newer bundled calendar,
            // even when the device is offline. Manual overrides and the last successful
            // internet-check timestamp remain untouched.
            val seeded = officialByYear.toMutableMap().apply {
                put(bundledCalendar.first, bundledCalendar.second)
            }
            val lastSuccessfulCheck = prefs.getLong(UPDATED_KEY, 0L)
            saveOfficial(seeded, bundledCalendar.third, lastSuccessfulCheck)
            mutableState.value = mutableState.value.copy(
                officialHolidays = seeded.values.flatten().toSet(),
                version = bundledCalendar.third,
                lastUpdatedMs = lastSuccessfulCheck,
                message = "تقویم جدید ۱۴۰۵ از حافظه داخلی بارگذاری شد"
            )
        }
    }

    private val tehranZone = ZoneId.of("Asia/Tehran")

    fun currentJalaliDate(): JalaliDate = jalaliDateAt(System.currentTimeMillis())

    /** Jalali date for an absolute timestamp, using the repository's Tehran date conversion. */
    fun jalaliDateAt(epochMs: Long): JalaliDate = jalaliDate(epochMs)

    /** Tehran-local date/time for archive and market-session calculations. */
    fun tehranDateTimeAt(epochMs: Long): ZonedDateTime =
        Instant.ofEpochMilli(epochMs).atZone(tehranZone)

    fun monthLength(year: Int, month: Int): Int = JalaliConverter.monthLength(year, month)

    /** Number of blank cells before day 1 when Saturday is the first column. */
    fun firstWeekdayOffset(year: Int, month: Int): Int {
        val javaDay = JalaliConverter.toGregorian(year, month, 1).dayOfWeek.value
        return (javaDay + 1) % 7
    }

    fun isWeekend(date: JalaliDate): Boolean {
        val day = JalaliConverter.toGregorian(date.year, date.month, date.day).dayOfWeek.value
        return day == 4 || day == 5 // Thursday and Friday
    }

    fun hasYear(year: Int): Boolean = state.value.officialHolidays.any { it.startsWith("$year/") }

    fun isOfficialHoliday(date: JalaliDate): Boolean = state.value.officialHolidays.contains(date.key())

    fun isHoliday(date: JalaliDate): Boolean {
        if (isWeekend(date)) return true
        return state.value.manualOverrides[date.key()] ?: isOfficialHoliday(date)
    }

    /** True only when this Tehran-local Jalali year has a valid loaded holiday calendar. */
    fun isTradingDay(date: JalaliDate = currentJalaliDate()): Boolean {
        if (isWeekend(date)) return false
        val current = state.value
        val hasValidYear = current.officialHolidays.any { it.startsWith("${date.year}/") }
        if (!hasValidYear) return false
        val holiday = current.manualOverrides[date.key()] ?: current.officialHolidays.contains(date.key())
        return !holiday
    }

    /** Existing manual choice is removed; otherwise the opposite of the official state is stored. */
    suspend fun toggleManualOverride(date: JalaliDate): Boolean = withContext(Dispatchers.IO) {
        synchronized(lock) {
            if (isWeekend(date)) return@synchronized false
            val current = mutableState.value
            val updated = current.manualOverrides.toMutableMap()
            if (updated.containsKey(date.key())) updated.remove(date.key())
            else updated[date.key()] = !current.officialHolidays.contains(date.key())
            val manualJson = JSONObject()
            updated.forEach { (key, value) -> manualJson.put(key, value) }
            val saved = preferences?.edit()?.putString(MANUAL_KEY, manualJson.toString())?.commit() ?: false
            if (saved) mutableState.value = current.copy(manualOverrides = updated, message = "تغییر دستی ذخیره شد")
            saved
        }
    }

    fun isMarketWindowOpen(now: ZonedDateTime = ZonedDateTime.now(tehranZone)): Boolean {
        if (now.hour * 3600 + now.minute * 60 + now.second < 8 * 3600 + 44 * 60) return false
        if (now.hour * 3600 + now.minute * 60 + now.second >= 13 * 3600) return false
        val date = jalaliDate(now.toInstant().toEpochMilli())
        if (isWeekend(date)) return false
        val current = state.value
        if (date.year !in current.officialHolidays.mapNotNull { it.substringBefore('/').toIntOrNull() }.toSet()) {
            return false
        }
        return !(current.manualOverrides[date.key()] ?: current.officialHolidays.contains(date.key()))
    }

    suspend fun updateFromInternet() = updateMutex.withLock {
        mutableState.value = mutableState.value.copy(updating = true, message = "در حال بررسی نسخه تقویم...")
        try {
            val result: Triple<MutableMap<Int, List<String>>, String, Long>? = withContext(Dispatchers.IO) {
                val manifest = JSONObject(downloadText(MANIFEST_URL))
                require(manifest.optInt("schemaVersion") == 1) { "نسخه ساختار manifest پشتیبانی نمی‌شود" }
                val version = manifest.optString("version").takeIf { it.isNotBlank() }
                    ?: throw IllegalArgumentException("نسخه تقویم در manifest مشخص نیست")
                if (version == mutableState.value.version) return@withContext null
                val years = manifest.optJSONArray("years") ?: throw IllegalArgumentException("فهرست سال‌ها موجود نیست")
                val merged = readOfficial(preferences?.getString(OFFICIAL_KEY, null)).toMutableMap()
                for (i in 0 until years.length()) {
                    val item = years.getJSONObject(i)
                    val year = item.getInt("year")
                    val file = item.getString("file")
                    require(file.matches(Regex("^$year\\.json$"))) { "نام فایل سال نامعتبر است" }
                    val expectedHash = item.getString("sha256").lowercase()
                    val bytes = downloadBytes("https://raw.githubusercontent.com/Miaadzp/convert-opt-calendar/main/calendar/$file")
                    val actualHash = sha256(bytes)
                    require(actualHash == expectedHash) { "اعتبارسنجی SHA-256 فایل $file ناموفق بود" }
                    val yearJson = JSONObject(String(bytes, Charsets.UTF_8))
                    merged[year] = validateYearFile(yearJson, year)
                }
                require(merged.isNotEmpty()) { "هیچ سال معتبری در تقویم وجود ندارد" }
                Triple(merged, version, System.currentTimeMillis())
            }
            if (result == null) {
                val checkedAt = System.currentTimeMillis()
                val saved = withContext(Dispatchers.IO) {
                    preferences?.edit()?.putLong(UPDATED_KEY, checkedAt)?.commit() ?: false
                }
                mutableState.value = mutableState.value.copy(
                    lastUpdatedMs = if (saved) checkedAt else mutableState.value.lastUpdatedMs,
                    updating = false,
                    message = if (saved) "تقویم به‌روز است" else "تقویم به‌روز است؛ ثبت زمان بررسی ناموفق بود"
                )
                return@withLock
            }
            withContext(Dispatchers.IO) {
                saveOfficial(result.first, result.second, result.third)
            }
            mutableState.value = mutableState.value.copy(
                officialHolidays = result.first.values.flatten().toSet(),
                version = result.second,
                lastUpdatedMs = result.third,
                updating = false,
                message = "تقویم با موفقیت به‌روزرسانی شد"
            )
        } catch (error: Exception) {
            DiagnosticLog.e(TAG, "Calendar update failed; keeping previous valid data", error)
            mutableState.value = mutableState.value.copy(
                updating = false,
                message = "به‌روزرسانی ناموفق بود؛ آخرین تقویم معتبر حفظ شد: ${error.message.orEmpty()}"
            )
        }
    }

    private fun isVersionOlder(current: String?, target: String): Boolean {
        val currentParts = current?.split('.')?.map { it.toIntOrNull() } ?: return true
        val targetParts = target.split('.').map { it.toIntOrNull() }
        if (currentParts.isEmpty() || targetParts.isEmpty() ||
            currentParts.any { it == null } || targetParts.any { it == null }
        ) return true

        val left = currentParts.filterNotNull()
        val right = targetParts.filterNotNull()
        for (index in 0 until maxOf(left.size, right.size)) {
            val a = left.getOrElse(index) { 0 }
            val b = right.getOrElse(index) { 0 }
            if (a != b) return a < b
        }
        return false
    }

    private fun saveOfficial(years: Map<Int, List<String>>, version: String, updatedAt: Long) {
        val root = JSONObject()
        years.forEach { (year, dates) -> root.put(year.toString(), JSONArray(dates)) }
        val saved = preferences?.edit()
            ?.putString(OFFICIAL_KEY, root.toString())
            ?.putString(VERSION_KEY, version)
            ?.putLong(UPDATED_KEY, updatedAt)
            ?.commit() ?: false
        check(saved) { "ذخیره تقویم در حافظه داخلی ناموفق بود" }
    }

    private fun validateYearFile(json: JSONObject, expectedYear: Int): List<String> {
        require(json.optInt("schemaVersion") == 1) { "نسخه ساختار فایل تعطیلات نامعتبر است" }
        require(json.optInt("year") == expectedYear) { "سال فایل با manifest مطابقت ندارد" }
        val rows = json.optJSONArray("holidays") ?: throw IllegalArgumentException("فهرست تعطیلات موجود نیست")
        val dates = buildList {
            for (i in 0 until rows.length()) {
                val key = rows.optString(i)
                require(key.matches(Regex("^$expectedYear/(0[1-9]|1[0-2])/(0[1-9]|[12][0-9]|3[01])$"))) {
                    "تاریخ تعطیلی نامعتبر است: $key"
                }
                add(key)
            }
        }.distinct()
        require(dates.isNotEmpty()) { "فایل تعطیلات خالی است" }
        return dates
    }

    private fun readOfficial(raw: String?): Map<Int, List<String>> = runCatching {
        val json = JSONObject(raw ?: "{}")
        buildMap {
            json.keys().forEach { key ->
                val year = key.toIntOrNull() ?: return@forEach
                val rows = json.optJSONArray(key) ?: return@forEach
                put(year, buildList { for (i in 0 until rows.length()) add(rows.optString(i)) })
            }
        }
    }.getOrDefault(emptyMap())

    private fun readManual(raw: String?): Map<String, Boolean> = runCatching {
        val json = JSONObject(raw ?: "{}")
        buildMap { json.keys().forEach { put(it, json.optBoolean(it)) } }
    }.getOrDefault(emptyMap())

    private fun downloadText(url: String): String = String(downloadBytes(url), Charsets.UTF_8)

    private fun downloadBytes(url: String): ByteArray {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 8_000
            requestMethod = "GET"
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Cache-Control", "no-cache")
        }
        try {
            val code = connection.responseCode
            require(code in 200..299) { "HTTP $code هنگام دریافت تقویم" }
            val bytes = connection.inputStream.use { it.readBytes() }
            require(bytes.isNotEmpty() && bytes.size <= 1_000_000) { "اندازه فایل تقویم نامعتبر است" }
            return bytes
        } finally {
            connection.disconnect()
        }
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun jalaliDate(epochMs: Long): JalaliDate {
        val localDate = LocalDate.ofInstant(Instant.ofEpochMilli(epochMs), tehranZone)
        return JalaliConverter.fromGregorian(localDate)
    }
}

private object JalaliConverter {
    private val breaks = intArrayOf(-61, 9, 38, 199, 426, 686, 756, 818, 1111, 1181, 1210, 1635, 2060, 2097, 2192, 2262, 2324, 2394, 2456, 3178)
    private data class JalCal(val gy: Int, val march: Int, val leap: Int)

    fun monthLength(year: Int, month: Int): Int = when {
        month in 1..6 -> 31
        month in 7..11 -> 30
        month == 12 && jalCal(year).leap == 0 -> 30
        month == 12 -> 29
        else -> throw IllegalArgumentException("Invalid Jalali month: $month")
    }

    fun fromGregorian(date: LocalDate): JalaliDate {
        var year = date.year - 621
        val cal = jalCal(year)
        val firstFarvardin = g2d(date.year, 3, cal.march)
        var dayOffset = (date.toEpochDay() + 2_440_588L).toInt() - firstFarvardin
        if (dayOffset >= 0) {
            if (dayOffset <= 185) {
                val month = 1 + div(dayOffset, 31)
                val day = mod(dayOffset, 31) + 1
                return JalaliDate(year, month, day)
            }
            dayOffset -= 186
        } else {
            year -= 1
            dayOffset += 179
            if (cal.leap == 1) dayOffset += 1
        }
        val month = 7 + div(dayOffset, 30)
        val day = mod(dayOffset, 30) + 1
        return JalaliDate(year, month, day)
    }

    fun toGregorian(year: Int, month: Int, day: Int): LocalDate {
        require(month in 1..12 && day in 1..monthLength(year, month)) { "Invalid Jalali date" }
        return LocalDate.ofEpochDay(j2d(year, month, day).toLong() - 2_440_588L)
    }

    private fun jalCal(jy: Int): JalCal {
        val gy = jy + 621
        var leapJ = -14
        var jp = breaks[0]
        var jump = 0
        for (i in 1 until breaks.size) {
            val jm = breaks[i]
            jump = jm - jp
            if (jy < jm) break
            leapJ += div(jump, 33) * 8 + div(mod(jump, 33), 4)
            jp = jm
        }
        var n = jy - jp
        leapJ += div(n, 33) * 8 + div(mod(n, 33) + 3, 4)
        if (mod(jump, 33) == 4 && jump - n == 4) leapJ++
        val leapG = div(gy, 4) - div((div(gy, 100) + 1) * 3, 4) - 150
        val march = 20 + leapJ - leapG
        if (jump - n < 6) n = n - jump + div(jump + 4, 33) * 33
        var leap = mod(mod(n + 1, 33) - 1, 4)
        if (leap == -1) leap = 4
        return JalCal(gy, march, leap)
    }

    private fun g2d(gy: Int, gm: Int, gd: Int): Int {
        val monthShift = div(gm - 8, 6)
        return div((gy + monthShift + 100100) * 1461, 4) +
            div(153 * mod(gm + 9, 12) + 2, 5) + gd - 34_840_408 -
            div(div(gy + 100100 + monthShift, 100) * 3, 4) + 752
    }

    private fun j2d(jy: Int, jm: Int, jd: Int): Int {
        val cal = jalCal(jy)
        return g2d(cal.gy, 3, cal.march) +
            (jm - 1) * 31 - div(jm, 7) * (jm - 7) + jd - 1
    }

    // Match jalaali-js integer division/remainder semantics (truncate toward zero).
    private fun div(a: Int, b: Int): Int = a / b
    private fun mod(a: Int, b: Int): Int = a % b
}
