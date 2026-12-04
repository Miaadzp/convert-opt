package ir.miaad.optionheatmap.core.archive

/**
 * A queue handle is permanently bound to one EngineType. All four handles share
 * the same Room file while exposing independent enqueue/read/acknowledgement lanes.
 */
class ArchiveOutboxQueue internal constructor(
    val engineType: ArchiveEngineType,
    private val storage: ArchiveStorage
) {
    suspend fun enqueue(
        observation: EngineObservation,
        symbolSnapshot: ArchiveSymbolSnapshot
    ): ArchiveEnqueueResult {
        require(observation.engineType == engineType) {
            "Observation EngineType does not match this Outbox queue"
        }
        return storage.enqueue(observation, symbolSnapshot)
    }

    suspend fun pending(limit: Int = 100): List<ArchiveOutboxItem> =
        storage.pending(engineType, limit)

    suspend fun pendingCount(): Long = storage.pendingCount(engineType)

    suspend fun commit(observationId: String): ArchiveCommitResult =
        storage.commitOutbox(observationId, engineType)
}

/** The four independent durable queue lanes for the four archive engines. */
class ArchiveOutboxQueues(private val storage: ArchiveStorage) {
    suspend fun capacityStatus(): ArchiveOutboxCapacityStatus = storage.capacityStatus()

    suspend fun enqueueFlowPair(
        shortObservation: EngineObservation,
        midObservation: EngineObservation,
        snapshot: ArchiveSymbolSnapshot
    ): List<ArchiveEnqueueResult> {
        require(shortObservation.engineType == ArchiveEngineType.FLOW_SHORT)
        require(midObservation.engineType == ArchiveEngineType.FLOW_MID)
        return storage.enqueueBatch(
            listOf(shortObservation to snapshot, midObservation to snapshot)
        )
    }

    suspend fun enqueueSmartMoneyPair(
        shortObservation: EngineObservation,
        midObservation: EngineObservation,
        snapshot: ArchiveSymbolSnapshot
    ): List<ArchiveEnqueueResult> {
        require(shortObservation.engineType == ArchiveEngineType.SMART_MONEY_SHORT)
        require(midObservation.engineType == ArchiveEngineType.SMART_MONEY_MID)
        return storage.enqueueBatch(
            listOf(shortObservation to snapshot, midObservation to snapshot)
        )
    }

    suspend fun evictionHistory(limit: Int = 100): List<ArchiveOutboxEvictionAuditEntity> =
        storage.evictionHistory(limit)

    val flowShort = ArchiveOutboxQueue(ArchiveEngineType.FLOW_SHORT, storage)
    val flowMid = ArchiveOutboxQueue(ArchiveEngineType.FLOW_MID, storage)
    val smartMoneyShort = ArchiveOutboxQueue(ArchiveEngineType.SMART_MONEY_SHORT, storage)
    val smartMoneyMid = ArchiveOutboxQueue(ArchiveEngineType.SMART_MONEY_MID, storage)
}
