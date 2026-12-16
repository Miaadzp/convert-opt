package ir.miaad.optionheatmap.core.alerts

import android.content.Context
import android.os.SystemClock
import androidx.room.withTransaction
import ir.miaad.optionheatmap.core.archive.ArchiveDatabase
import ir.miaad.optionheatmap.core.archive.MonitorAlertHistoryEntity
import ir.miaad.optionheatmap.core.calendar.WorkCalendarRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import ir.miaad.optionheatmap.core.monitor.Alert
import ir.miaad.optionheatmap.core.monitor.AlertKind
import ir.miaad.optionheatmap.core.monitor.AlertCode
import ir.miaad.optionheatmap.core.diagnostics.DiagnosticLog
import ir.miaad.optionheatmap.core.notifications.AlertFeedbackManager
import ir.miaad.optionheatmap.core.notifications.AlertNotificationManager
import ir.miaad.optionheatmap.core.settings.SettingsRepository
import ir.miaad.optionheatmap.core.settings.SymbolAlertSettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.security.MessageDigest
import java.util.UUID

data class AlertEntry(
    val id: String,
    val alert: Alert,
    val notificationKey: String = id
)

object AlertCenter {
    private const val MAX_VISIBLE = 5
    private const val MAX_PROCESSED_IDS = 3000
    private const val DISPLAY_DURATION_MS = 10_000L
    private const val PREFS = "option_heatmap_alert_history"
    private const val KEY = "history_json"
    private const val PROCESSED_KEY = "processed_alert_ids"
    private val lock = Any()
    private val waiting = ArrayDeque<AlertEntry>()
    private val remainingMs = mutableMapOf<String, Long>()
    private val startedAt = mutableMapOf<String, Long>()
    private val notificationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val historyMutex = Mutex()
    private val historyReady = CompletableDeferred<Unit>()
    private val processedIds = LinkedHashSet<String>()
    private var appContext: Context? = null
    private var preferences: android.content.SharedPreferences? = null
    private var visibleLimit = MAX_VISIBLE
    private val visibleState = MutableStateFlow<List<AlertEntry>>(emptyList())
    private val historyState = MutableStateFlow<List<AlertEntry>>(emptyList())

    val visibleAlerts: StateFlow<List<AlertEntry>> = visibleState.asStateFlow()
    val history: StateFlow<List<AlertEntry>> = historyState.asStateFlow()

    fun initialize(context: Context) = synchronized(lock) {
        if (preferences != null) return@synchronized
        appContext = context.applicationContext
        preferences = appContext?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        AlertFeedbackManager.initialize(context)
        AlertNotificationManager.createChannel(context)
        val legacyEntries = readLegacyHistory()
        val processedRaw = preferences?.getString(PROCESSED_KEY, null)
        if (!processedRaw.isNullOrBlank()) {
            runCatching {
                val array = JSONArray(processedRaw)
                for (i in 0 until array.length()) {
                    val id = array.optString(i)
                    if (id.isNotBlank()) processedIds.add(id)
                }
            }.onFailure { DiagnosticLog.e("OH-Alerts", "ALERT_PROCESSED_IDS_RESTORE_FAILED", it) }
        }
        notificationScope.launch {
            try {
                historyMutex.withLock {
                    val database = ArchiveDatabase.getInstance(context.applicationContext)
                    val dao = database.archiveDao()
                    database.withTransaction {
                        if (dao.countAlertHistory() == 0L && legacyEntries.isNotEmpty()) {
                            dao.insertAlertHistory(legacyEntries.map(::toHistoryEntity))
                        }
                        val expired = AlertHistoryRetentionPolicy.expiredDays(dao.getAlertHistoryDays())
                        if (expired.isNotEmpty()) dao.deleteAlertHistoryDays(expired)
                    }
                    historyState.value = dao.getAlertHistory().mapNotNull(::toAlertEntry)
                    preferences?.edit()?.remove(KEY)?.apply()
                }
            } catch (error: Exception) {
                DiagnosticLog.e("OH-Alerts", "ALERT_HISTORY_ROOM_RESTORE_FAILED", error)
            } finally {
                historyReady.complete(Unit)
            }
        }
    }

    private fun readLegacyHistory(): List<AlertEntry> {
        val raw = preferences?.getString(KEY, null) ?: return emptyList()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val o = array.optJSONObject(i) ?: continue
                    val kind = runCatching { AlertKind.valueOf(o.optString("kind")) }.getOrNull() ?: continue
                    val text = o.optString("text")
                    val code = AlertCode.fromValue(o.optString("code")) ?: AlertCatalog.legacyCode(kind, text)
                    val alert = Alert(o.optLong("time"), o.optString("symbol"), kind, text, code)
                    val id = o.optString("id").takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
                    add(AlertEntry(id, alert, stableId(alert)))
                }
            }
        }.onFailure { DiagnosticLog.e("OH-Alerts", "ALERT_LEGACY_HISTORY_PARSE_FAILED", it) }.getOrDefault(emptyList())
    }

    fun publish(alerts: List<Alert>, insCode: String?) = synchronized(lock) {
        val context = appContext ?: return@synchronized
        if (alerts.isEmpty()) return@synchronized
        // Snapshot preferences now, at alert-generation time. Later changes affect only future alerts.
        val symbolSettings = insCode?.takeIf { it.isNotBlank() }?.let { SymbolAlertSettingsRepository.get(it) }
            ?: ir.miaad.optionheatmap.core.settings.SymbolAlertSettings()

        // History and deduplication remain independent of the selected output channels.
        val added = alerts.map { alert ->
            AlertEntry(UUID.randomUUID().toString(), alert, stableId(alert))
        }
        val notificationEntries = added.filter { processedIds.add(it.notificationKey) }
        while (processedIds.size > MAX_PROCESSED_IDS) {
            processedIds.remove(processedIds.first())
        }
        if (notificationEntries.isNotEmpty()) persistProcessedIds()

        historyState.value = added.asReversed() + historyState.value
        notificationScope.launch {
            historyReady.await()
            persistHistory(added)
        }
        if (symbolSettings.inAppEnabled) {
            added.forEach { entry ->
                remainingMs[entry.id] = DISPLAY_DURATION_MS
                if (visibleState.value.size < visibleLimit) visibleState.value = visibleState.value + entry
                else waiting.addLast(entry)
            }
        }

        // Dispatch feedback regardless of UI/FIFO visibility; the manager atomically claims each ID.
        added.forEach { entry ->
            notificationScope.launch {
                runCatching {
                    val settings = SettingsRepository.settings.first()
                    AlertFeedbackManager.dispatch(
                        context = context,
                        alertId = entry.notificationKey,
                        soundEnabled = settings.feedbackMasterEnabled && settings.soundEnabled && (symbolSettings.inAppEnabled || symbolSettings.systemNotificationEnabled),
                        vibrationEnabled = settings.feedbackMasterEnabled && settings.vibrationEnabled && (symbolSettings.inAppEnabled || symbolSettings.systemNotificationEnabled)
                    )
                    if (symbolSettings.systemNotificationEnabled && entry in notificationEntries) {
                        AlertNotificationManager.post(context, entry, settings)
                    }
                }.onFailure { DiagnosticLog.e("OH-Alerts", "ALERT_FEEDBACK_DISPATCH_FAILED alertId=${entry.notificationKey} symbol=${entry.alert.symbol}", it) }
            }
        }
        DiagnosticLog.i("OH-Alerts", "ALERTS_PUBLISHED count=${added.size} inAppEnabled=${symbolSettings.inAppEnabled} systemEnabled=${symbolSettings.systemNotificationEnabled} visible=${visibleState.value.size} waiting=${waiting.size} notificationCandidates=${notificationEntries.size}")
    }

    fun startTimer(id: String): Long? = synchronized(lock) {
        if (visibleState.value.none { it.id == id }) return@synchronized null
        if (startedAt.containsKey(id)) return@synchronized remainingMs[id]
        val remaining = remainingMs[id] ?: DISPLAY_DURATION_MS
        startedAt[id] = SystemClock.elapsedRealtime()
        remaining
    }

    fun pauseTimer(id: String) = synchronized(lock) {
        val started = startedAt.remove(id) ?: return@synchronized
        val elapsed = (SystemClock.elapsedRealtime() - started).coerceAtLeast(0L)
        remainingMs[id] = ((remainingMs[id] ?: DISPLAY_DURATION_MS) - elapsed).coerceAtLeast(0L)
    }

    fun expire(id: String) = synchronized(lock) {
        if (visibleState.value.none { it.id == id }) return@synchronized
        startedAt.remove(id)
        remainingMs.remove(id)
        val removed = visibleState.value.firstOrNull { it.id == id }
        visibleState.value = visibleState.value.filterNot { it.id == id }
        DiagnosticLog.i("OH-Alerts", "ALERT_EXPIRED id=$id symbol=${removed?.alert?.symbol ?: "unknown"}")
        promoteWaiting()
    }

    fun clearAll() = synchronized(lock) {
        visibleState.value.forEach { remainingMs.remove(it.id); startedAt.remove(it.id) }
        waiting.forEach { remainingMs.remove(it.id); startedAt.remove(it.id) }
        val removedCount = visibleState.value.size + waiting.size
        visibleState.value = emptyList()
        waiting.clear()
        DiagnosticLog.i("OH-Alerts", "ALERTS_CLEARED count=$removedCount")
    }

    fun dismiss(id: String) = expire(id)

    fun setVisibleLimit(count: Int) = synchronized(lock) {
        visibleLimit = count.coerceIn(1, MAX_VISIBLE)
        if (visibleState.value.size > visibleLimit) {
            val moved = visibleState.value.drop(visibleLimit)
            moved.forEach { pauseTimer(it.id) }
            visibleState.value = visibleState.value.take(visibleLimit)
            moved.asReversed().forEach { waiting.addFirst(it) }
        }
        promoteWaiting()
    }

    internal fun stableId(alert: Alert): String {
        val marketDate = Instant.ofEpochMilli(alert.timeMs)
            .atZone(ZoneId.of("Asia/Tehran")).toLocalDate().toString()
        val value = "$marketDate|${alert.timeMs}|${alert.symbol}|${alert.kind.name}|${alert.text}"
        return MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> (byte.toInt() and 0xff).toString(16).padStart(2, '0') }
    }

    private fun persistProcessedIds() {
        try {
            val array = JSONArray()
            processedIds.forEach { id -> array.put(id) }
            preferences?.edit()?.putString(PROCESSED_KEY, array.toString())?.apply()
        } catch (error: Exception) {
            DiagnosticLog.e("OH-Alerts", "ALERT_PROCESSED_IDS_PERSIST_FAILED count=${processedIds.size}", error)
        }
    }

    private fun promoteWaiting() {
        while (visibleState.value.size < visibleLimit && waiting.isNotEmpty()) {
            visibleState.value = visibleState.value + waiting.removeFirst()
        }
    }

    private suspend fun persistHistory(entries: List<AlertEntry>) = historyMutex.withLock {
        try {
            val database = ArchiveDatabase.getInstance(requireNotNull(appContext))
            val dao = database.archiveDao()
            database.withTransaction {
                dao.insertAlertHistory(entries.map(::toHistoryEntity))
                val expired = AlertHistoryRetentionPolicy.expiredDays(dao.getAlertHistoryDays())
                if (expired.isNotEmpty()) dao.deleteAlertHistoryDays(expired)
            }
            historyState.value = dao.getAlertHistory().mapNotNull(::toAlertEntry)
        } catch (error: Exception) {
            DiagnosticLog.e("OH-Alerts", "ALERT_HISTORY_ROOM_PERSIST_FAILED", error)
        }
    }

    private fun toHistoryEntity(entry: AlertEntry): MonitorAlertHistoryEntity {
        val timestamp = entry.alert.timeMs
        val jalaliDate = WorkCalendarRepository.jalaliDateAt(timestamp)
        val epochDay = WorkCalendarRepository.tehranDateTimeAt(timestamp).toLocalDate().toEpochDay()
        return MonitorAlertHistoryEntity(
            id = entry.id,
            timestampMs = timestamp,
            dayKey = jalaliDate.key(),
            gregorianEpochDay = epochDay,
            symbol = entry.alert.symbol,
            alertKind = entry.alert.kind.name,
            alertText = entry.alert.text,
            alertCode = entry.alert.code.value
        )
    }

    private fun toAlertEntry(row: MonitorAlertHistoryEntity): AlertEntry? {
        val kind = runCatching { AlertKind.valueOf(row.alertKind) }.getOrNull() ?: return null
        val code = AlertCode.fromValue(row.alertCode) ?: return null
        val alert = Alert(row.timestampMs, row.symbol, kind, row.alertText, code)
        return AlertEntry(row.id, alert, stableId(alert))
    }
}
