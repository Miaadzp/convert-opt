package ir.miaad.optionheatmap.core.settings

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class SymbolAlertSettings(
    val inAppEnabled: Boolean = true,
    val systemNotificationEnabled: Boolean = true
)

/**
 * Per-instrument output preferences. insCode is the durable identity;
 * missing entries intentionally resolve to both outputs enabled.
 */
object SymbolAlertSettingsRepository {
    private const val PREFS_NAME = "option_heatmap_symbol_alert_settings"
    private const val PREFIX = "instrument_"
    private val lock = Any()
    private var preferences: android.content.SharedPreferences? = null
    private val mutableSettings = MutableStateFlow<Map<String, SymbolAlertSettings>>(emptyMap())
    val settings: StateFlow<Map<String, SymbolAlertSettings>> = mutableSettings.asStateFlow()

    fun initialize(context: Context) = synchronized(lock) {
        if (preferences != null) return@synchronized
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        preferences = prefs
        val restored = LinkedHashMap<String, SymbolAlertSettings>()
        prefs.all.keys.filter { it.startsWith(PREFIX) }.forEach { key ->
            val suffix = key.removePrefix(PREFIX)
            val separator = suffix.lastIndexOf('_')
            if (separator <= 0) return@forEach
            val insCode = suffix.substring(0, separator)
            val output = suffix.substring(separator + 1)
            val current = restored[insCode] ?: SymbolAlertSettings()
            restored[insCode] = when (output) {
                "in_app" -> current.copy(inAppEnabled = prefs.getBoolean(key, true))
                "system_notification" -> current.copy(systemNotificationEnabled = prefs.getBoolean(key, true))
                else -> current
            }
        }
        mutableSettings.value = restored
    }

    fun get(insCode: String): SymbolAlertSettings =
        mutableSettings.value[insCode] ?: SymbolAlertSettings()

    fun save(insCode: String, value: SymbolAlertSettings): Boolean = synchronized(lock) {
        if (insCode.isBlank()) return@synchronized false
        val prefs = preferences ?: return@synchronized false
        val saved = prefs.edit()
            .putBoolean(key(insCode, "in_app"), value.inAppEnabled)
            .putBoolean(key(insCode, "system_notification"), value.systemNotificationEnabled)
            .commit()
        if (saved) mutableSettings.value = mutableSettings.value + (insCode to value)
        saved
    }

    private fun key(insCode: String, output: String): String = "${PREFIX}${insCode}_${output}"
}
