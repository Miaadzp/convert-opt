package ir.miaad.optionheatmap.flowsmart

/**
 * Mirrors cell sizing and signal ordering in option-chain-smart-v2.9.html.
 * Each signal keeps its own strength-based width; chronology only decides which side is left.
 */
internal data class ArchiveCellPresentation(
    val hasBuy: Boolean,
    val hasSell: Boolean,
    val leftIsBuy: Boolean,
    val leftWeight: Double,
    val rightWeight: Double
)

internal fun archiveCellPresentation(
    buyScore: Double,
    sellScore: Double,
    buyCount: Long,
    sellCount: Long,
    firstBuyAtMs: Long?,
    firstSellAtMs: Long?
): ArchiveCellPresentation {
    val buyStrength = kotlin.math.abs(buyScore)
    val sellStrength = kotlin.math.abs(sellScore)
    val total = buyStrength + sellStrength
    val buyWeight = if (total > 0.0 && total.isFinite()) {
        (buyStrength / total * 100.0).let { kotlin.math.round(it).toInt() }.coerceIn(25, 75).toDouble()
    } else {
        50.0
    }
    val sellWeight = 100.0 - buyWeight

    val leftIsBuy = if (firstBuyAtMs != null && firstSellAtMs != null) {
        firstBuyAtMs <= firstSellAtMs
    } else {
        buyStrength >= sellStrength
    }
    val leftWeight = if (leftIsBuy) buyWeight else sellWeight
    val rightWeight = if (leftIsBuy) sellWeight else buyWeight

    return ArchiveCellPresentation(
        hasBuy = buyScore > 0.3,
        hasSell = sellScore > 0.3,
        leftIsBuy = leftIsBuy,
        leftWeight = leftWeight,
        rightWeight = rightWeight
    )
}

/** Exact v2.9 heatmap intensity formula: 60% score strength + 40% signal count. */
internal fun archiveSignalIntensity(score: Double, count: Long): Double {
    if (!score.isFinite()) return 0.0
    val scoreStrength = (kotlin.math.abs(score) / 10.0).coerceIn(0.0, 1.0)
    val effectiveCount = if (count == 0L) 1L else count
    val countStrength = (effectiveCount.toDouble() / 4.0).coerceIn(0.0, 1.0)
    return 0.6 * scoreStrength + 0.4 * countStrength
}
