package ir.miaad.optionheatmap.core.data

import ir.miaad.optionheatmap.core.diagnostics.DiagnosticLog
import ir.miaad.optionheatmap.core.monitor.ClientTypeInfo
import ir.miaad.optionheatmap.core.monitor.BestLimit1
import ir.miaad.optionheatmap.core.monitor.DayLimits
import ir.miaad.optionheatmap.core.monitor.PriceInfo
import ir.miaad.optionheatmap.core.network.BestLimitsResult
import ir.miaad.optionheatmap.core.network.InstrumentSearchHit
import ir.miaad.optionheatmap.core.network.TsetmcApi
import java.io.IOException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class InstrumentSearchResult(
    val hits: List<InstrumentSearchHit>,
    val warning: String? = null
)

class InstrumentRepository(private val api: TsetmcApi = TsetmcApi()) {
    private val instrumentCodes = ConcurrentHashMap<String, String>()
    private val optionCacheMutex = Mutex()
    @Volatile private var cachedOptionContracts: List<InstrumentSearchHit>? = null
    @Volatile private var optionCacheTimeMs: Long = 0L

    suspend fun searchInstruments(query: String): InstrumentSearchResult {
        val normalizedQuery = normalizeForSearch(query)
        if (normalizedQuery.length < 2) return InstrumentSearchResult(emptyList())

        var generalError: Exception? = null
        var optionError: Exception? = null
        val generalHits = try {
            observeEndpoint("GetInstrumentSearch") {
                api.searchInstruments(query.trim().replace('ي', 'ی').replace('ك', 'ک'))
            }.filterNot(::isOptionContractHit)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            generalError = error
            emptyList()
        }
        val optionHits = try {
            getCachedOptionContracts()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            optionError = error
            emptyList()
        }

        if (generalError != null && optionError != null) {
            throw IOException("جست‌وجوی عمومی و اختیار ناموفق بود: ${generalError.message}; ${optionError.message}")
        }

        val ranked = (generalHits + optionHits)
            .distinctBy { it.insCode }
            .mapNotNull { hit ->
                val rank = relevanceRank(hit, normalizedQuery)
                if (rank == Int.MAX_VALUE) null else rank to hit
            }
            .sortedBy { it.first }
            .map { it.second }

        val warning = when {
            optionError != null -> "دریافت فهرست کامل قراردادهای اختیار ناموفق بود؛ نتایج عمومی نمایش داده شده‌اند. ${optionError.message.orEmpty()}"
            generalError != null -> "جست‌وجوی عمومی TSETMC ناموفق بود؛ فقط نتایج اختیار نمایش داده شده‌اند. ${generalError.message.orEmpty()}"
            else -> null
        }
        return InstrumentSearchResult(ranked, warning)
    }

    private suspend fun getCachedOptionContracts(): List<InstrumentSearchHit> {
        val now = System.currentTimeMillis()
        cachedOptionContracts?.takeIf { now - optionCacheTimeMs < OPTION_CACHE_TTL_MS }?.let { return it }
        return optionCacheMutex.withLock {
            val lockedNow = System.currentTimeMillis()
            cachedOptionContracts?.takeIf { lockedNow - optionCacheTimeMs < OPTION_CACHE_TTL_MS }?.let { return@withLock it }
            observeEndpoint("GetInstrumentOptionMarketWatch") { api.getAllOptionContracts() }.also {
                cachedOptionContracts = it
                optionCacheTimeMs = System.currentTimeMillis()
                DiagnosticLog.i(TAG, "OPTION_SEARCH_CACHE rows=${it.size}")
            }
        }
    }

    private fun isOptionContractHit(hit: InstrumentSearchHit): Boolean =
        normalizeForSearch(hit.fullName).startsWith("اختیار")

    private fun relevanceRank(hit: InstrumentSearchHit, query: String): Int {
        val symbol = normalizeForSearch(hit.symbol)
        val name = normalizeForSearch(hit.fullName + hit.baseSymbol.orEmpty())
        return when {
            symbol == query -> 0
            symbol.startsWith(query) -> 1
            symbol.contains(query) -> 2
            name.startsWith(query) -> 3
            name.contains(query) -> 4
            else -> Int.MAX_VALUE
        }
    }

    private fun normalizeForSearch(value: String): String = value.trim()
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
        .replace(Regex("\\s+"), "")
        .lowercase(Locale.ROOT)

    suspend fun resolveInsCode(symbol: String): String {
        instrumentCodes[symbol]?.let {
            DiagnosticLog.i(TAG, "RESOLVE_CACHE symbol=$symbol insCode=$it")
            return it
        }
        val wanted = normalize(symbol)
        DiagnosticLog.i(TAG, "RESOLVE_START symbol=$symbol normalized=$wanted")
        val hits = observeEndpoint("GetInstrumentSearch") { api.searchInstruments(symbol) }
        val matches = hits.filter { normalize(it.symbol) == wanted }.distinctBy { it.insCode }
        DiagnosticLog.i(TAG, "RESOLVE_RESULT symbol=$symbol totalHits=${hits.size} exactMatches=${matches.size} candidates=${matches.map { "${it.symbol}:${it.insCode}" }}")
        if (matches.isEmpty()) throw IOException("نماد دقیق «$symbol» در TSETMC پیدا نشد")
        if (matches.size > 1) throw IOException("برای «$symbol» چند کد دقیق پیدا شد؛ انتخاب خودکار امن نیست")
        return matches.single().insCode.also {
            instrumentCodes[symbol] = it
            DiagnosticLog.i(TAG, "RESOLVE_SELECTED symbol=$symbol insCode=$it")
        }
    }

    suspend fun fetchDayLimits(insCode: String): DayLimits =
        observeEndpoint("GetInstrumentInfo") { api.getDayLimits(insCode) }

    suspend fun fetchPriceInfo(insCode: String): PriceInfo =
        observeEndpoint("ClosingPriceInfo") { api.getPriceInfo(insCode) }

    suspend fun fetchBestLimit1(insCode: String): BestLimit1 =
        observeEndpoint("BestLimits") { api.getBestLimit1(insCode) }

    suspend fun fetchBestLimits(insCode: String): BestLimitsResult =
        observeEndpoint("BestLimits") { api.getBestLimits(insCode) }

    suspend fun fetchClientType(insCode: String): ClientTypeInfo =
        observeEndpoint("ClientType") { api.getClientType(insCode) }

    private suspend fun <T> observeEndpoint(endpoint: String, request: suspend () -> T): T = try {
        request()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        val trace = generateSequence(error as Throwable?) { it.cause }
            .joinToString(" <- ") { it.javaClass.simpleName }
        DiagnosticLog.w(TAG, "MODEL_RESULT_ERROR endpoint=$endpoint exceptionChain=$trace")
        throw error
    }

    fun requestTrace(path: String) =
        api.requestTrace("https://cdn.tsetmc.com/api/$path")

    private fun normalize(value: String): String = value.trim()
        .replace('ي', 'ی').replace('ك', 'ک').replace("\u200c", "").replace(" ", "")

    private companion object {
        const val TAG = "OH-DIAG-Resolve"
        const val OPTION_CACHE_TTL_MS = 60_000L
    }
}
