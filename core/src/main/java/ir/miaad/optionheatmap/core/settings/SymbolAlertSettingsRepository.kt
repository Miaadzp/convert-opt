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

    fun save(insCode: String, value: SymbolAlertSettings): Boolean = synchronized(lock) {
        if (insCode.isBlank()) return@synchronized false
        val prefs = preferences ?: return@synchronized false
        persistLocked(insCode, value, prefs)
    }

    /**
     * Updates one output using the latest repository value, not a possibly stale
     * UI snapshot. This prevents two quick switch changes from overwriting each other.
     */
    fun setInAppEnabled(insCode: String, enabled: Boolean): Boolean =
        update(insCode) { it.copy(inAppEnabled = enabled) }

    fun setSystemNotificationEnabled(insCode: String, enabled: Boolean): Boolean =
        update(insCode) { it.copy(systemNotificationEnabled = enabled) }

    private fun update(
        insCode: String,
        transform: (SymbolAlertSettings) -> SymbolAlertSettings
    ): Boolean = synchronized(lock) {
        if (insCode.isBlank()) return@synchronized false
        val prefs = preferences ?: return@synchronized false
        val current = mutableSettings.value[insCode] ?: SymbolAlertSettings()
        persistLocked(insCode, transform(current), prefs)
    }

    private fun persistLocked(
        insCode: String,
        value: SymbolAlertSettings,
        prefs: android.content.SharedPreferences
    ): Boolean {
        val saved = prefs.edit()
            .putBoolean(key(insCode, "in_app"), value.inAppEnabled)
            .putBoolean(key(insCode, "system_notification"), value.systemNotificationEnabled)
            .commit()
        if (saved) mutableSettings.value = mutableSettings.value + (insCode to value)
        return saved
    }

    private fun key(insCode: String, output: String): String = "${PREFIX}${insCode}_${output}"
}
