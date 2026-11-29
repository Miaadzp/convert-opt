package ir.miaad.optionheatmap.core.settings

import ir.miaad.optionheatmap.core.monitor.AlertConfig

data class AppSettings(
    val dropShortPct: Double = 10.0,
    val dropPeakPct: Double = 20.0,
    val volumeMultiple: Double = 3.0,
    val cooldownMs: Long = 30_000L,
    val visibleAlertCount: Int = 5,
    val alertFontSp: Float = 10f,
    val alertAnimationDurationMs: Int = 1_500,
    val notificationsEnabled: Boolean = true,
    val notifyQueueBuyDrop: Boolean = true,
    val notifyQueueSellDrop: Boolean = true,
    val notifyQueueGone: Boolean = true,
    val notifyVolumeSpike: Boolean = true,
    val soundEnabled: Boolean = true,
    val vibrationEnabled: Boolean = true,
    val monitoringEnabled: Boolean = true,
    val feedbackMasterEnabled: Boolean = true
) {
    fun toAlertConfig() = AlertConfig(dropShortPct, dropPeakPct, volumeMultiple, cooldownMs)
}
