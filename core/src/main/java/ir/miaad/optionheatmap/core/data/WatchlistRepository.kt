package ir.miaad.optionheatmap.core.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import ir.miaad.optionheatmap.core.diagnostics.DiagnosticLog

data class WatchlistItem(
    val insCode: String,
    val symbol: String,
    val fullName: String,
    val enabled: Boolean = true
)

/** Ordered, device-local watchlist. insCode is the only instrument identity. */
object WatchlistRepository {
    private const val PREFS = "option_heatmap_watchlist"
    private const val KEY = "items"
    private val lock = Any()
    private var preferences: android.content.SharedPreferences? = null
    private val mutableItems = MutableStateFlow<List<WatchlistItem>>(emptyList())
    val items: StateFlow<List<WatchlistItem>> = mutableItems.asStateFlow()

    fun initialize(context: Context) = synchronized(lock) {
        if (preferences != null) return@synchronized
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        preferences = prefs
        val restored = runCatching {
            val array = JSONArray(prefs.getString(KEY, "[]"))
            buildList {
                for (i in 0 until array.length()) {
                    val row = array.optJSONObject(i) ?: continue
                    val code = row.optString("insCode").trim()
                    val symbol = row.optString("symbol").trim()
                    if (code.isBlank() || symbol.isBlank()) continue
                    add(WatchlistItem(code, symbol, row.optString("fullName"), row.optBoolean("enabled", true)))
                }
            }.distinctBy { it.insCode }
        }.onFailure { DiagnosticLog.e("OH-Watchlist", "WATCHLIST_RESTORE_FAILED using_empty_list=true", it) }
            .getOrDefault(emptyList())
        mutableItems.value = restored
        DiagnosticLog.i("OH-Watchlist", "WATCHLIST_RESTORED count=${restored.size} enabled=${restored.count { it.enabled }}")
        persistLocked(restored)
    }

    suspend fun add(insCode: String, symbol: String, fullName: String): Boolean = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val code = insCode.trim()
            val ticker = symbol.trim()
            if (code.isBlank() || ticker.isBlank() || mutableItems.value.any { it.insCode == code }) return@synchronized false
            persistLocked(mutableItems.value + WatchlistItem(code, ticker, fullName.trim(), true))
        }
    }

    suspend fun setEnabled(insCode: String, enabled: Boolean): Boolean = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val current = mutableItems.value
            if (current.none { it.insCode == insCode }) return@synchronized false
            persistLocked(current.map { if (it.insCode == insCode) it.copy(enabled = enabled) else it })
        }
    }

    suspend fun remove(insCode: String): Boolean = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val current = mutableItems.value
            if (current.none { it.insCode == insCode }) return@synchronized false
            persistLocked(current.filterNot { it.insCode == insCode })
        }
    }

    suspend fun clear(): Boolean = withContext(Dispatchers.IO) {
        synchronized(lock) { persistLocked(emptyList()) }
    }

    fun isActive(insCode: String): Boolean =
        mutableItems.value.any { it.insCode == insCode && it.enabled }

    private fun persistLocked(value: List<WatchlistItem>): Boolean {
        val array = JSONArray()
        value.forEach { item ->
            array.put(JSONObject()
                .put("insCode", item.insCode)
                .put("symbol", item.symbol)
                .put("fullName", item.fullName)
                .put("enabled", item.enabled))
        }
        val saved = preferences?.edit()?.putString(KEY, array.toString())?.commit() ?: false
        if (saved) {
            mutableItems.value = value
            DiagnosticLog.i("OH-Watchlist", "WATCHLIST_PERSISTED total=${value.size} enabled=${value.count { it.enabled }}")
        } else {
            DiagnosticLog.e("OH-Watchlist", "WATCHLIST_PERSIST_FAILED requestedTotal=${value.size}")
        }
        return saved
    }
}
