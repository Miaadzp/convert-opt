package ir.miaad.optionheatmap.core.alerts

import android.content.Context
import ir.miaad.optionheatmap.core.monitor.Alert
import ir.miaad.optionheatmap.core.monitor.AlertKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class AlertEntry(val id: String, val alert: Alert)

object AlertCenter {
    private const val MAX_VISIBLE = 5
    private const val MAX_HISTORY = 300
    private const val PREFS = "option_heatmap_alert_history"
    private const val KEY = "history_json"
    private val lock = Any()
    private val waiting = ArrayDeque<AlertEntry>()
    private var preferences: android.content.SharedPreferences? = null
    private var visibleLimit = MAX_VISIBLE
    private val visibleState = MutableStateFlow<List<AlertEntry>>(emptyList())
    private val historyState = MutableStateFlow<List<AlertEntry>>(emptyList())

    val visibleAlerts: StateFlow<List<AlertEntry>> = visibleState.asStateFlow()
    val history: StateFlow<List<AlertEntry>> = historyState.asStateFlow()

    fun initialize(context: Context) = synchronized(lock) {
        if (preferences != null) return@synchronized
        preferences = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = preferences?.getString(KEY, null)
        if (!raw.isNullOrBlank()) {
            runCatching {
                val array = JSONArray(raw)
                val restored = buildList {
                    for (i in 0 until array.length()) {
                        val o = array.optJSONObject(i) ?: continue
                        val kind = runCatching { AlertKind.valueOf(o.optString("kind")) }.getOrNull() ?: continue
                        add(AlertEntry(o.optString("id"), Alert(o.optLong("time"), o.optString("symbol"), kind, o.optString("text"))))
                    }
                }.take(MAX_HISTORY)
                historyState.value = restored
            }
        }
    }

    fun publish(alerts: List<Alert>) = synchronized(lock) {
        if (preferences == null || alerts.isEmpty()) return@synchronized
        val added = alerts.map { AlertEntry(UUID.randomUUID().toString(), it) }
        historyState.value = (added.asReversed() + historyState.value).take(MAX_HISTORY)
        persistHistory()
        added.forEach { entry ->
            if (visibleState.value.size < visibleLimit) visibleState.value = visibleState.value + entry
            else waiting.addLast(entry)
        }
    }

    fun dismiss(id: String) = synchronized(lock) {
        val current = visibleState.value
        if (current.none { it.id == id }) return@synchronized
        visibleState.value = current.filterNot { it.id == id }
        if (waiting.isNotEmpty() && visibleState.value.size < visibleLimit) {
            visibleState.value = visibleState.value + waiting.removeFirst()
        }
    }

    fun setVisibleLimit(count: Int) = synchronized(lock) {
        visibleLimit = count.coerceIn(1, MAX_VISIBLE)
        if (visibleState.value.size > visibleLimit) {
            val moved = visibleState.value.drop(visibleLimit)
            visibleState.value = visibleState.value.take(visibleLimit)
            moved.asReversed().forEach { waiting.addFirst(it) }
        }
        while (visibleState.value.size < visibleLimit && waiting.isNotEmpty()) {
            visibleState.value = visibleState.value + waiting.removeFirst()
        }
    }

    private fun persistHistory() {
        val array = JSONArray()
        historyState.value.forEach { e ->
            array.put(JSONObject().put("id", e.id).put("time", e.alert.timeMs)
                .put("symbol", e.alert.symbol).put("kind", e.alert.kind.name).put("text", e.alert.text))
        }
        preferences?.edit()?.putString(KEY, array.toString())?.apply()
    }
}
