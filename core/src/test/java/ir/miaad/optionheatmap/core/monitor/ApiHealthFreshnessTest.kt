package ir.miaad.optionheatmap.core.monitor

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApiHealthFreshnessTest {
    @Test
    fun recentEndpointErrorIsActive() {
        val health = ApiHealth(
            status = DataFreshness.ERROR,
            message = "temporary failure",
            lastAttemptMs = 95_000L
        )

        assertTrue(health.hasRecentError(nowMs = 100_000L, maxAgeMs = 10_000L))
    }

    @Test
    fun oldEndpointErrorIsNotActive() {
        val health = ApiHealth(
            status = DataFreshness.ERROR,
            message = "previous session failure",
            lastAttemptMs = 50_000L
        )

        assertFalse(health.hasRecentError(nowMs = 100_000L, maxAgeMs = 10_000L))
    }

    @Test
    fun restoredErrorWithoutAttemptTimestampIsNotActive() {
        val restoredHealth = ApiHealth(
            status = DataFreshness.ERROR,
            message = "persisted failure"
        )

        assertFalse(restoredHealth.hasRecentError(nowMs = 100_000L, maxAgeMs = 10_000L))
    }

    @Test
    fun futureAttemptTimestampIsNotActive() {
        val health = ApiHealth(
            status = DataFreshness.ERROR,
            lastAttemptMs = 101_000L
        )

        assertFalse(health.hasRecentError(nowMs = 100_000L, maxAgeMs = 10_000L))
    }

    @Test
    fun successfulEndpointIsNeverAnActiveError() {
        val health = ApiHealth(
            status = DataFreshness.FRESH,
            lastAttemptMs = 100_000L
        )

        assertFalse(health.hasRecentError(nowMs = 100_000L, maxAgeMs = 10_000L))
    }
}
