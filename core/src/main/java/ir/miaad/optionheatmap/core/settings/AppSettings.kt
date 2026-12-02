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
    val monitoringEnabled: Boolean = false,
    val feedbackMasterEnabled: Boolean = true,
    val flowRefreshSeconds: Int = 10,
    val smartRefreshSeconds: Int = 15,
    val flowMidRefreshSeconds: Int = 60,
    val smartMidRefreshSeconds: Int = 60,
    /** Actual service state; distinct from the user's monitoring preference. */
    val monitoringRequested: Boolean = true
) {
    fun validateShortRefreshSettings() {
        require(flowRefreshSeconds in 5..120) { "فاصله جریان سفارش باید بین 5 تا 120 ثانیه باشد" }
        require(smartRefreshSeconds in 10..120) { "فاصله پول هوشمند باید بین 10 تا 120 ثانیه باشد" }
    }

    fun validateMidRefreshSettings() {
        require(flowMidRefreshSeconds in 30..300) { "فاصله میان‌مدت جریان سفارش باید بین 30 تا 300 ثانیه باشد" }
        require(smartMidRefreshSeconds in 30..300) { "فاصله میان‌مدت پول هوشمند باید بین 30 تا 300 ثانیه باشد" }
    }

    fun validateRefreshSettings() {
        validateShortRefreshSettings()
        validateMidRefreshSettings()
    }

    fun toAlertConfig() = AlertConfig(dropShortPct, dropPeakPct, volumeMultiple, cooldownMs)
}
