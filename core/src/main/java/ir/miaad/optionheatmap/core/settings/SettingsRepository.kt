package ir.miaad.optionheatmap.core.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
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
import java.io.IOException

private val Context.optionSettingsDataStore by preferencesDataStore(name = "option_heatmap_settings")

object SettingsRepository {
    @Volatile private var store: DataStore<Preferences>? = null
    private val shortKey = doublePreferencesKey("alert_drop_short_pct")
    private val peakKey = doublePreferencesKey("alert_drop_peak_pct")
    private val volumeKey = doublePreferencesKey("alert_volume_multiple")
    private val cooldownKey = longPreferencesKey("alert_cooldown_ms")
    private val countKey = intPreferencesKey("visible_alert_count")
    private val fontKey = floatPreferencesKey("alert_font_sp")
    private val animationKey = intPreferencesKey("alert_animation_duration_ms")

    fun initialize(context: Context) {
        if (store == null) synchronized(this) {
            if (store == null) store = context.applicationContext.optionSettingsDataStore
        }
    }

    val settings: Flow<AppSettings>
        get() = requireNotNull(store) { "Initialize SettingsRepository first" }.data
            .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
            .map { p ->
                AppSettings(
                    p[shortKey] ?: 10.0, p[peakKey] ?: 20.0, p[volumeKey] ?: 3.0,
                    p[cooldownKey] ?: 30_000L, (p[countKey] ?: 5).coerceIn(1, 5),
                    p[fontKey] ?: 10f, p[animationKey] ?: 1_500
                )
            }

    suspend fun save(value: AppSettings) {
        requireNotNull(store) { "Initialize SettingsRepository first" }.edit { p ->
            p[shortKey] = value.dropShortPct.coerceIn(1.0, 50.0)
            p[peakKey] = value.dropPeakPct.coerceIn(1.0, 100.0)
            p[volumeKey] = value.volumeMultiple.coerceIn(1.1, 10.0)
            p[cooldownKey] = value.cooldownMs.coerceIn(5_000L, 120_000L)
            p[countKey] = value.visibleAlertCount.coerceIn(1, 5)
            p[fontKey] = value.alertFontSp.coerceIn(8f, 14f)
            p[animationKey] = value.alertAnimationDurationMs.coerceIn(500, 5_000)
        }
    }
}
