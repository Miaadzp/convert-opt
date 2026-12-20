package ir.miaad.optionheatmap.core.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    @Test
    fun repeatingTheSameActiveIssueDoesNotCreateOrTouchAnEvent() {
        val existing = event(
            id = "network.offline.period-1",
            issueId = "network.offline",
            startedAt = 1_000L,
            lastSeenAt = 2_000L
        )
        val updated = DiagnosticEventStore.reconcileEvents(
            listOf(existing),
            listOf(issue("network.offline")),
            now = 3_000L
        )

        assertEquals(listOf(existing), updated)
    }

    @Test
    fun resolvingAndReactivatingAnIssueCreatesDistinctPeriods() {
        val first = event(
            id = "network.offline.period-1",
            issueId = "network.offline",
            startedAt = 1_000L,
            lastSeenAt = 1_000L
        )
        val resolved = DiagnosticEventStore.reconcileEvents(
            listOf(first),
            emptyList(),
            now = 2_000L
        )
        val reactivated = DiagnosticEventStore.reconcileEvents(
            resolved,
            listOf(issue("network.offline")),
            now = 3_000L
        )

        assertEquals(2, reactivated.size)
        assertEquals(1, reactivated.count { it.resolvedAtMs == null })
        assertEquals(2_000L, reactivated.single { it.id == first.id }.resolvedAtMs)
        assertNotEquals(first.id, reactivated.single { it.resolvedAtMs == null }.id)
    }

    @Test
    fun activeIssueSurvivesTheOneHourWindowWhileExpiredResolvedHistoryIsRemoved() {
        val now = 10_000_000L
        val olderThanOneHour = now - 3_600_001L
        val active = event(
            id = "network.offline.period-1",
            issueId = "network.offline",
            startedAt = olderThanOneHour,
            lastSeenAt = olderThanOneHour
        )
        val expired = event(
            id = "calendar.stale.period-1",
            issueId = "calendar.stale",
            startedAt = olderThanOneHour,
            lastSeenAt = olderThanOneHour,
            resolvedAt = olderThanOneHour
        )

        val retained = DiagnosticEventStore.reconcileEvents(
            listOf(active, expired),
            listOf(issue("network.offline")),
            now
        )

        assertEquals(1, retained.size)
        assertEquals(active.id, retained.single().id)
        assertNull(retained.single().resolvedAtMs)
    }

    @Test
    fun resolvedHistoryHasAHardCapacity() {
        val now = 10_000_000L
        val events = (0 until 250).map { index ->
            event(
                id = "resolved.$index",
                issueId = "resolved.$index",
                startedAt = now - index,
                lastSeenAt = now - index,
                resolvedAt = now - index
            )
        }

        val retained = DiagnosticEventStore.reconcileEvents(events, emptyList(), now)

        assertEquals(DiagnosticEventStore.MAX_EVENTS, retained.size)
        assertTrue(retained.all { it.resolvedAtMs != null })
    }

    private fun issue(id: String) = DiagnosticIssue(
        id = id,
        component = "network",
        severity = DiagnosticSeverity.ERROR,
        title = "Offline",
        detail = "No connection"
    )

    private fun event(
        id: String,
        issueId: String,
        startedAt: Long,
        lastSeenAt: Long,
        resolvedAt: Long? = null
    ) = DiagnosticEvent(
        id = id,
        issueId = issueId,
        component = "network",
        severity = DiagnosticSeverity.ERROR,
        title = "Offline",
        detail = "No connection",
        startedAtMs = startedAt,
        lastSeenAtMs = lastSeenAt,
        resolvedAtMs = resolvedAt
    )

    private fun assertInvalid(payload: String) {
        try {
            DiagnosticEventStore.decodePayload(payload)
            fail("Expected malformed history to be rejected")
        } catch (_: org.json.JSONException) {
            // Expected: malformed history must never be partially accepted.
        }
    }
}
