package ir.miaad.optionheatmap.core.network

import ir.miaad.optionheatmap.core.diagnostics.DiagnosticLog
import ir.miaad.optionheatmap.core.BuildConfig
import ir.miaad.optionheatmap.core.monitor.ClientTypeInfo
import ir.miaad.optionheatmap.core.monitor.BestLimit1
import ir.miaad.optionheatmap.core.monitor.BestLimits5
import ir.miaad.optionheatmap.core.monitor.OrderBookLevel
import ir.miaad.optionheatmap.core.monitor.DayLimits
import ir.miaad.optionheatmap.core.data.MarketDataRequestCoordinator
import ir.miaad.optionheatmap.core.monitor.PriceInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.net.URL
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

data class InstrumentSearchHit(
    val insCode: String,
    val symbol: String,
    val fullName: String,
    val baseSymbol: String? = null,
    val expiry: String? = null
)

data class BestLimitsResult(
    val bestLimit1: BestLimit1,
    val bestLimits5: BestLimits5?
)

data class TsetmcRequestTrace(
    val url: String,
    val httpCode: Int?,
    val startedAtMs: Long,
    val finishedAtMs: Long,
    val exceptionClass: String? = null,
    val errorMessage: String? = null,
    val causeChain: String? = null
)

class TsetmcApi {
    private val requestTraces = ConcurrentHashMap<String, TsetmcRequestTrace>()

    fun requestTrace(url: String): TsetmcRequestTrace? = requestTraces[url]

    companion object {
        private const val BASE_URL = "https://cdn.tsetmc.com/api/"
        private const val TIMEOUT_MS = 6_000
        private const val TAG = "OH-DIAG-HTTP"
        private val DEBUG_TRUST_ALL_HOSTS = setOf("cdn.tsetmc.com")
        private val OPTION_NAME_REGEX = Regex("اختیار\\s*([خف])\\s*(.+?)\\s*[-–]\\s*([\\d,]+)\\s*[-–]\\s*(\\d[\\d/.-]*)")
    }

    suspend fun searchInstruments(symbol: String): List<InstrumentSearchHit> {
        val encoded = URLEncoder.encode(symbol, "UTF-8").replace("+", "%20")
        val root = getJson("Instrument/GetInstrumentSearch/$encoded")
        val rows = root.optJSONArray("instrumentSearch") ?: root.keys().asSequence()
            .mapNotNull { root.optJSONArray(it) }.firstOrNull()
            ?: throw IOException("پاسخ جست‌وجو فاقد فهرست ابزارهاست")
        val hits = buildList {
            for (i in 0 until rows.length()) {
                val row = rows.optJSONObject(i) ?: continue
                val code = firstNonBlank(row, "insCode", "inscode", "InsCode")
                val ticker = firstNonBlank(row, "lVal18AFC", "lva", "symbol")
                val fullName = firstNonBlank(row, "lVal30", "lvc", "name")
                if (code.isNotEmpty() && ticker.isNotEmpty()) add(InstrumentSearchHit(code, ticker, fullName))
            }
        }
        DiagnosticLog.i(TAG, "MODEL_PARSE_OK endpoint=GetInstrumentSearch rootRows=${rows.length()} extractedHits=${hits.size} requiredFields=insCode,symbol")
        return hits
    }


    /** Reads every call and put contract from the complete TSETMC option-market watch. */
    suspend fun getAllOptionContracts(): List<InstrumentSearchHit> {
        val root = getJson("Instrument/GetInstrumentOptionMarketWatch/0")
        val rows = root.optJSONArray("instrumentOptMarketWatch")
            ?: throw IOException("پاسخ دیده‌بان اختیار فاقد instrumentOptMarketWatch است")

        val contracts = buildList {
            for (i in 0 until rows.length()) {
                val row = rows.optJSONObject(i) ?: continue
                for (side in listOf("C", "P")) {
                    val code = firstNonBlank(row, "insCode_$side")
                    val ticker = firstNonBlank(row, "lVal18AFC_$side")
                    val fullName = firstNonBlank(row, "lVal30_$side")
                    if (code.isEmpty() || ticker.isEmpty() || fullName.isEmpty()) continue
                    val normalizedName = normalizeOptionText(fullName)
                    val match = OPTION_NAME_REGEX.find(normalizedName)
                    if (!normalizedName.startsWith("اختیار") && match == null) continue
                    val baseSymbol = match?.groupValues?.get(2)?.trim()?.let {
                        if (it == "جوانه.ک") "جوانه کوچک" else it
                    }
                    val expiry = match?.groupValues?.get(4)?.let(::parseJalaliExpiry)
                    add(InstrumentSearchHit(code, ticker, fullName, baseSymbol, expiry))
                }
            }
        }
        DiagnosticLog.i(TAG, "MODEL_PARSE_OK endpoint=GetInstrumentOptionMarketWatch rootRows=${rows.length()} extractedContracts=${contracts.size} requiredFields=insCode,symbol,fullName")
        return contracts
    }

    private fun normalizeOptionText(value: String): String = value
        .replace('ي', 'ی')
        .replace('ك', 'ک')
        .map { char ->
            when (char) {
                in '۰'..'۹' -> '0' + (char - '۰')
                in '٠'..'٩' -> '0' + (char - '٠')
                else -> char
            }
        }
        .joinToString("")
        .replace('\u200c', ' ')
        .replace(Regex("\\s+"), " ")
        .trim()

    /** Mirrors the reference HTML date parser: 1405/09/25, 14050925, or 05/09/25. */
    private fun parseJalaliExpiry(token: String): String? {
        val value = normalizeOptionText(token)
        val slashFourDigit = Regex("^(\\d{4})[/.-](\\d{1,2})[/.-](\\d{1,2})$").matchEntire(value)
        val compactFourDigit = Regex("^(\\d{4})(\\d{2})(\\d{2})$").matchEntire(value)
        val slashTwoDigit = Regex("^(\\d{2})[/.-](\\d{1,2})[/.-](\\d{1,2})$").matchEntire(value)
        val parts = when {
            slashFourDigit != null -> slashFourDigit.groupValues.drop(1).map { it.toInt() }
            compactFourDigit != null -> compactFourDigit.groupValues.drop(1).map { it.toInt() }
            slashTwoDigit != null -> slashTwoDigit.groupValues.drop(1).map { it.toInt() }.let { listOf(1400 + it[0], it[1], it[2]) }
            else -> return null
        }
        val year = parts[0]
        val month = parts[1]
        val day = parts[2]
        if (year < 1300 || month !in 1..12 || day !in 1..31) return null
        return "%04d/%02d/%02d".format(year, month, day)
    }

    suspend fun getDayLimits(insCode: String): DayLimits =
        parseDayLimits(getJson("Instrument/GetInstrumentInfo/$insCode"))

    internal fun parseDayLimits(root: JSONObject): DayLimits {
        val info = root.optJSONObject("instrumentInfo")
            ?: throw IOException("پاسخ فاقد instrumentInfo است")
        val threshold = info.optJSONObject("staticThreshold")
            ?: throw IOException("حدود مجاز قیمت در پاسخ موجود نیست")
        val max = requiredDouble(threshold, "psGelStaMax")
        val min = requiredDouble(threshold, "psGelStaMin")
        if (max <= 0.0 || min <= 0.0) throw IOException("حدود مجاز قیمت نامعتبر است")
        DiagnosticLog.i(TAG, "MODEL_PARSE_OK endpoint=GetInstrumentInfo requiredFields=psGelStaMax,psGelStaMin extracted=2/2")
        return DayLimits(max, min)
    }

    suspend fun getPriceInfo(insCode: String): PriceInfo =
        parsePriceInfo(getJson("ClosingPrice/GetClosingPriceInfo/$insCode"))

    internal fun parsePriceInfo(root: JSONObject): PriceInfo {
        val info = root.optJSONObject("closingPriceInfo")
            ?: throw IOException("پاسخ فاقد closingPriceInfo است")
        val state = info.optJSONObject("instrumentState")
        val lastTrade = positiveDoubleOrNull(info, "pDrCotVal")
            ?: positiveDoubleOrNull(info, "pClosing")
            ?: throw IOException("فیلدهای pDrCotVal و pClosing قیمت معتبر ندارند")
        val price = PriceInfo(
            lastTrade = lastTrade,
            yesterday = requiredDouble(info, "priceYesterday"),
            totalVolume = requiredDouble(info, "qTotTran5J"),
            cEtaval = state?.optString("cEtaval", null),
            lastTradeAtMs = parseLastTradeTimestamp(info)
        )
        DiagnosticLog.i(TAG, "MODEL_PARSE_OK endpoint=ClosingPriceInfo requiredFields=lastTrade,priceYesterday,qTotTran5J extracted=3/3 cEtavalPresent=${!price.cEtaval.isNullOrBlank()}")
        return price
    }

    /**
     * TSETMC closingPriceInfo reports the last trade's date/time as
     * finalLastDate (yyyyMMdd) and lastHEven (HHmmss).
     * Return null when the provider omits or corrupts either field.
     */
    private fun parseLastTradeTimestamp(info: JSONObject): Long? {
        val dateValue = info.optInt("finalLastDate", 0)
        val timeValue = info.optInt("lastHEven", -1)
        if (dateValue <= 0 || timeValue < 0) return null

        val year = dateValue / 10_000
        val month = (dateValue / 100) % 100
        val day = dateValue % 100
        val hour = timeValue / 10_000
        val minute = (timeValue / 100) % 100
        val second = timeValue % 100
        return runCatching {
            LocalDate.of(year, month, day)
                .atTime(LocalTime.of(hour, minute, second))
                .atZone(ZoneId.of("Asia/Tehran"))
                .toInstant()
                .toEpochMilli()
        }.getOrNull()
    }

    suspend fun getClientType(insCode: String): ClientTypeInfo =
        parseClientType(getJson("ClientType/GetClientType/$insCode/1/0"))

    internal fun parseClientType(root: JSONObject): ClientTypeInfo {
        val info = root.optJSONObject("clientType") ?: root
        fun value(vararg keys: String): Double {
            for (key in keys) {
                if (!info.has(key) || info.isNull(key)) continue
                val parsed = info.optDouble(key, Double.NaN)
                if (parsed.isFinite()) return parsed
            }
            return 0.0
        }
        val recognized = listOf("buy_I_Volume", "Buy_I_Volume", "sell_I_Volume", "Sell_I_Volume", "buy_N_Volume", "Buy_N_Volume", "sell_N_Volume", "Sell_N_Volume", "buy_CountI", "Buy_CountI", "sell_CountI", "Sell_CountI").count { info.has(it) && !info.isNull(it) }
        val result = ClientTypeInfo(
            buyI = value("buy_I_Volume", "Buy_I_Volume"),
            sellI = value("sell_I_Volume", "Sell_I_Volume"),
            buyN = value("buy_N_Volume", "Buy_N_Volume"),
            sellN = value("sell_N_Volume", "Sell_N_Volume"),
            buyICount = value("buy_CountI", "Buy_CountI"),
            sellICount = value("sell_CountI", "Sell_CountI")
        )
        DiagnosticLog.i(TAG, "MODEL_PARSE_OK endpoint=ClientType recognizedKeys=$recognized/12")
        return result
    }

    suspend fun getBestLimits(insCode: String): BestLimitsResult =
        parseBestLimits(getJson("BestLimits/$insCode"))

    internal fun parseBestLimits(root: JSONObject): BestLimitsResult {
        val rows = root.optJSONArray("bestLimits")
            ?: throw IOException("پاسخ فاقد bestLimits است")
        val best1 = parseBestLimit1(rows)
        val best5 = parseBestLimits5(rows)
        DiagnosticLog.i(TAG, "MODEL_PARSE_OK endpoint=BestLimits rows=${rows.length()} level1Fields=4/4 levels5Present=${best5 != null}")
        return BestLimitsResult(bestLimit1 = best1, bestLimits5 = best5)
    }

    suspend fun getBestLimit1(insCode: String): BestLimit1 =
        parseBestLimit1(getBestLimitsRows(insCode))

    private suspend fun getBestLimitsRows(insCode: String): JSONArray {
        val root = getJson("BestLimits/$insCode")
        return root.optJSONArray("bestLimits")
            ?: throw IOException("پاسخ فاقد bestLimits است")
    }

    private fun parseBestLimit1(rows: JSONArray): BestLimit1 {
        var first: JSONObject? = null
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            if (row.optInt("number", -1) == 1) {
                first = row
                break
            }
        }
        val row = first ?: throw IOException("سطر شماره 1 سفارش‌ها پیدا نشد")
        return BestLimit1(
            bidPrice = requiredDouble(row, "pMeDem"),
            bidQty = requiredDouble(row, "qTitMeDem"),
            askPrice = requiredDouble(row, "pMeOf"),
            askQty = requiredDouble(row, "qTitMeOf")
        )
    }

    /**
     * Uses explicit level numbers when supplied. Positional fallback is allowed
     * only for rows without a usable level number, so a sparse numbered response
     * cannot accidentally assign (for example) level 5 to level 2.
     * Missing levels remain null and are merged with the previous snapshot by the store.
     */
    private fun parseBestLimits5(rows: JSONArray): BestLimits5? {
        if (rows.length() == 0) return null
        val levels = (1..5).map { number ->
            var numberedRow: JSONObject? = null
            for (i in 0 until rows.length()) {
                val candidate = rows.optJSONObject(i) ?: continue
                if (candidate.optInt("number", -1) == number) {
                    numberedRow = candidate
                    break
                }
            }
            val positionalRow = rows.optJSONObject(number - 1)
            val row = numberedRow ?: positionalRow?.takeIf {
                !it.has("number") || it.isNull("number") || it.optInt("number", -1) == number
            }
            row?.let {
                OrderBookLevel(
                    number = number,
                    bidPrice = optionalDouble(it, "pMeDem"),
                    bidQty = optionalDouble(it, "qTitMeDem"),
                    bidOrderCount = optionalDouble(it, "zOrdMeDem"),
                    askPrice = optionalDouble(it, "pMeOf"),
                    askQty = optionalDouble(it, "qTitMeOf"),
                    askOrderCount = optionalDouble(it, "zOrdMeOf")
                )
            }
        }
        return BestLimits5(levels)
    }

    suspend fun probeAvailability() {
        // A lightweight, real TSETMC endpoint request. The JSON response is enough to
        // establish API reachability; no instrument-specific payload is consumed.
        val response = getJson(
            "Instrument/GetInstrumentSearch/%D9%81%D9%88%D9%84%D8%A7%D8%AF",
            bypassRecoveryGate = true,
            reportConnection = false
        )
        val rows = response.optJSONArray("instrumentSearch") ?: response.keys().asSequence()
            .mapNotNull { response.optJSONArray(it) }.firstOrNull()
            ?: throw IOException("پاسخ Probe فاقد فهرست instrumentSearch است")
        if (rows.length() == 0) throw IOException("پاسخ Probe از TSETMC خالی است")
    }

    private suspend fun getJson(
        path: String,
        bypassRecoveryGate: Boolean = false,
        reportConnection: Boolean = true
    ): JSONObject {
        if (!bypassRecoveryGate) ConnectionRecoveryController.awaitRequestPermission()
        val url = BASE_URL + path

        // Every TSETMC request, including the recovery Probe, shares the same four permits.
        // The Probe bypasses only the recovery gate, never this global network coordinator.
        return MarketDataRequestCoordinator.execute(url) {
            withContext(Dispatchers.IO) {
                suspendCancellableCoroutine { continuation ->
                    val startedAt = System.currentTimeMillis()
                    requestTraces.remove(url)
                    var statusCode: Int? = null
                    var contentType: String? = null
                    var bodyBytes = -1
                    val connection = (URL(url).openConnection() as HttpsURLConnection).apply {
                        // Debug-only certificate-chain bypass, restricted to the exact TSETMC API host.
                        // Hostname verification is deliberately left at the platform default.
                        if (BuildConfig.TSETMC_TRUST_ALL && urlHostIsAllowedForDebug(url)) {
                            sslSocketFactory = debugTrustAllSocketFactory
                        }
                        requestMethod = "GET"
                        connectTimeout = TIMEOUT_MS
                        readTimeout = TIMEOUT_MS
                        setRequestProperty("Accept", "application/json")
                        setRequestProperty("User-Agent", "Mozilla/5.0 OptionHeatmap Android")
                    }
                    continuation.invokeOnCancellation {
                        // This connection belongs only to this request; never disconnect shared requests.
                        runCatching { connection.disconnect() }
                        DiagnosticLog.i(TAG, "HTTP_CANCEL url=$url")
                    }

                    try {
                        if (!continuation.isActive) throw CancellationException("HTTP request cancelled")
                        DiagnosticLog.i(TAG, "HTTP_START time=$startedAt url=$url")
                        ApiTrafficStats.onRequestStarted()
                        statusCode = connection.responseCode
                        if (reportConnection) ConnectionRecoveryController.onTsetmcHttpResponse(statusCode!!)
                        contentType = connection.contentType
                        val stream = if (statusCode in 200..299) connection.inputStream else connection.errorStream
                        // Count exact response-body bytes before UTF-8 decoding.
                        val responseBodyBytes = stream?.use { it.readBytes() } ?: byteArrayOf()
                        bodyBytes = responseBodyBytes.size
                        ApiTrafficStats.onResponseBodyReceived(bodyBytes.toLong())
                        val body = String(responseBodyBytes, Charsets.UTF_8)
                        val duration = System.currentTimeMillis() - startedAt
                        DiagnosticLog.i(TAG, "HTTP_RESPONSE url=$url status=$statusCode contentType=$contentType bodyBytes=$bodyBytes durationMs=$duration")

                        if (statusCode !in 200..299) {
                            throw IOException("TSETMC HTTP $statusCode: ${body.take(160)}")
                        }
                        if (body.isBlank()) throw IOException("پاسخ خالی از TSETMC")

                        val json = try {
                            JSONObject(body)
                        } catch (parseError: Exception) {
                            DiagnosticLog.e(TAG, "JSON_PARSE_ERROR url=$url bodyBytes=$bodyBytes", parseError)
                            throw parseError
                        }
                        DiagnosticLog.i(TAG, "JSON_PARSE_OK url=$url rootKeys=${json.keys().asSequence().toList()}")
                        requestTraces[url] = TsetmcRequestTrace(
                            url = url,
                            httpCode = statusCode,
                            startedAtMs = startedAt,
                            finishedAtMs = System.currentTimeMillis()
                        )
                        continuation.resume(json)
                    } catch (cancelled: CancellationException) {
                        continuation.cancel(cancelled)
                    } catch (error: Exception) {
                        if (!continuation.isActive) {
                            val cancelled = CancellationException("HTTP request cancelled").apply { initCause(error) }
                            continuation.cancel(cancelled)
                        } else {
                            if (reportConnection) ConnectionRecoveryController.onTsetmcRequestFailure(statusCode)
                            val duration = System.currentTimeMillis() - startedAt
                            val causes = generateSequence(error as Throwable?) { it.cause }
                                .map { "${it.javaClass.name}: ${it.message}" }
                                .joinToString(" <- ")
                            requestTraces[url] = TsetmcRequestTrace(
                                url = url,
                                httpCode = statusCode,
                                startedAtMs = startedAt,
                                finishedAtMs = System.currentTimeMillis(),
                                exceptionClass = error.javaClass.name,
                                errorMessage = error.message,
                                causeChain = causes
                            )
                            DiagnosticLog.e(
                                TAG,
                                "HTTP_FAILURE url=$url status=${statusCode ?: "UNAVAILABLE"} contentType=$contentType bodyBytes=$bodyBytes durationMs=$duration exception=${error.javaClass.name} message=${error.message} causes=$causes\\n${DiagnosticLog.stackTrace(error)}"
                            )
                            continuation.resumeWithException(error)
                        }
                    } finally {
                        connection.disconnect()
                    }
                }
            }
        }
    }

    private fun urlHostIsAllowedForDebug(url: String): Boolean {
        val host = URL(url).host.lowercase()
        return host in DEBUG_TRUST_ALL_HOSTS
    }

    private val debugTrustAllSocketFactory by lazy {
        val trustManager = object : X509TrustManager {
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = Unit
            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) = Unit
        }
        SSLContext.getInstance("TLS").apply {
            init(null, arrayOf<TrustManager>(trustManager), SecureRandom())
        }.socketFactory
    }
    private fun firstNonBlank(json: JSONObject, vararg keys: String): String =
        keys.firstNotNullOfOrNull { key -> json.optString(key).takeIf { it.isNotBlank() && it != "null" } } ?: ""

    private fun positiveDoubleOrNull(json: JSONObject, key: String): Double? {
        if (!json.has(key) || json.isNull(key)) return null
        val value = json.optDouble(key, Double.NaN)
        return value.takeIf { it.isFinite() && it > 0.0 }
    }

    private fun optionalDouble(json: JSONObject, key: String): Double {
        if (!json.has(key) || json.isNull(key)) return 0.0
        val value = json.optDouble(key, Double.NaN)
        return value.takeIf { it.isFinite() } ?: 0.0
    }

    private fun requiredDouble(json: JSONObject, key: String): Double {
        if (!json.has(key) || json.isNull(key)) throw IOException("فیلد $key در پاسخ موجود نیست")
        val value = json.optDouble(key, Double.NaN)
        if (!value.isFinite()) throw IOException("فیلد $key مقدار عددی معتبر ندارد")
        return value
    }
}
