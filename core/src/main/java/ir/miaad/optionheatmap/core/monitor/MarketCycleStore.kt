package ir.miaad.optionheatmap.core.monitor

import android.content.Context
import android.content.SharedPreferences
import ir.miaad.optionheatmap.core.data.ApiAttemptStatus
import ir.miaad.optionheatmap.core.data.MarketSnapshotAttempt
import ir.miaad.optionheatmap.core.diagnostics.DiagnosticLog
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Append-only per-symbol cycle journal plus durable unresolved-outage and retry state. */
object MarketCycleStore {
    private const val PREFS = "market_cycle_state"
    private const val OUTAGES_KEY = "unresolved_outages"
    private const val TAG = "OH-CYCLE-STORE"
    private const val FAST_RETRY_WINDOW_MS = 5 * 60_000L
    private const val FAST_RETRY_MS = 10_000L
    private const val SLOW_RETRY_MS = 30_000L
    private val zone = ZoneId.of("Asia/Tehran")
    private val lock = Any()
    private var preferences: SharedPreferences? = null
    private var journal: File? = null
    private val outages = linkedMapOf<String, OutageState>()

    private data class OutageState(
        val startedAtMs: Long,
        val lastAttemptAtMs: Long,
        val retrySessionDate: String,
        val retrySessionStartMs: Long
    )

    fun initialize(context: Context) = synchronized(lock) {
        if (preferences != null) return@synchronized
        preferences = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        journal = File(context.applicationContext.filesDir, "market_cycles.jsonl")
        runCatching {
            val json = JSONObject(preferences!!.getString(OUTAGES_KEY, "{}") ?: "{}")
            json.keys().forEach { code ->
                val row = json.optJSONObject(code) ?: return@forEach
                outages[code] = OutageState(
                    startedAtMs = row.optLong("started_at_ms"),
                    lastAttemptAtMs = row.optLong("last_attempt_at_ms"),
                    retrySessionDate = row.optString("retry_session_date"),
                    retrySessionStartMs = row.optLong("retry_session_start_ms")
                )
            }
        }.onFailure { DiagnosticLog.e(TAG, "Could not restore outage markers", it) }
    }

    /** Healthy symbols are always due. Failed symbols retry every 10s for 5 minutes, then every 30s. */
    fun shouldAttempt(insCode: String, nowMs: Long): Boolean = synchronized(lock) {
        val outage = outages[insCode] ?: return@synchronized true
        val today = localDate(nowMs)
        if (today != outage.retrySessionDate) return@synchronized true
        val interval = if (nowMs - outage.retrySessionStartMs < FAST_RETRY_WINDOW_MS) {
            FAST_RETRY_MS
        } else {
            SLOW_RETRY_MS
        }
        nowMs - outage.lastAttemptAtMs >= interval
    }

    fun record(attempt: MarketSnapshotAttempt, recoveryEligible: Boolean) = synchronized(lock) {
        val previous = outages[attempt.insCode]
        val attemptStartedAt = listOf(attempt.info, attempt.price, attempt.best)
            .minOfOrNull { it.startedAtMs } ?: attempt.cycleStartedAtMs
        val firstFailureAt = listOf(attempt.info, attempt.price, attempt.best)
            .filterNot { it.success }
            .minOfOrNull { it.finishedAtMs } ?: attempt.cycleFinishedAtMs
        val today = localDate(attempt.cycleFinishedAtMs)
        val outageStart = if (!attempt.complete) previous?.startedAtMs ?: firstFailureAt else previous?.startedAtMs
        val outageEnd = if (attempt.complete && recoveryEligible && previous != null) {
            outages.remove(attempt.insCode)
            attempt.cycleFinishedAtMs
        } else null

        if (!attempt.complete) {
            outages[attempt.insCode] = when {
                previous == null -> OutageState(firstFailureAt, attemptStartedAt, today, firstFailureAt)
                previous.retrySessionDate != today -> previous.copy(
                    lastAttemptAtMs = attemptStartedAt,
                    retrySessionDate = today,
                    retrySessionStartMs = attemptStartedAt
                )
                else -> previous.copy(lastAttemptAtMs = attemptStartedAt)
            }
        }

        val row = JSONObject()
            .put("cycle_id", attempt.cycleId)
            .put("symbol", attempt.symbol)
            .put("ins_code", attempt.insCode)
            .put("cycle_started_at_ms", attempt.cycleStartedAtMs)
            .put("cycle_finished_at_ms", attempt.cycleFinishedAtMs)
            .put("snapshot_complete", attempt.complete)
            .put("recovery_eligible", recoveryEligible)
            .put("outage_start_ms", outageStart ?: JSONObject.NULL)
            .put("outage_end_ms", outageEnd ?: JSONObject.NULL)
            .put("last_attempt_at_ms", attemptStartedAt)
            .put("retry_session_date", outages[attempt.insCode]?.retrySessionDate ?: JSONObject.NULL)
            .put("retry_session_start_ms", outages[attempt.insCode]?.retrySessionStartMs ?: JSONObject.NULL)
            .put("apis", JSONObject()
                .put("GetInstrumentInfo", apiJson(attempt.info))
                .put("ClosingPriceInfo", apiJson(attempt.price))
                .put("BestLimits", apiJson(attempt.best)))

        runCatching {
            persistOutages()
            val file = requireNotNull(journal) { "MarketCycleStore is not initialized" }
            FileOutputStream(file, true).use { stream ->
                val writer = OutputStreamWriter(stream, Charsets.UTF_8)
                writer.append(row.toString()).append('\n')
                writer.flush()
                stream.fd.sync()
            }
        }.onFailure { DiagnosticLog.e(TAG, "Could not persist cycle ${attempt.cycleId} ${attempt.insCode}", it) }
    }

    fun unresolvedOutageStart(insCode: String): Long? = synchronized(lock) { outages[insCode]?.startedAtMs }

    private fun localDate(timeMs: Long): String =
        LocalDate.ofInstant(Instant.ofEpochMilli(timeMs), zone).toString()

    private fun apiJson(value: ApiAttemptStatus) = JSONObject()
        .put("success", value.success)
        .put("http_code", value.httpCode ?: JSONObject.NULL)
        .put("url", value.url)
        .put("started_at_ms", value.startedAtMs)
        .put("finished_at_ms", value.finishedAtMs)
        .put("exception_class", value.exceptionClass ?: JSONObject.NULL)
        .put("error_message", value.errorMessage ?: JSONObject.NULL)
        .put("cause_chain", value.causeChain ?: JSONObject.NULL)

    private fun persistOutages() {
        val json = JSONObject()
        outages.forEach { (code, state) ->
            json.put(code, JSONObject()
                .put("started_at_ms", state.startedAtMs)
                .put("last_attempt_at_ms", state.lastAttemptAtMs)
                .put("retry_session_date", state.retrySessionDate)
                .put("retry_session_start_ms", state.retrySessionStartMs))
        }
        check(preferences?.edit()?.putString(OUTAGES_KEY, json.toString())?.commit() == true) {
            "Persisting unresolved outage state failed"
        }
    }
}
