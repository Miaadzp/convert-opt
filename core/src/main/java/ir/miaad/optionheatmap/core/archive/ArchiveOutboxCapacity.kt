package ir.miaad.optionheatmap.core.archive

/**
 * Capacity is shared by all four logical queues in the single Room database.
 * GB is decimal here: 1 GB = 1,000,000,000 bytes.
 */
object ArchiveOutboxCapacityPolicy {
    const val CAPACITY_BYTES: Long = 1_000_000_000L
    const val WARNING_BYTES: Long = 700_000_000L
    const val DELETE_BATCH_SIZE: Int = 100
}

data class ArchiveOutboxCapacityStatus(
    val pendingBytes: Long,
    val capacityBytes: Long,
    val warningThresholdBytes: Long
) {
    val remainingBytes: Long
        get() = (capacityBytes - pendingBytes).coerceAtLeast(0L)

    val consumedPercent: Double
        get() = pendingBytes.toDouble() * 100.0 / capacityBytes.toDouble()

    val warningActive: Boolean
        get() = pendingBytes >= warningThresholdBytes
}

/**
 * Stable logical payload accounting, not SQLite page/file accounting.
 * Text values are measured as UTF-8; numeric fields use their declared
 * fixed-width representation. The same formula is used by migration 1 -> 2.
 */
internal object ArchiveOutboxPayloadSizer {
    fun sizeOf(
        observation: EngineObservation,
        dayKey: String,
        gregorianEpochDay: Long,
        minuteIndex: Int,
        fullName: String?,
        orderIndex: Int?,
        queuedAtMs: Long
    ): Long {
        val textBytes =
            observation.observationId.utf8Size() +
                observation.engineType.name.utf8Size() +
                observation.bias.utf8Size() +
                observation.symbol.utf8Size() +
                observation.insCode.utf8Size() +
                dayKey.utf8Size() +
                (fullName?.utf8Size() ?: 0L)

        // timestamp, score, price, epoch day, minute index, queued-at timestamp
        val optionalOrderIndexBytes = if (orderIndex == null) 0L else 4L
        val numericBytes = 8L + 8L + 8L + 8L + 4L + 8L + optionalOrderIndexBytes

        // Keep the sizing contract explicit and aligned with the persisted row.
        require(minuteIndex >= 0)
        require(queuedAtMs >= 0L)
        require(gregorianEpochDay >= 0L)
        return textBytes + numericBytes
    }

    private fun String.utf8Size(): Long = toByteArray(Charsets.UTF_8).size.toLong()
}
