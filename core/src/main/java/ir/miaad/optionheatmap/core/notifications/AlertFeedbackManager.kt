package ir.miaad.optionheatmap.core.notifications

import android.content.Context
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import org.json.JSONArray
import ir.miaad.optionheatmap.core.diagnostics.DiagnosticLog

/** One process-wide path for alert sound and vibration. */
object AlertFeedbackManager {
    private const val PREFS = "option_heatmap_alert_feedback"
    private const val PROCESSED_KEY = "feedback_alert_ids"
    private val lock = Any()
    private val processedIds = LinkedHashSet<String>()
    private var initialized = false

    fun initialize(context: Context) = synchronized(lock) {
        if (initialized) return@synchronized
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(PROCESSED_KEY, null)
        if (!raw.isNullOrBlank()) {
            runCatching {
                val array = JSONArray(raw)
                for (i in 0 until array.length()) {
                    val id = array.optString(i)
                    if (id.isNotBlank()) processedIds.add(id)
                }
            }.onFailure { DiagnosticLog.e("OH-AlertFeedback", "FEEDBACK_HISTORY_RESTORE_FAILED", it) }
        }
        initialized = true
    }

    /** Claims the ID durably before playback. A failed write suppresses feedback. */
    fun dispatch(context: Context, alertId: String, soundEnabled: Boolean, vibrationEnabled: Boolean) {
        val appContext = context.applicationContext
        val claimed = synchronized(lock) {
            if (!initialized) initialize(appContext)
            if (alertId.isBlank() || processedIds.contains(alertId)) {
                false
            } else {
                val next = LinkedHashSet(processedIds)
                next.add(alertId)
                val array = JSONArray()
                next.forEach { array.put(it) }
                val saved = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().putString(PROCESSED_KEY, array.toString()).commit()
                if (saved) {
                    processedIds.add(alertId)
                    true
                } else {
                    DiagnosticLog.e("OH-AlertFeedback", "FEEDBACK_ID_CLAIM_PERSIST_FAILED alertId=$alertId")
                    false
                }
            }
        }
        if (!claimed) return

        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        if (soundEnabled) {
            runCatching {
                val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                if (uri != null) {
                    val ringtone = RingtoneManager.getRingtone(appContext, uri)
                    if (ringtone != null) {
                        ringtone.setAudioAttributes(attributes)
                        ringtone.play()
                    }
                }
            }.onFailure { DiagnosticLog.e("OH-AlertFeedback", "ALERT_SOUND_PLAYBACK_FAILED alertId=$alertId", it) }
        }

        if (vibrationEnabled) {
            runCatching {
                val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    appContext.getSystemService(VibratorManager::class.java)?.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    appContext.getSystemService(Vibrator::class.java)
                }
                if (vibrator?.hasVibrator() == true) {
                    @Suppress("DEPRECATION")
                    vibrator.vibrate(VibrationEffect.createOneShot(180L, VibrationEffect.DEFAULT_AMPLITUDE), attributes)
                }
            }.onFailure { DiagnosticLog.e("OH-AlertFeedback", "ALERT_VIBRATION_FAILED alertId=$alertId", it) }
        }
    }
}
