package ir.miaad.optionheatmap.core.archive

import java.util.UUID

/**
 * Immutable observation envelope. The UUID is created with the envelope, never by a
 * database retry, and remains stable for the lifetime of this observation.
 */
data class EngineObservation(
    val observationId: String,
    val engineType: ArchiveEngineType,
    val timestampMs: Long,
    val score: Double,
    val bias: String,
    val price: Double,
    val symbol: String,
    val insCode: String
) {
    init {
        require(runCatching { UUID.fromString(observationId).version() == 4 }.getOrDefault(false)) {
            "observationId must be a UUIDv4"
        }
        require(symbol.isNotBlank()) { "symbol must not be blank" }
        require(insCode.isNotBlank()) { "insCode must not be blank" }
        val allowedBiases = when (engineType) {
            ArchiveEngineType.FLOW_SHORT, ArchiveEngineType.SMART_MONEY_SHORT ->
                setOf("خرید کوتاه", "فروش کوتاه", "خنثی")
            ArchiveEngineType.FLOW_MID, ArchiveEngineType.SMART_MONEY_MID ->
                setOf("خرید میانی", "فروش میانی", "خنثی")
        }
        require(bias in allowedBiases) { "bias is not valid for $engineType" }
    }

    companion object {
        fun create(
            engineType: ArchiveEngineType,
            timestampMs: Long,
            score: Double,
            bias: String,
            price: Double,
            symbol: String,
            insCode: String
        ): EngineObservation = EngineObservation(
            observationId = UUID.randomUUID().toString(),
            engineType = engineType,
            timestampMs = timestampMs,
            score = score,
            bias = bias,
            price = price,
            symbol = symbol,
            insCode = insCode
        )
    }
}
