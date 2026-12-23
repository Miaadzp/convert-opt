package ir.miaad.optionheatmap.core.diagnostics

import ir.miaad.optionheatmap.core.calendar.CalendarUiState
import ir.miaad.optionheatmap.core.calendar.WorkCalendarRepository
import ir.miaad.optionheatmap.core.data.WatchlistItem
import ir.miaad.optionheatmap.core.monitor.ApiHealth
import ir.miaad.optionheatmap.core.monitor.DataFreshness
import ir.miaad.optionheatmap.core.monitor.MonitorSymbolSnapshot
import ir.miaad.optionheatmap.core.network.ConnectionRecoveryPhase
import ir.miaad.optionheatmap.core.network.ConnectionRecoveryStatus
import ir.miaad.optionheatmap.core.settings.AppSettings
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class DiagnosticStatusCenterTest {
    @Test
    fun disabledMonitoringHasOneClearReason() {
        val issues = DiagnosticStatusCenter.evaluate(
            baseInput(settings = AppSettings(monitoringRequested = false))
        )

        assertEquals(listOf("monitoring.off"), issues.map { it.id })
    }

    @Test
    fun connectionFailurePreventsMisleadingSecondaryReasons() {
        val issues = DiagnosticStatusCenter.evaluate(
            baseInput(
                connection = ConnectionRecoveryStatus(
                    phase = ConnectionRecoveryPhase.RETRYING,
                    retryAttempt = 4,
                    nextAttemptAtMs = 123_456L
                )
            )
        )

        assertEquals(listOf("connection.retrying"), issues.map { it.id })
        assertFalse(issues.single().detail.contains("123456"))
    }

    @Test
    fun endpointFailuresAreAggregatedAcrossSymbols() {
        val now = LocalDate.of(2026, 12, 19)
            .atTime(10, 0)
            .atZone(ZoneId.of("Asia/Tehran"))
            .toInstant()
            .toEpochMilli()
        val failedHealth = ApiHealth(
            status = DataFreshness.ERROR,
            lastAttemptMs = now,
            message = "timeout"
        )
        val watchlist = listOf(
            WatchlistItem("1", "A", "A"),
            WatchlistItem("2", "B", "B")
        )
        val snapshots = watchlist.map { item ->
            MonitorSymbolSnapshot(
                symbol = item.symbol,
                insCode = item.insCode,
                infoHealth = failedHealth,
                priceHealth = failedHealth,
                bestHealth = failedHealth
            )
        }

        val issues = DiagnosticStatusCenter.evaluate(
            baseInput(
                watchlist = watchlist,
                snapshots = snapshots,
                nowMs = now
            )
        )

        assertEquals(1, issues.count { it.id == "data.info" })
        assertEquals(1, issues.count { it.id == "data.price" })
        assertEquals(1, issues.count { it.id == "data.best" })
        assertFalse(issues.any { it.id.contains(".1") || it.id.contains(".2") })
    }

    @Test
    fun onlyKnownOutboxLanesAreRestoredAsExternalIssues() {
        val activeLane = event(
            id = "archive.outbox.FLOW_SHORT.period-1",
            issueId = "archive.outbox.FLOW_SHORT"
        )
        val legacyArchive = event(
            id = "archive.integrity",
            issueId = "archive.integrity"
        )
        val resolvedLane = event(
            id = "archive.outbox.FLOW_MID.period-1",
            issueId = "archive.outbox.FLOW_MID",
            resolvedAtMs = 2_000L
        )

        val restored = DiagnosticStatusCenter.restorableExternalIssues(
            listOf(activeLane, legacyArchive, resolvedLane)
        )

        assertEquals(setOf("archive.outbox.FLOW_SHORT"), restored.keys)
    }

    @Test
    fun disabledMonitoringHidesExternalIssues() {
        val evaluated = DiagnosticStatusCenter.evaluate(
            baseInput(settings = AppSettings(monitoringRequested = false))
        )
        val external = DiagnosticIssue(
            "archive.outbox.FLOW_SHORT",
            "صف آرشیو",
            DiagnosticSeverity.ERROR,
            "ثبت داده در آرشیو متوقف شده است",
            "detail"
        )

        assertEquals(
            listOf("monitoring.off"),
            DiagnosticStatusCenter.mergeExternalIssues(
                evaluated,
                listOf(external),
                monitoringRequested = false
            ).map { it.id }
        )
        assertEquals(
            listOf("archive.outbox.FLOW_SHORT"),
            DiagnosticStatusCenter.mergeExternalIssues(
                DiagnosticStatusCenter.evaluate(baseInput()),
                listOf(external),
                monitoringRequested = true
            ).map { it.id }
        )
    }

    private fun event(
        id: String,
        issueId: String,
        resolvedAtMs: Long? = null
    ) = DiagnosticEvent(
        id = id,
        issueId = issueId,
        component = "صف آرشیو",
        severity = DiagnosticSeverity.ERROR,
        title = "ثبت داده در آرشیو متوقف شده است",
        detail = "detail",
        startedAtMs = 1_000L,
        lastSeenAtMs = 1_000L,
        resolvedAtMs = resolvedAtMs
    )

    private fun baseInput(
        settings: AppSettings = AppSettings(monitoringRequested = true),
        watchlist: List<WatchlistItem> = emptyList(),
        snapshots: List<MonitorSymbolSnapshot> = emptyList(),
        connection: ConnectionRecoveryStatus =
            ConnectionRecoveryStatus(ConnectionRecoveryPhase.CONNECTED),
        nowMs: Long = 1_800_000_000_000L
    ): DiagnosticEvaluationInput {
        val jalaliYear = WorkCalendarRepository.jalaliDateAt(nowMs).year
        return DiagnosticEvaluationInput(
        settings = settings,
        watchlist = watchlist,
        snapshots = snapshots,
        connection = connection,
        calendar = CalendarUiState(
            officialHolidays = setOf("$jalaliYear/01/01"),
            lastUpdatedMs = nowMs
        ),
        serviceActive = true,
        flowShort = emptyMap(),
        smartShort = emptyMap(),
        flowMid = emptyMap(),
        smartMid = emptyMap(),
        nowMs = nowMs
        )
    }
}
