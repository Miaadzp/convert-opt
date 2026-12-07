package ir.miaad.optionheatmap.core.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import java.io.IOException
import ir.miaad.optionheatmap.core.diagnostics.DiagnosticLog

private val Context.optionSettingsDataStore by preferencesDataStore(name = "option_heatmap_settings")

data class ConnectionRecoveryPersistence(
    val retryAttempt: Int = 0,
    val nextAttemptAtMs: Long = 0L,
    val tsetmcUnavailable: Boolean = false
)

object SettingsRepository {
    @Volatile private var store: DataStore<Preferences>? = null
    private val shortKey = doublePreferencesKey("alert_drop_short_pct")
    private val peakKey = doublePreferencesKey("alert_drop_peak_pct")
    private val volumeKey = doublePreferencesKey("alert_volume_multiple")
    private val cooldownKey = longPreferencesKey("alert_cooldown_ms")
    private val countKey = intPreferencesKey("visible_alert_count")
    private val fontKey = floatPreferencesKey("alert_font_sp")
    private val animationKey = intPreferencesKey("alert_animation_duration_ms")
    private val notificationsKey = booleanPreferencesKey("notifications_enabled")
    private val queueBuyKey = booleanPreferencesKey("notify_queue_buy_drop")
    private val queueSellKey = booleanPreferencesKey("notify_queue_sell_drop")
    private val queueGoneKey = booleanPreferencesKey("notify_queue_gone")
    private val volumeSpikeKey = booleanPreferencesKey("notify_volume_spike")
    private val soundKey = booleanPreferencesKey("alert_sound_enabled")
    private val vibrationKey = booleanPreferencesKey("alert_vibration_enabled")
    private val monitoringKey = booleanPreferencesKey("monitoring_enabled")
    private val monitoringRequestedKey = booleanPreferencesKey("monitoring_requested")
    private val monitoringCommandRevisionKey = longPreferencesKey("monitoring_command_revision")
    private val serviceStopReasonKey = androidx.datastore.preferences.core.stringPreferencesKey("monitoring_service_stop_reason")
    private val feedbackMasterKey = booleanPreferencesKey("feedback_master_enabled")
    private val flowRefreshKey = intPreferencesKey("flow_refresh_seconds")
    private val smartRefreshKey = intPreferencesKey("smart_refresh_seconds")
    private val flowMidRefreshKey = intPreferencesKey("flow_mid_refresh_seconds")
    private val smartMidRefreshKey = intPreferencesKey("smart_mid_refresh_seconds")
    private val connectionRetryAttemptKey = intPreferencesKey("connection_retry_attempt")
    private val connectionNextAttemptKey = longPreferencesKey("connection_next_attempt_at_ms")
    private val connectionTsetmcUnavailableKey = booleanPreferencesKey("connection_tsetmc_unavailable")

    fun initialize(context: Context) {
        if (store == null) synchronized(this) {
            if (store == null) store = context.applicationContext.optionSettingsDataStore
        }
    }

    internal fun initializeForTests(dataStore: DataStore<Preferences>) {
        synchronized(this) { store = dataStore }
    }

    val settings: Flow<AppSettings>
        get() = requireNotNull(store) { "Initialize SettingsRepository first" }.data
            .catch {
                if (it is IOException) {
                    DiagnosticLog.e("OH-Settings", "SETTINGS_READ_FAILED using_defaults=true", it)
                    emit(emptyPreferences())
                } else {
                    throw it
                }
            }
            .map { p ->
                AppSettings(
                    p[shortKey] ?: 10.0, p[peakKey] ?: 20.0, p[volumeKey] ?: 3.0,
                    p[cooldownKey] ?: 30_000L, (p[countKey] ?: 5).coerceIn(1, 5),
                    p[fontKey] ?: 10f, p[animationKey] ?: 1_500,
                    p[notificationsKey] ?: true, p[queueBuyKey] ?: true,
                    p[queueSellKey] ?: true, p[queueGoneKey] ?: true, p[volumeSpikeKey] ?: true,
                    p[soundKey] ?: true, p[vibrationKey] ?: true,
                    p[monitoringKey] ?: false, p[feedbackMasterKey] ?: true,
                    p[flowRefreshKey] ?: 10, p[smartRefreshKey] ?: 15,
                    p[flowMidRefreshKey] ?: 60, p[smartMidRefreshKey] ?: 60,
                    p[monitoringRequestedKey] ?: (p[monitoringKey] ?: true)
                )
            }

    suspend fun save(value: AppSettings) {
        value.validateRefreshSettings()
        requireNotNull(store) { "Initialize SettingsRepository first" }.edit { p ->
            p[shortKey] = value.dropShortPct.coerceIn(1.0, 50.0)
            p[peakKey] = value.dropPeakPct.coerceIn(1.0, 100.0)
            p[volumeKey] = value.volumeMultiple.coerceIn(1.1, 10.0)
            p[cooldownKey] = value.cooldownMs.coerceIn(5_000L, 120_000L)
            p[countKey] = value.visibleAlertCount.coerceIn(1, 5)
            p[fontKey] = value.alertFontSp.coerceIn(8f, 14f)
            p[animationKey] = value.alertAnimationDurationMs.coerceIn(500, 5_000)
            p[notificationsKey] = value.notificationsEnabled
            p[queueBuyKey] = value.notifyQueueBuyDrop
            p[queueSellKey] = value.notifyQueueSellDrop
            p[queueGoneKey] = value.notifyQueueGone
            p[volumeSpikeKey] = value.notifyVolumeSpike
            p[soundKey] = value.soundEnabled
            p[vibrationKey] = value.vibrationEnabled
            val previousMonitoringRequested = p[monitoringRequestedKey] ?: (p[monitoringKey] ?: true)
            if (previousMonitoringRequested != value.monitoringRequested) {
                p[monitoringCommandRevisionKey] = (p[monitoringCommandRevisionKey] ?: 0L) + 1L
            }
            p[monitoringRequestedKey] = value.monitoringRequested
            p[feedbackMasterKey] = value.feedbackMasterEnabled
            p[flowRefreshKey] = value.flowRefreshSeconds
            p[smartRefreshKey] = value.smartRefreshSeconds
            p[flowMidRefreshKey] = value.flowMidRefreshSeconds
            p[smartMidRefreshKey] = value.smartMidRefreshSeconds
        }
    }
    
    suspend fun setMonitoringServiceActive(active: Boolean) {
        requireNotNull(store) { "Initialize SettingsRepository first" }.edit { preferences ->
            preferences[monitoringKey] = active
        }
    }

    suspend fun markMonitoringServiceStarted() {
        requireNotNull(store) { "Initialize SettingsRepository first" }.edit { preferences ->
            preferences[monitoringKey] = true
            preferences.remove(serviceStopReasonKey)
        }
    }

    suspend fun markMonitoringServiceStopped(reason: String) {
        requireNotNull(store) { "Initialize SettingsRepository first" }.edit { preferences ->
            preferences[monitoringKey] = false
            preferences[serviceStopReasonKey] = reason
        }
    }

    suspend fun setMonitoringRequested(enabled: Boolean) {
        requireNotNull(store) { "Initialize SettingsRepository first" }.edit { preferences ->
            val previous = preferences[monitoringRequestedKey] ?: (preferences[monitoringKey] ?: true)
            if (previous != enabled) {
                preferences[monitoringCommandRevisionKey] = (preferences[monitoringCommandRevisionKey] ?: 0L) + 1L
            }
            preferences[monitoringRequestedKey] = enabled
        }
    }

    suspend fun readMonitoringCommandRevision(): Long =
        requireNotNull(store) { "Initialize SettingsRepository first" }.data.first()[monitoringCommandRevisionKey] ?: 0L

    /**
     * Applies a notification Stop only if the notification still represents the
     * latest user command. The revision check and intent update are one DataStore edit.
     */
    suspend fun requestMonitoringStop(expectedRevision: Long): Long? {
        var appliedRevision: Long? = null
        requireNotNull(store) { "Initialize SettingsRepository first" }.edit { preferences ->
            val currentRevision = preferences[monitoringCommandRevisionKey] ?: 0L
            if (currentRevision == expectedRevision) {
                val nextRevision = currentRevision + 1L
                preferences[monitoringRequestedKey] = false
                preferences[monitoringCommandRevisionKey] = nextRevision
                appliedRevision = nextRevision
            }
        }
        return appliedRevision
    }

    /**
     * Completes an ordinary user stop only while its command is still current.
     * An Android timeout reason is authoritative and cannot be overwritten.
     */
    suspend fun finishMonitoringUserStop(reason: String, expectedRevision: Long): Boolean {
        var applied = false
        requireNotNull(store) { "Initialize SettingsRepository first" }.edit { preferences ->
            val currentRevision = preferences[monitoringCommandRevisionKey] ?: 0L
            val requested = preferences[monitoringRequestedKey] ?: (preferences[monitoringKey] ?: true)
            val stopReason = preferences[serviceStopReasonKey]
            if (currentRevision == expectedRevision && !requested && stopReason != "ANDROID_DATA_SYNC_TIMEOUT") {
                preferences[monitoringKey] = false
                preferences[serviceStopReasonKey] = reason
                preferences[connectionRetryAttemptKey] = 0
                preferences[connectionNextAttemptKey] = 0L
                preferences[connectionTsetmcUnavailableKey] = false
                applied = true
            }
        }
        return applied
    }

    /**
     * Used when the service is already gone. The transaction is conditional so a
     * newer enable request cannot be overwritten by a delayed inactive-stop cleanup.
     */
    suspend fun clearRecoveryIfMonitoringDisabled() {
        requireNotNull(store) { "Initialize SettingsRepository first" }.edit { preferences ->
            val requested = preferences[monitoringRequestedKey] ?: (preferences[monitoringKey] ?: true)
            if (!requested) {
                preferences[monitoringKey] = false
                preferences[connectionRetryAttemptKey] = 0
                preferences[connectionNextAttemptKey] = 0L
                preferences[connectionTsetmcUnavailableKey] = false
                preferences[serviceStopReasonKey] = "USER_DISABLED"
            }
        }
    }

    suspend fun recordServiceStopReason(reason: String) {
        requireNotNull(store) { "Initialize SettingsRepository first" }.edit { preferences ->
            preferences[serviceStopReasonKey] = reason
        }
    }

    suspend fun clearServiceStopReason() {
        requireNotNull(store) { "Initialize SettingsRepository first" }.edit { preferences ->
            preferences.remove(serviceStopReasonKey)
        }
    }

    suspend fun readServiceStopReason(): String? =
        requireNotNull(store) { "Initialize SettingsRepository first" }.data.first()[serviceStopReasonKey]

    suspend fun readConnectionRecoveryPersistence(): ConnectionRecoveryPersistence {
        val preferences = requireNotNull(store) { "Initialize SettingsRepository first" }.data.first()
        return ConnectionRecoveryPersistence(
            retryAttempt = preferences[connectionRetryAttemptKey] ?: 0,
            nextAttemptAtMs = preferences[connectionNextAttemptKey] ?: 0L,
            tsetmcUnavailable = preferences[connectionTsetmcUnavailableKey] ?: false
        )
    }

    suspend fun saveConnectionRecoveryPersistence(value: ConnectionRecoveryPersistence) {
        requireNotNull(store) { "Initialize SettingsRepository first" }.edit { preferences ->
            preferences[connectionRetryAttemptKey] = value.retryAttempt.coerceAtLeast(0)
            preferences[connectionNextAttemptKey] = value.nextAttemptAtMs.coerceAtLeast(0L)
            preferences[connectionTsetmcUnavailableKey] = value.tsetmcUnavailable
        }
    }

    suspend fun clearConnectionRecoveryPersistence() {
        saveConnectionRecoveryPersistence(ConnectionRecoveryPersistence())
    }
}
