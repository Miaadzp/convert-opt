package ir.miaad.optionheatmap.core.calendar

import android.content.Context
import android.content.SharedPreferences
import android.icu.util.Calendar
import android.icu.util.PersianCalendar
import android.icu.util.ULocale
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
import android.icu.util.TimeZone
import java.util.Locale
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
        "https://raw.githubusercontent.com/Miaadzp/convert-opt/lewis/calendar/manifest.json"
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
        if (officialByYear.isEmpty()) {
            runCatching {
                val json = context.applicationContext.assets.open("calendar/1405.json")
                    .bufferedReader(Charsets.UTF_8).use { JSONObject(it.readText()) }
                val holidays = validateYearFile(json, 1405)
                val seeded = mapOf(1405 to holidays)
                saveOfficial(seeded, "1405.1", 0L)
                mutableState.value = mutableState.value.copy(
                    officialHolidays = holidays,
                    version = "1405.1",
                    message = "تقویم اولیه ۱۴۰۵ از حافظه داخلی بارگذاری شد"
                )
            }.onFailure { DiagnosticLog.e(TAG, "Initial calendar asset could not be loaded", it) }
        }
    }

    fun currentJalaliDate(): JalaliDate = jalaliDate(System.currentTimeMillis())

    fun monthLength(year: Int, month: Int): Int {
        val calendar = persianCalendar().apply { set(year, month - 1, 1) }
        return calendar.getActualMaximum(Calendar.DAY_OF_MONTH)
    }

    /** Number of blank cells before day 1 when Saturday is the first column. */
    fun firstWeekdayOffset(year: Int, month: Int): Int {
        val dayOfWeek = persianCalendar().apply { set(year, month - 1, 1) }.get(Calendar.DAY_OF_WEEK)
        return (dayOfWeek - Calendar.SATURDAY + 7) % 7
    }

    fun isWeekend(date: JalaliDate): Boolean {
        val day = persianCalendar().apply { set(date.year, date.month - 1, date.day) }
            .get(Calendar.DAY_OF_WEEK)
        return day == Calendar.THURSDAY || day == Calendar.FRIDAY
    }

    fun isOfficialHoliday(date: JalaliDate): Boolean = state.value.officialHolidays.contains(date.key())

    fun isHoliday(date: JalaliDate): Boolean {
        if (isWeekend(date)) return true
        return state.value.manualOverrides[date.key()] ?: isOfficialHoliday(date)
    }

    /** Existing manual choice is removed; otherwise the opposite of the official state is stored. */
    fun toggleManualOverride(date: JalaliDate): Boolean = synchronized(lock) {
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

    fun isMarketWindowOpen(now: ZonedDateTime = ZonedDateTime.now(ZoneId.of("Asia/Tehran"))): Boolean {
        if (now.hour * 3600 + now.minute * 60 + now.second < 8 * 3600 + 44 * 60) return false
        if (now.hour * 3600 + now.minute * 60 + now.second >= 12 * 3600 + 32 * 60) return false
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
                    val bytes = downloadBytes("https://raw.githubusercontent.com/Miaadzp/convert-opt/lewis/calendar/$file")
                    val actualHash = sha256(bytes)
                    require(actualHash == expectedHash) { "اعتبارسنجی SHA-256 فایل $file ناموفق بود" }
                    val yearJson = JSONObject(String(bytes, Charsets.UTF_8))
                    merged[year] = validateYearFile(yearJson, year)
                }
                require(merged.isNotEmpty()) { "هیچ سال معتبری در تقویم وجود ندارد" }
                Triple(merged, version, System.currentTimeMillis())
            }
            if (result == null) {
                mutableState.value = mutableState.value.copy(updating = false, message = "تقویم به‌روز است")
                return@withLock
            }
            saveOfficial(result.first, result.second, result.third)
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
        val calendar = persianCalendar().apply { timeInMillis = epochMs }
        return JalaliDate(calendar.get(Calendar.YEAR), calendar.get(Calendar.MONTH) + 1, calendar.get(Calendar.DAY_OF_MONTH))
    }

    private fun persianCalendar() = PersianCalendar(TimeZone.getTimeZone("Asia/Tehran"), ULocale("fa_IR"))
}
