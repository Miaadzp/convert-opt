package ir.miaad.optionheatmap.core.monitor

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Instant
import java.time.ZoneId

/** In-memory minute aggregates populated by the short engines for the later block/archive stage. */
data class ShortMinuteBucket(
    val flowBuyMax: Double = 0.0,
    val flowSellMax: Double = 0.0,
    val flowBuyCount: Int = 0,
    val flowSellCount: Int = 0,
    val smartBuyMax: Double = 0.0,
    val smartSellMax: Double = 0.0,
    val smartBuyCount: Int = 0,
    val smartSellCount: Int = 0,
    val priceSum: Double = 0.0,
    val priceCount: Int = 0,
    val lastPrice: Double = 0.0,
    val flowBuyFirstAtMs: Long = 0L,
    val flowSellFirstAtMs: Long = 0L,
    val smartBuyFirstAtMs: Long = 0L,
    val smartSellFirstAtMs: Long = 0L
)

object ShortEngineHistoryStore {
    private val zone = ZoneId.of("Asia/Tehran")
    private val mutableBuckets = MutableStateFlow<Map<String, Map<Int, ShortMinuteBucket>>>(emptyMap())
    val buckets: StateFlow<Map<String, Map<Int, ShortMinuteBucket>>> = mutableBuckets.asStateFlow()

    @Synchronized
    fun recordFlowScore(symbol: String, score: Double, price: Double, timestampMs: Long) {
        record(symbol, price, timestampMs) { bucket ->
            when {
                score > 0.3 -> bucket.copy(
                    flowBuyMax = maxOf(bucket.flowBuyMax, score),
                    flowBuyCount = bucket.flowBuyCount + 1,
                    flowBuyFirstAtMs = if (bucket.flowBuyFirstAtMs == 0L) timestampMs else bucket.flowBuyFirstAtMs
                )
                score < -0.3 -> bucket.copy(
                    flowSellMax = maxOf(bucket.flowSellMax, -score),
                    flowSellCount = bucket.flowSellCount + 1,
                    flowSellFirstAtMs = if (bucket.flowSellFirstAtMs == 0L) timestampMs else bucket.flowSellFirstAtMs
                )
                else -> bucket
            }
        }
    }

    @Synchronized
    fun recordSmartScore(symbol: String, score: Double, price: Double, timestampMs: Long) {
        record(symbol, price, timestampMs) { bucket ->
            when {
                score > 0.3 -> bucket.copy(
                    smartBuyMax = maxOf(bucket.smartBuyMax, score),
                    smartBuyCount = bucket.smartBuyCount + 1,
                    smartBuyFirstAtMs = if (bucket.smartBuyFirstAtMs == 0L) timestampMs else bucket.smartBuyFirstAtMs
                )
                score < -0.3 -> bucket.copy(
                    smartSellMax = maxOf(bucket.smartSellMax, -score),
                    smartSellCount = bucket.smartSellCount + 1,
                    smartSellFirstAtMs = if (bucket.smartSellFirstAtMs == 0L) timestampMs else bucket.smartSellFirstAtMs
                )
                else -> bucket
            }
        }
    }

    private fun record(
        symbol: String,
        price: Double,
        timestampMs: Long,
        updateScore: (ShortMinuteBucket) -> ShortMinuteBucket
    ) {
        if (symbol.isBlank()) return
        val local = Instant.ofEpochMilli(timestampMs).atZone(zone)
        val minuteOfDay = local.hour * 60 + local.minute
        val marketStart = 8 * 60 + 45
        val marketEnd = 12 * 60 + 30
        if (minuteOfDay !in marketStart until marketEnd) return
        val minuteIndex = minuteOfDay - marketStart
        val byMinute = mutableBuckets.value[symbol].orEmpty()
        val current = byMinute[minuteIndex] ?: ShortMinuteBucket()
        val priced = if (price.isFinite() && price > 0.0) {
            current.copy(priceSum = current.priceSum + price, priceCount = current.priceCount + 1, lastPrice = price)
        } else current
        val updated = updateScore(priced)
        mutableBuckets.value = mutableBuckets.value + (symbol to (byMinute + (minuteIndex to updated)))
    }
}
