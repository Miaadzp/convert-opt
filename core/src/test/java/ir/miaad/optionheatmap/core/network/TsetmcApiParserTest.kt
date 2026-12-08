package ir.miaad.optionheatmap.core.network

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class TsetmcApiParserTest {
    private val api = TsetmcApi()

    @Test
    fun parsesRequiredFieldsFromSanitizedTsetmcShapedFixtures() {
        val limits = api.parseDayLimits(
            JSONObject("""{"instrumentInfo":{"staticThreshold":{"psGelStaMax":1100,"psGelStaMin":900}}}""")
        )
        assertEquals(1100.0, limits.maxPrice, 0.0)
        assertEquals(900.0, limits.minPrice, 0.0)

        val price = api.parsePriceInfo(
            JSONObject("""{"closingPriceInfo":{"pDrCotVal":1050,"pClosing":1040,"priceYesterday":1000,"qTotTran5J":25000,"finalLastDate":20261205,"lastHEven":101530,"instrumentState":{"cEtaval":"A"}}}""")
        )
        assertEquals(1050.0, price.lastTrade, 0.0)
        assertEquals(1000.0, price.yesterday, 0.0)
        assertEquals(25000.0, price.totalVolume, 0.0)
        assertEquals("A", price.cEtaval)
        assertEquals(
            java.time.LocalDate.of(2026, 12, 5).atTime(10, 15, 30)
                .atZone(java.time.ZoneId.of("Asia/Tehran")).toInstant().toEpochMilli(),
            price.lastTradeAtMs
        )

        val best = api.parseBestLimits(
            JSONObject("""{"bestLimits":[{"number":1,"pMeDem":1100,"qTitMeDem":200,"pMeOf":1110,"qTitMeOf":300}]}""")
        )
        assertEquals(1100.0, best.bestLimit1.bidPrice, 0.0)
        assertEquals(200.0, best.bestLimit1.bidQty, 0.0)
        assertEquals(1110.0, best.bestLimit1.askPrice, 0.0)
        assertEquals(300.0, best.bestLimit1.askQty, 0.0)
    }

    @Test
    fun missingOrInvalidLastTradeTimestampRemainsUnavailable() {
        val missing = api.parsePriceInfo(
            JSONObject("""{"closingPriceInfo":{"pDrCotVal":1050,"priceYesterday":1000,"qTotTran5J":25000}}""")
        )
        assertEquals(null, missing.lastTradeAtMs)

        val invalid = api.parsePriceInfo(
            JSONObject("""{"closingPriceInfo":{"pDrCotVal":1050,"priceYesterday":1000,"qTotTran5J":25000,"finalLastDate":20261340,"lastHEven":256199}}""")
        )
        assertEquals(null, invalid.lastTradeAtMs)
    }

    @Test
    fun emptyEndpointObjectsAreRejectedInsteadOfReportedAsParsed() {
        assertThrows(IOException::class.java) { api.parseDayLimits(JSONObject()) }
        assertThrows(IOException::class.java) { api.parsePriceInfo(JSONObject()) }
        assertThrows(IOException::class.java) { api.parseBestLimits(JSONObject()) }
    }

    @Test
    fun sparseExplicitLevelsAreNotReassignedByPositionalFallback() {
        val best = api.parseBestLimits(
            JSONObject("""{"bestLimits":[{"number":1,"pMeDem":1100,"qTitMeDem":200,"pMeOf":1110,"qTitMeOf":300},{"number":5,"pMeDem":1500,"qTitMeDem":50,"pMeOf":1510,"qTitMeOf":60}]}""")
        )

        assertEquals(1100.0, best.bestLimits5?.level(1)?.bidPrice ?: 0.0, 0.0)
        assertEquals(null, best.bestLimits5?.level(2))
        assertEquals(1500.0, best.bestLimits5?.level(5)?.bidPrice ?: 0.0, 0.0)
    }

    @Test
    fun malformedRequiredFieldsFailModelParsing() {
        val missingPrice = JSONObject("""{"closingPriceInfo":{"priceYesterday":1000,"qTotTran5J":200}}""")
        assertThrows(IOException::class.java) { api.parsePriceInfo(missingPrice) }

        val invalidLimits = JSONObject("""{"instrumentInfo":{"staticThreshold":{"psGelStaMax":0,"psGelStaMin":900}}}""")
        assertThrows(IOException::class.java) { api.parseDayLimits(invalidLimits) }

        val emptyBook = JSONObject("""{"bestLimits":[]}""")
        assertThrows(IOException::class.java) { api.parseBestLimits(emptyBook) }
    }
}
