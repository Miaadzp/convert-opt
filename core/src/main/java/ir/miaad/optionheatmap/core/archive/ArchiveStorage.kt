package ir.miaad.optionheatmap.core.archive

import androidx.room.withTransaction
import ir.miaad.optionheatmap.core.calendar.JalaliDate
import ir.miaad.optionheatmap.core.calendar.WorkCalendarRepository
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

enum class ArchiveEnqueueResult {
    ENQUEUED,
    ALREADY_QUEUED,
    ALREADY_COMMITTED,
    OUTSIDE_SESSION,
    OBSERVATION_ID_COLLISION,
    PAYLOAD_EXCEEDS_CAPACITY,
    CAPACITY_UNAVAILABLE
}

enum class ArchiveCommitStatus {
    COMMITTED,
    DUPLICATE_ACKNOWLEDGED,
    NOT_FOUND,
    OBSERVATION_ID_COLLISION
}

data class ArchiveCommitResult(
    val status: ArchiveCommitStatus,
    val expiredDaysDeleted: Int = 0
)

data class ArchiveOutboxItem(
    val observation: EngineObservation,
    val symbolSnapshot: ArchiveSymbolSnapshot,
    val queuedAtMs: Long
)

/**
 * Room storage boundary. It owns durable enqueue, idempotent aggregate commit,
 * outbox acknowledgement, day reconciliation, and the 20-days-with-data retention rule.
 * It is deliberately not a Recorder or a worker and is not connected to Scheduler.
 */
class ArchiveStorage(
    private val database: ArchiveDatabase
) {
    private val dao = database.archiveDao()

    suspend fun enqueue(
        observation: EngineObservation,
        symbolSnapshot: ArchiveSymbolSnapshot
    ): ArchiveEnqueueResult {
        val position = ArchiveTimePolicy.positionAt(observation.timestampMs)
            ?: return ArchiveEnqueueResult.OUTSIDE_SESSION

        require(symbolSnapshot.day.dayKey == position.day.dayKey) {
            "Symbol snapshot day must match the observation's Tehran day"
        }
        require(symbolSnapshot.insCode == observation.insCode) {
            "Symbol snapshot insCode must match the observation"
        }
        require(symbolSnapshot.symbol == observation.symbol) {
            "Symbol snapshot symbol must match the observation"
        }

        val queuedAtMs = System.currentTimeMillis()
        val payloadBytes = ArchiveOutboxPayloadSizer.sizeOf(
            observation = observation,
            dayKey = position.day.dayKey,
            gregorianEpochDay = position.day.gregorianEpochDay,
            minuteIndex = position.minuteIndex,
            fullName = symbolSnapshot.fullName,
            orderIndex = symbolSnapshot.orderIndex,
            queuedAtMs = queuedAtMs
        )
        if (payloadBytes > ArchiveOutboxCapacityPolicy.CAPACITY_BYTES) {
            return ArchiveEnqueueResult.PAYLOAD_EXCEEDS_CAPACITY
        }

        val entity = ArchiveOutboxEntity(
            observationId = observation.observationId,
            engineType = observation.engineType.name,
            timestampMs = observation.timestampMs,
            score = observation.score,
            bias = observation.bias,
            price = observation.price,
            symbol = observation.symbol,
            insCode = observation.insCode,
            dayKey = position.day.dayKey,
            gregorianEpochDay = position.day.gregorianEpochDay,
            minuteIndex = position.minuteIndex,
            fullName = symbolSnapshot.fullName,
            orderIndex = symbolSnapshot.orderIndex,
            queuedAtMs = queuedAtMs,
            payloadSizeBytes = payloadBytes
        )

        // Each eviction batch is a short transaction (at most 100 rows).
        // SQLite's writer lock is released between batches.
        while (true) {
            val outcome: ArchiveEnqueueResult? = database.withTransaction {
                val receipt = dao.getReceipt(observation.observationId)
                if (receipt != null) {
                    return@withTransaction if (receipt.matches(observation, position)) {
                        ArchiveEnqueueResult.ALREADY_COMMITTED
                    } else {
                        ArchiveEnqueueResult.OBSERVATION_ID_COLLISION
                    }
                }

                val existing = dao.getOutbox(observation.observationId)
                if (existing != null) {
                    return@withTransaction if (
                        existing.matches(observation, position) &&
                        existing.fullName == symbolSnapshot.fullName &&
                        existing.orderIndex == symbolSnapshot.orderIndex
                    ) {
                        ArchiveEnqueueResult.ALREADY_QUEUED
                    } else {
                        ArchiveEnqueueResult.OBSERVATION_ID_COLLISION
                    }
                }

                val usedBytes = dao.sumPendingOutboxBytes()
                if (usedBytes <= ArchiveOutboxCapacityPolicy.CAPACITY_BYTES - payloadBytes) {
                    val rowId = dao.insertOutbox(entity)
                    return@withTransaction if (rowId == -1L) {
                        ArchiveEnqueueResult.OBSERVATION_ID_COLLISION
                    } else {
                        ArchiveEnqueueResult.ENQUEUED
                    }
                }

                val requiredBytes = usedBytes -
                    (ArchiveOutboxCapacityPolicy.CAPACITY_BYTES - payloadBytes)
                val candidates = dao.getOldestPendingOutbox(
                    ArchiveOutboxCapacityPolicy.DELETE_BATCH_SIZE
                )
                if (candidates.isEmpty()) {
                    return@withTransaction ArchiveEnqueueResult.CAPACITY_UNAVAILABLE
                }

                // Delete only the oldest prefix needed to free this batch's share.
                val oldest = mutableListOf<ArchiveOutboxEntity>()
                var freedBytes = 0L
                for (candidate in candidates) {
                    oldest += candidate
                    freedBytes += candidate.payloadSizeBytes
                    if (freedBytes >= requiredBytes) break
                }

                val batchId = java.util.UUID.randomUUID().toString()
                val deletedAtMs = System.currentTimeMillis()
                val auditRows = oldest.groupBy { it.engineType }.map { (engineType, rows) ->
                    ArchiveOutboxEvictionAuditEntity(
                        batchId = batchId,
                        engineType = engineType,
                        deletedCount = rows.size,
                        symbols = rows.map { it.symbol }.distinct().sorted().joinToString("\n"),
                        insCodes = rows.map { it.insCode }.distinct().sorted().joinToString("\n"),
                        firstTimestampMs = rows.minOf { it.timestampMs },
                        lastTimestampMs = rows.maxOf { it.timestampMs },
                        deletedBytes = rows.sumOf { it.payloadSizeBytes },
                        deletedAtMs = deletedAtMs
                    )
                }
                dao.insertOutboxEvictionAudits(auditRows)
                val deletedCount = dao.deleteOutboxRows(oldest.map { it.queueId })
                check(deletedCount == oldest.size) {
                    "Outbox eviction audit does not match the deleted row count"
                }
                null
            }

            if (outcome != null) return outcome
        }
    }

    suspend fun pending(engineType: ArchiveEngineType, limit: Int = 100): List<ArchiveOutboxItem> {
        require(limit > 0) { "limit must be positive" }
        return dao.getPendingOutbox(engineType.name, limit).map { row ->
            ArchiveOutboxItem(
                observation = row.toObservation(),
                symbolSnapshot = ArchiveSymbolSnapshot(
                    day = row.toDayKey(),
                    insCode = row.insCode,
                    symbol = row.symbol,
                    fullName = row.fullName,
                    orderIndex = row.orderIndex
                ),
                queuedAtMs = row.queuedAtMs
            )
        }
    }

    suspend fun pendingCount(engineType: ArchiveEngineType): Long =
        dao.countPendingOutbox(engineType.name)

    suspend fun capacityStatus(): ArchiveOutboxCapacityStatus {
        val pendingBytes = dao.sumPendingOutboxBytes()
        return ArchiveOutboxCapacityStatus(
            pendingBytes = pendingBytes,
            capacityBytes = ArchiveOutboxCapacityPolicy.CAPACITY_BYTES,
            warningThresholdBytes = ArchiveOutboxCapacityPolicy.WARNING_BYTES
        )
    }

    suspend fun evictionHistory(limit: Int = 100): List<ArchiveOutboxEvictionAuditEntity> {
        require(limit > 0) { "limit must be positive" }
        return dao.getOutboxEvictionAudit(limit)
    }

    /** Marks older OPEN days archived; it does not create an empty day for today. */
    suspend fun reconcileDay(): Int =
        database.withTransaction {
            dao.archiveOlderOpenDays(WorkCalendarRepository.currentJalaliDate().key())
        }

    /**
     * Atomically writes receipt + minute aggregate and acknowledges the durable
     * outbox row. A failed transaction leaves the outbox row pending.
     */
    internal suspend fun commitOutbox(
        observationId: String,
        expectedEngineType: ArchiveEngineType
    ): ArchiveCommitResult = database.withTransaction {
        val outbox = dao.getOutbox(observationId)
            ?: return@withTransaction ArchiveCommitResult(ArchiveCommitStatus.NOT_FOUND)
        if (outbox.engineType != expectedEngineType.name) {
            return@withTransaction ArchiveCommitResult(ArchiveCommitStatus.NOT_FOUND)
        }

        val observation = outbox.toObservation()
        val position = ArchiveMinutePosition(outbox.toDayKey(), outbox.minuteIndex)

        val existingReceipt = dao.getReceipt(observationId)
        if (existingReceipt != null) {
            if (!existingReceipt.matches(observation, position)) {
                return@withTransaction ArchiveCommitResult(
                    ArchiveCommitStatus.OBSERVATION_ID_COLLISION
                )
            }
            dao.acknowledgeOutbox(observationId)
            return@withTransaction ArchiveCommitResult(
                ArchiveCommitStatus.DUPLICATE_ACKNOWLEDGED
            )
        }

        val dayState = if (
            outbox.dayKey == WorkCalendarRepository.currentJalaliDate().key()
        ) "OPEN" else "ARCHIVED"

        dao.insertDay(
            ArchiveDayEntity(
                dayKey = outbox.dayKey,
                gregorianEpochDay = outbox.gregorianEpochDay,
                state = dayState,
                firstDataAtMs = outbox.timestampMs,
                lastDataAtMs = outbox.timestampMs,
                blockFormatVersion = 1
            )
        )
        dao.insertSymbol(
            ArchiveSymbolEntity(
                dayKey = outbox.dayKey,
                insCode = outbox.insCode,
                symbol = outbox.symbol,
                fullName = outbox.fullName,
                orderIndex = outbox.orderIndex
            )
        )

        val key = ArchiveMinuteKey(
            day = outbox.toDayKey(),
            insCode = outbox.insCode,
            engineType = observation.engineType,
            minuteIndex = outbox.minuteIndex
        )
        val current = dao.getEngineMinute(
            key.day.dayKey,
            key.insCode,
            key.engineType.name,
            key.minuteIndex
        )
        dao.upsertEngineMinute(aggregate(current, outbox))
        dao.updateDayDataRange(outbox.dayKey, outbox.timestampMs)

        val receiptId = dao.insertReceipt(outbox.toReceipt())
        if (receiptId == -1L) {
            throw IllegalStateException("Observation receipt was inserted concurrently")
        }

        dao.acknowledgeOutbox(observationId)

        // Only days backed by committed minute rows enter the 20-day policy.
        // Today is included whenever it has data; empty dates and holidays are not counted.
        val daysWithData = dao.getDaysWithData().map { it.toDayKey() }
        val expired = ArchiveRetentionPolicy.expiredDays(daysWithData)
        val deleted = if (expired.isEmpty()) 0
        else dao.deleteDays(expired.map { it.dayKey })

        ArchiveCommitResult(ArchiveCommitStatus.COMMITTED, deleted)
    }

    private fun aggregate(
        current: ArchiveEngineMinuteEntity?,
        row: ArchiveOutboxEntity
    ): ArchiveEngineMinuteEntity {
        val base = current ?: ArchiveEngineMinuteEntity(
            dayKey = row.dayKey,
            insCode = row.insCode,
            engineType = row.engineType,
            minuteIndex = row.minuteIndex,
            buyMaxScore = 0.0,
            sellMaxAbsScore = 0.0,
            buyCount = 0,
            sellCount = 0,
            firstBuyAtMs = null,
            firstSellAtMs = null,
            priceSum = 0.0,
            priceCount = 0,
            firstPrice = null,
            firstPriceAtMs = null,
            lastPrice = null,
            lastPriceAtMs = null,
            minPrice = null,
            maxPrice = null
        )

        val isBuy = row.bias.startsWith("خرید")
        val isSell = row.bias.startsWith("فروش")
        var updated = when {
            isBuy -> base.copy(
                buyMaxScore = max(base.buyMaxScore, row.score),
                buyCount = base.buyCount + 1,
                firstBuyAtMs = base.firstBuyAtMs?.let { min(it, row.timestampMs) } ?: row.timestampMs
            )
            isSell -> base.copy(
                sellMaxAbsScore = max(base.sellMaxAbsScore, abs(row.score)),
                sellCount = base.sellCount + 1,
                firstSellAtMs = base.firstSellAtMs?.let { min(it, row.timestampMs) } ?: row.timestampMs
            )
            else -> base
        }

        if (row.price.isFinite() && row.price > 0.0) {
            val firstIsEarlier = updated.firstPriceAtMs == null ||
                row.timestampMs < updated.firstPriceAtMs
            val lastIsLater = updated.lastPriceAtMs == null ||
                row.timestampMs > updated.lastPriceAtMs
            updated = updated.copy(
                priceSum = updated.priceSum + row.price,
                priceCount = updated.priceCount + 1,
                firstPrice = if (firstIsEarlier) row.price else updated.firstPrice,
                firstPriceAtMs = if (firstIsEarlier) row.timestampMs else updated.firstPriceAtMs,
                lastPrice = if (lastIsLater) row.price else updated.lastPrice,
                lastPriceAtMs = if (lastIsLater) row.timestampMs else updated.lastPriceAtMs,
                minPrice = updated.minPrice?.let { min(it, row.price) } ?: row.price,
                maxPrice = updated.maxPrice?.let { max(it, row.price) } ?: row.price
            )
        }
        return updated
    }

    private fun ArchiveOutboxEntity.toObservation() = EngineObservation(
        observationId = observationId,
        engineType = ArchiveEngineType.valueOf(engineType),
        timestampMs = timestampMs,
        score = score,
        bias = bias,
        price = price,
        symbol = symbol,
        insCode = insCode
    )

    private fun ArchiveOutboxEntity.toDayKey(): ArchiveDayKey {
        val parts = dayKey.split("/")
        require(parts.size == 3) { "Invalid Jalali archive day key: $dayKey" }
        return ArchiveDayKey(
            jalaliDate = JalaliDate(parts[0].toInt(), parts[1].toInt(), parts[2].toInt()),
            gregorianEpochDay = gregorianEpochDay
        )
    }

    private fun ArchiveDayEntity.toDayKey(): ArchiveDayKey {
        val parts = dayKey.split("/")
        require(parts.size == 3) { "Invalid Jalali archive day key: $dayKey" }
        return ArchiveDayKey(
            jalaliDate = JalaliDate(parts[0].toInt(), parts[1].toInt(), parts[2].toInt()),
            gregorianEpochDay = gregorianEpochDay
        )
    }

    private fun ArchiveOutboxEntity.toReceipt() = ArchiveObservationReceiptEntity(
        observationId = observationId,
        dayKey = dayKey,
        insCode = insCode,
        engineType = engineType,
        minuteIndex = minuteIndex,
        timestampMs = timestampMs,
        score = score,
        bias = bias,
        price = price,
        symbol = symbol
    )

    private fun ArchiveObservationReceiptEntity.matches(
        observation: EngineObservation,
        position: ArchiveMinutePosition
    ): Boolean =
        observationId == observation.observationId &&
            dayKey == position.day.dayKey &&
            insCode == observation.insCode &&
            engineType == observation.engineType.name &&
            minuteIndex == position.minuteIndex &&
            timestampMs == observation.timestampMs &&
            score == observation.score &&
            bias == observation.bias &&
            price == observation.price &&
            symbol == observation.symbol

    private fun ArchiveOutboxEntity.matches(
        observation: EngineObservation,
        position: ArchiveMinutePosition
    ): Boolean =
        observationId == observation.observationId &&
            dayKey == position.day.dayKey &&
            insCode == observation.insCode &&
            engineType == observation.engineType.name &&
            minuteIndex == position.minuteIndex &&
            timestampMs == observation.timestampMs &&
            score == observation.score &&
            bias == observation.bias &&
            price == observation.price &&
            symbol == observation.symbol
}
