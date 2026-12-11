package ir.miaad.optionheatmap.core.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

class DiagnosticEventStoreTest {
    private val validEvent = """{"id":"network.offline","component":"network","severity":"ERROR","title":"Offline","detail":"No connection","startedAtMs":1000,"lastSeenAtMs":2000,"resolvedAtMs":null}"""

    @Test
    fun decodesACompleteValidHistory() {
        val events = DiagnosticEventStore.decodePayload("[$validEvent]")
        assertEquals(1, events.size)
        assertEquals("network.offline", events.single().id)
        assertEquals(2_000L, events.single().lastSeenAtMs)
    }

    @Test
    fun rejectsNonObjectEntriesInsteadOfSilentlySkippingThem() {
        assertInvalid("""[null]""")
    }

    @Test
    fun rejectsMissingFieldsInsteadOfReplacingThemWithDefaults() {
        assertInvalid("""[{"id":"x"}]""")
    }

    @Test
    fun rejectsUnknownSeverityInsteadOfDowngradingIt() {
        assertInvalid(validEvent.replace("ERROR", "CRITICAL"))
    }

    @Test
    fun rejectsStringTimestamps() {
        assertInvalid(validEvent.replace("1000", "\"1000\""))
    }

    @Test
    fun rejectsDuplicateEventIdsInsteadOfOverwritingHistory() {
        assertInvalid("[$validEvent,$validEvent]")
    }

    private fun assertInvalid(payload: String) {
        try {
            DiagnosticEventStore.decodePayload(payload)
            fail("Expected malformed history to be rejected")
        } catch (_: org.json.JSONException) {
            // Expected: malformed history must never be partially accepted.
        }
    }
}
