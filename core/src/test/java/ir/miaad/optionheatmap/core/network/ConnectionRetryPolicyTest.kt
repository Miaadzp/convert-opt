package ir.miaad.optionheatmap.core.network

import org.junit.Assert.assertEquals
import org.junit.Test

class ConnectionRetryPolicyTest {
    @Test
    fun retryScheduleUsesConfiguredBackoffAndCapsAtTenMinutes() {
        val expectedSeconds = listOf(5L, 10L, 20L, 30L, 60L, 120L, 300L, 600L, 600L, 600L)
        val actualSeconds = (1..10).map { ConnectionRetryPolicy.delayForAttempt(it) / 1_000L }
        assertEquals(expectedSeconds, actualSeconds)
    }

    @Test
    fun attemptNumbersBelowOneUseTheFirstDelay() {
        assertEquals(5_000L, ConnectionRetryPolicy.delayForAttempt(0))
        assertEquals(5_000L, ConnectionRetryPolicy.delayForAttempt(-1))
    }
}
