package ir.miaad.optionheatmap.core.data

import ir.miaad.optionheatmap.core.monitor.BestLimit1
import ir.miaad.optionheatmap.core.monitor.DayLimits
import ir.miaad.optionheatmap.core.monitor.PriceInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MarketSnapshotPartialDataTest {
    private fun status(success: Boolean, message: String? = null) = ApiAttemptStatus(
        success = success,
        httpCode = if (success) 200 else 200,
        url = "https://cdn.tsetmc.com/api/test",
        startedAtMs = 1L,
        finishedAtMs = 2L,
        exceptionClass = if (success) null else "ParseException",
        errorMessage = message
    )

    private fun attempt(
        info: ApiAttemptStatus = status(true),
        price: ApiAttemptStatus = status(true),
        best: ApiAttemptStatus = status(true),
        limits: DayLimits? = DayLimits(110.0, 90.0),
        priceData: PriceInfo? = PriceInfo(105.0, 100.0, 500.0, "A"),
        bestData: BestLimit1? = BestLimit1(110.0, 20.0, 111.0, 30.0)
    ) = MarketSnapshotAttempt(
        cycleId = "cycle",
        symbol = "وبملت",
        insCode = "123",
        cycleStartedAtMs = 1L,
        cycleFinishedAtMs = 2L,
        info = info,
        price = price,
        best = best,
        limitsData = limits,
        priceData = priceData,
        bestData = bestData
    )

    @Test
    fun successfulPriceAndBestAreRetainedWhenInstrumentInfoFailsToParse() {
        val result = attempt(info = status(false, "missing instrumentInfo")).successfulData()

        assertNull(result.limits)
        assertEquals(105.0, result.price?.lastTrade ?: 0.0, 0.0)
        assertEquals(110.0, result.best?.bidPrice ?: 0.0, 0.0)
    }

    @Test
    fun successfulBestIsRetainedWhenClosingPriceResponseIsEmpty() {
        val result = attempt(
            price = status(false, "empty response"),
            priceData = null
        ).successfulData()

        assertNull(result.price)
        assertEquals(110.0, result.best?.bidPrice ?: 0.0, 0.0)
        assertEquals(110.0, result.limits?.maxPrice ?: 0.0, 0.0)
    }

    @Test
    fun successfulPriceIsRetainedWhenBestLimitsParseFails() {
        val result = attempt(
            best = status(false, "level 1 missing"),
            bestData = null
        ).successfulData()

        assertEquals(105.0, result.price?.lastTrade ?: 0.0, 0.0)
        assertNull(result.best)
    }

    @Test
    fun failedOrEmptyEndpointsDoNotProduceData() {
        val result = attempt(
            info = status(false, "empty"),
            price = status(false, "parse error"),
            best = status(false, "empty"),
            limits = null,
            priceData = null,
            bestData = null
        ).successfulData()

        assertNull(result.limits)
        assertNull(result.price)
        assertNull(result.best)
    }
}
