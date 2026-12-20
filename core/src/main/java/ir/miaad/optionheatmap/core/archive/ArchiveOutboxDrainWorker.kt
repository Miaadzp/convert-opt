package ir.miaad.optionheatmap.core.archive

import ir.miaad.optionheatmap.core.diagnostics.DiagnosticLog
import ir.miaad.optionheatmap.core.diagnostics.DiagnosticIssue
import ir.miaad.optionheatmap.core.diagnostics.DiagnosticSeverity
import ir.miaad.optionheatmap.core.diagnostics.DiagnosticStatusCenter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Periodically commits durable Outbox rows. A failed row remains pending and
 * blocks only its own lane until the next interval; the other lanes still drain.
 */
data class ArchiveOutboxDrainRuntimeSnapshot(
    val hasStarted: Boolean,
    val workerActive: Boolean,
    val cycleStartedAtMs: Long?,
    val lastProgressAtMs: Long?,
    val lastCycleFinishedAtMs: Long?,
    val intervalMs: Long
)

/** In-process lifecycle/progress signal for the archive doctor; no archive data is mutated. */
object ArchiveOutboxDrainMonitor {
    private val lock = Any()
    private var hasStarted = false
    private var workerActive = false
    private var cycleStartedAtMs: Long? = null
    private var lastProgressAtMs: Long? = null
    private var lastCycleFinishedAtMs: Long? = null
    private var intervalMs = 60_000L

    fun workerStarted(interval: Long) = synchronized(lock) {
        hasStarted = true
        workerActive = true
        intervalMs = interval
        cycleStartedAtMs = null
    }

    fun workerStopped() = synchronized(lock) {
        workerActive = false
        cycleStartedAtMs = null
    }

    fun cycleStarted() = synchronized(lock) {
        cycleStartedAtMs = System.currentTimeMillis()
        lastProgressAtMs = cycleStartedAtMs
    }

    fun progressed() = synchronized(lock) {
        lastProgressAtMs = System.currentTimeMillis()
    }

    fun cycleFinished() = synchronized(lock) {
        cycleStartedAtMs = null
        lastCycleFinishedAtMs = System.currentTimeMillis()
    }

    fun snapshot(): ArchiveOutboxDrainRuntimeSnapshot = synchronized(lock) {
        ArchiveOutboxDrainRuntimeSnapshot(
            hasStarted = hasStarted,
            workerActive = workerActive,
            cycleStartedAtMs = cycleStartedAtMs,
            lastProgressAtMs = lastProgressAtMs,
            lastCycleFinishedAtMs = lastCycleFinishedAtMs,
            intervalMs = intervalMs
        )
    }
}

class ArchiveOutboxDrainWorker(
    private val queues: ArchiveOutboxQueues,
    private val intervalMs: Long = DEFAULT_INTERVAL_MS,
    private val batchSize: Int = DEFAULT_BATCH_SIZE
) {
    init {
        require(intervalMs > 0L) { "intervalMs must be positive" }
        require(batchSize > 0) { "batchSize must be positive" }
    }

    fun start(scope: CoroutineScope): Job {
        val job = scope.launch {
            ArchiveOutboxDrainMonitor.workerStarted(intervalMs)
            DiagnosticLog.i("OH-ArchiveOutbox", "OUTBOX_DRAIN_WORKER_STARTED intervalMs=$intervalMs batchSize=$batchSize")
            try {
                while (isActive) {
                    delay(intervalMs)
                    drainOnce()
                }
            } finally {
                ArchiveOutboxDrainMonitor.workerStopped()
            }
        }
        job.invokeOnCompletion { ArchiveOutboxDrainMonitor.workerStopped() }
        return job
    }

    suspend fun drainOnce() {
        ArchiveOutboxDrainMonitor.cycleStarted()
        DiagnosticLog.i("OH-ArchiveOutbox", "OUTBOX_DRAIN_CYCLE_STARTED")
        try {
            drainLane("FLOW_SHORT", queues.flowShort)
            drainLane("FLOW_MID", queues.flowMid)
            drainLane("SMART_MONEY_SHORT", queues.smartMoneyShort)
            drainLane("SMART_MONEY_MID", queues.smartMoneyMid)
            DiagnosticLog.i("OH-ArchiveOutbox", "OUTBOX_DRAIN_CYCLE_FINISHED")
        } finally {
            ArchiveOutboxDrainMonitor.cycleFinished()
        }
    }

    private suspend fun drainLane(name: String, queue: ArchiveOutboxQueue) {
        var committedCount = 0
        try {
            while (true) {
                val batch = queue.pending(batchSize)
                if (batch.isEmpty()) {
                    DiagnosticStatusCenter.resolveExternalIssue("archive.outbox.$name")
                    if (committedCount > 0) DiagnosticLog.i("OH-ArchiveOutbox", "OUTBOX_LANE_DRAINED lane=$name committed=$committedCount")
                    return
                }
                DiagnosticLog.i("OH-ArchiveOutbox", "OUTBOX_BATCH_FOUND lane=$name count=${batch.size}")

                for (item in batch) {
                    try {
                        when (val result = queue.commit(item.observation.observationId).status) {
                            ArchiveCommitStatus.COMMITTED,
                            ArchiveCommitStatus.DUPLICATE_ACKNOWLEDGED -> {
                                committedCount++
                                ArchiveOutboxDrainMonitor.progressed()
                            }
                            ArchiveCommitStatus.NOT_FOUND,
                            ArchiveCommitStatus.OBSERVATION_ID_COLLISION -> {
                                val detail = "Outbox commit stopped lane=$name id=${item.observation.observationId} status=$result " +
                                    "day=${item.symbolSnapshot.day.dayKey} minuteIndex=${ArchiveTimePolicy.positionAt(item.observation.timestampMs)?.minuteIndex} " +
                                    "symbol=${item.observation.symbol} insCode=${item.observation.insCode} timestampMs=${item.observation.timestampMs}"
                                DiagnosticLog.e("OH-ArchiveOutbox", detail)
                                DiagnosticStatusCenter.reportExternalIssue(DiagnosticIssue(
                                    "archive.outbox.$name", "صف آرشیو", DiagnosticSeverity.ERROR,
                                    "ثبت داده در آرشیو متوقف شده است", detail
                                ))
                                return
                            }
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        val detail = "Outbox commit failed lane=$name id=${item.observation.observationId}; row retained for next interval " +
                            "day=${item.symbolSnapshot.day.dayKey} minuteIndex=${ArchiveTimePolicy.positionAt(item.observation.timestampMs)?.minuteIndex} " +
                            "symbol=${item.observation.symbol} insCode=${item.observation.insCode} timestampMs=${item.observation.timestampMs}: ${error.message}"
                        DiagnosticLog.e("OH-ArchiveOutbox", detail, error)
                        DiagnosticStatusCenter.reportExternalIssue(DiagnosticIssue(
                            "archive.outbox.$name", "صف آرشیو", DiagnosticSeverity.ERROR,
                            "ثبت داده در آرشیو ناموفق است", detail
                        ))
                        return
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            val detail = "Could not read pending rows lane=$name: ${error.message}"
            DiagnosticLog.e("OH-ArchiveOutbox", detail, error)
            DiagnosticStatusCenter.reportExternalIssue(DiagnosticIssue(
                "archive.outbox.$name", "صف آرشیو", DiagnosticSeverity.ERROR,
                "خواندن صف آرشیو ناموفق است", detail
            ))
        }
    }

    private companion object {
        const val DEFAULT_INTERVAL_MS = 60_000L
        const val DEFAULT_BATCH_SIZE = 100
    }
}
