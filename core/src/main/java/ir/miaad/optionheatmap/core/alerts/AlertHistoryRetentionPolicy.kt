package ir.miaad.optionheatmap.core.alerts

import ir.miaad.optionheatmap.core.archive.AlertHistoryDay

/** Retains the newest 20 distinct Jalali dates that actually contain alerts. */
object AlertHistoryRetentionPolicy {
    const val MAX_DAYS = 20

    /** Returns expired day keys in oldest-first deletion order. */
    fun expiredDays(daysWithAlerts: Collection<AlertHistoryDay>): List<String> =
        daysWithAlerts
            .distinctBy { it.dayKey }
            .sortedWith(compareByDescending<AlertHistoryDay> { it.gregorianEpochDay }.thenByDescending { it.dayKey })
            .drop(MAX_DAYS)
            .sortedWith(compareBy<AlertHistoryDay> { it.gregorianEpochDay }.thenBy { it.dayKey })
            .map { it.dayKey }
}
