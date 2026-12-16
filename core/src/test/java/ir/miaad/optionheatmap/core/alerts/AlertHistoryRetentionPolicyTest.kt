package ir.miaad.optionheatmap.core.alerts

import ir.miaad.optionheatmap.core.archive.AlertHistoryDay
import org.junit.Assert.assertEquals
import org.junit.Test

class AlertHistoryRetentionPolicyTest {
    @Test
    fun expiresOldestOfTwentyOneDistinctAlertDates() {
        val days = (1L..21L).map { AlertHistoryDay("1405/01/${it.toString().padStart(2, '0')}", it) }
        assertEquals(listOf("1405/01/01"), AlertHistoryRetentionPolicy.expiredDays(days))
    }

    @Test
    fun repeatedAlertsOnSameDateConsumeOnlyOneRetentionSlot() {
        val days = listOf(
            AlertHistoryDay("1405/01/03", 3),
            AlertHistoryDay("1405/01/03", 3),
            AlertHistoryDay("1405/01/02", 2)
        )
        assertEquals(emptyList<String>(), AlertHistoryRetentionPolicy.expiredDays(days))
    }

    @Test
    fun noAlertDatesMeansNothingExpires() {
        assertEquals(emptyList<String>(), AlertHistoryRetentionPolicy.expiredDays(emptyList()))
    }
}
