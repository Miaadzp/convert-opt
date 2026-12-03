package ir.miaad.optionheatmap.core.archive

import ir.miaad.optionheatmap.core.diagnostics.DiagnosticLog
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
class ArchiveOutboxDrainWorker(
    private val queues: ArchiveOutboxQueues,
    private val intervalMs: Long = DEFAULT_INTERVAL_MS,
    private val batchSize: Int = DEFAULT_BATCH_SIZE
) {
    init {
        require(intervalMs > 0L) { "intervalMs must be positive" }
        require(batchSize > 0) { "batchSize must be positive" }
    }

    fun start(scope: CoroutineScope): Job = scope.launch {
        while (isActive) {
            delay(intervalMs)
            drainOnce()
        }
    }

    suspend fun drainOnce() {
        drainLane("FLOW_SHORT", queues.flowShort)
        drainLane("FLOW_MID", queues.flowMid)
        drainLane("SMART_MONEY_SHORT", queues.smartMoneyShort)
        drainLane("SMART_MONEY_MID", queues.smartMoneyMid)
    }

    private suspend fun drainLane(name: String, queue: ArchiveOutboxQueue) {
        try {
            while (true) {
                val batch = queue.pending(batchSize)
                if (batch.isEmpty()) return

                for (item in batch) {
                    try {
                        when (val result = queue.commit(item.observation.observationId).status) {
                            ArchiveCommitStatus.COMMITTED,
                            ArchiveCommitStatus.DUPLICATE_ACKNOWLEDGED -> Unit
                            ArchiveCommitStatus.NOT_FOUND,
                            ArchiveCommitStatus.OBSERVATION_ID_COLLISION -> {
                                DiagnosticLog.e(
                                    "OH-ArchiveOutbox",
                                    "Outbox commit stopped lane=$name id=${item.observation.observationId} status=$result"
                                )
                                return
                            }
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        DiagnosticLog.e(
                            "OH-ArchiveOutbox",
                            "Outbox commit failed lane=$name id=${item.observation.observationId}; row retained for next interval",
                            error
                        )
                        return
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            DiagnosticLog.e("OH-ArchiveOutbox", "Could not read pending rows lane=$name", error)
        }
    }

    private companion object {
        const val DEFAULT_INTERVAL_MS = 60_000L
        const val DEFAULT_BATCH_SIZE = 100
    }
}
