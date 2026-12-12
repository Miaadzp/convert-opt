package ir.miaad.optionheatmap.core.settings

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
            val output = when {
                suffix.endsWith("_system_notification") -> "system_notification"
                suffix.endsWith("_in_app") -> "in_app"
                else -> return@forEach
            }
            val suffixLength = if (output == "system_notification") "_system_notification".length else "_in_app".length
            val insCode = suffix.dropLast(suffixLength)
            if (insCode.isBlank()) return@forEach
            val current = restored[insCode] ?: SymbolAlertSettings()
            restored[insCode] = when (output) {
                "in_app" -> current.copy(inAppEnabled = prefs.getBoolean(key, true))
                else -> current.copy(systemNotificationEnabled = prefs.getBoolean(key, true))
            }
        }
        mutableSettings.value = restored
    }

    fun get(insCode: String): SymbolAlertSettings =
        mutableSettings.value[insCode] ?: SymbolAlertSettings()

    suspend fun save(insCode: String, value: SymbolAlertSettings): Boolean = withContext(Dispatchers.IO) {
        synchronized(lock) {
            if (insCode.isBlank()) return@synchronized false
            val prefs = preferences ?: return@synchronized false
            val saved = prefs.edit()
                .putBoolean(key(insCode, "in_app"), value.inAppEnabled)
                .putBoolean(key(insCode, "system_notification"), value.systemNotificationEnabled)
                .commit()
            if (saved) mutableSettings.value = mutableSettings.value + (insCode to value)
            saved
        }
    }

    private fun key(insCode: String, output: String): String = "${PREFIX}${insCode}_${output}"
}
