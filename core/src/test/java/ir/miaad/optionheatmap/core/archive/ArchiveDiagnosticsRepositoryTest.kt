package ir.miaad.optionheatmap.core.archive

import org.junit.Assert.assertEquals
import org.junit.Test

class ArchiveDiagnosticsRepositoryTest {
    private val runtime = ArchiveOutboxDrainRuntimeSnapshot(
        hasStarted = true,
        workerActive = true,
        cycleStartedAtMs = 100_000L,
        lastProgressAtMs = 100_000L,
        lastCycleFinishedAtMs = null,
        intervalMs = 60_000L
    )

    @Test
    fun emptyQueueIsIdleEvenWhenWorkerHasNotStarted() {
        val status = ArchiveDiagnosticsRepository.outboxDrainHealth(
            pendingCount = 0L,
            runtime = runtime.copy(hasStarted = false, workerActive = false),
            nowMs = 500_000L
        )

        assertEquals(ArchiveOutboxDrainHealth.IDLE, status)
    }

    @Test
    fun pendingQueueWaitsWhenWorkerHasNeverStarted() {
        val status = ArchiveDiagnosticsRepository.outboxDrainHealth(
            pendingCount = 3L,
            runtime = runtime.copy(hasStarted = false, workerActive = false),
            nowMs = 110_000L
        )

        assertEquals(ArchiveOutboxDrainHealth.WAITING_FOR_WORKER, status)
    }

    @Test
    fun pendingQueueReportsStoppedWorker() {
        val status = ArchiveDiagnosticsRepository.outboxDrainHealth(
            pendingCount = 3L,
            runtime = runtime.copy(workerActive = false),
            nowMs = 110_000L
        )

        assertEquals(ArchiveOutboxDrainHealth.STOPPED_WITH_PENDING, status)
    }

    @Test
    fun activeCycleWithoutProgressBeyondTwoIntervalsIsStalled() {
        val status = ArchiveDiagnosticsRepository.outboxDrainHealth(
            pendingCount = 3L,
            runtime = runtime,
            nowMs = 221_000L
        )

        assertEquals(ArchiveOutboxDrainHealth.STALLED, status)
    }

    @Test
    fun recentProgressKeepsCycleActive() {
        val status = ArchiveDiagnosticsRepository.outboxDrainHealth(
            pendingCount = 3L,
            runtime = runtime.copy(lastProgressAtMs = 210_000L),
            nowMs = 221_000L
        )

        assertEquals(ArchiveOutboxDrainHealth.ACTIVE, status)
    }
}
