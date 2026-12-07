package ir.miaad.optionheatmap.core.monitor

import ir.miaad.optionheatmap.core.calendar.JalaliDate
import ir.miaad.optionheatmap.core.calendar.WorkCalendarRepository
import ir.miaad.optionheatmap.core.diagnostics.DiagnosticLog
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Shared reader barrier for synchronous Short-to-Mid calculations.
 * Network, connection waits and all other suspending work must happen before acquiring a lease.
 */
internal class ShortEngineDailyGate(
    private val currentDate: () -> JalaliDate,
    private val isTradingDay: (JalaliDate) -> Boolean,
    private val resetEngines: () -> Unit
) {
    private val stateMutex = Mutex()
    private val resetMutex = Mutex()
    private var activeCycles = 0
    private var resetting = false
    private var drained = completedSignal()
    private var gateOpened = completedSignal()
    private var activeDate: JalaliDate? = null

    /**
     * Acquires a lease only for the synchronous calculation block. The matching Short and Mid
     * calculations must remain in this one block so a daily reset cannot split the pair.
     * dataDate is captured in Tehran immediately before the API requests are issued.
     */
    suspend fun <T> withTradingCycle(dataDate: JalaliDate, block: () -> T): T? {
        while (true) {
            val date = currentDate()
            if (!isTradingDay(date)) return null
            ensureReset(date)

            val admission = stateMutex.withLock {
                when {
                    resetting -> Admission.WAIT
                    currentDate() != date -> Admission.RETRY
                    dataDate != date -> Admission.REJECT_STALE
                    activeDate != date -> Admission.RETRY
                    else -> {
                        if (activeCycles == 0) drained = CompletableDeferred()
                        activeCycles++
                        Admission.ADMITTED
                    }
                }
            }

            when (admission) {
                Admission.WAIT -> {
                    val opened = stateMutex.withLock { gateOpened }
                    opened.await()
                    continue
                }
                Admission.RETRY -> continue
                Admission.REJECT_STALE -> {
                    DiagnosticLog.w("OH-DailyReset", "ENGINE_CYCLE_REJECTED reason=stale_api_data dataDate=$dataDate currentDate=${currentDate()}")
                    return null
                }
                Admission.ADMITTED -> Unit
            }

            try {
                return block()
            } finally {
                stateMutex.withLock {
                    activeCycles--
                    if (activeCycles == 0) drained.complete(Unit)
                }
            }
        }
    }

    private suspend fun ensureReset(date: JalaliDate) {
        resetMutex.withLock {
            val alreadyReset = stateMutex.withLock { activeDate == date && !resetting }
            if (alreadyReset) return

            val waitForCycles = stateMutex.withLock {
                if (!resetting) {
                    resetting = true
                    gateOpened = CompletableDeferred()
                }
                // 'drained' is replaced on every 0 -> 1 transition and completed only on 1 -> 0.
                drained
            }

            // Once admission is closed, finish the drain/reset/finalization atomically with
            // respect to cancellation. A genuine reset failure intentionally leaves the gate shut.
            withContext(NonCancellable) {
                waitForCycles.await()
                DiagnosticLog.i("OH-DailyReset", "DAILY_ENGINE_RESET_STARTED date=$date")
                try {
                    resetEngines()
                    DiagnosticLog.i("OH-DailyReset", "DAILY_ENGINE_RESET_COMPLETED date=$date")
                } catch (error: Throwable) {
                    DiagnosticLog.e("OH-DailyReset", "DAILY_ENGINE_RESET_FAILED date=$date gateRemainsClosed=true", error)
                    throw error
                }
                stateMutex.withLock {
                    activeDate = date
                    resetting = false
                    gateOpened.complete(Unit)
                }
            }
        }
    }

    private enum class Admission { WAIT, RETRY, REJECT_STALE, ADMITTED }

    private companion object {
        fun completedSignal() = CompletableDeferred<Unit>().also { it.complete(Unit) }
    }
}

/** Process-wide gate protecting the four exact singleton engine instances. */
object ShortEngineDailyCoordinator {
    private val gate = ShortEngineDailyGate(
        currentDate = { WorkCalendarRepository.currentJalaliDate() },
        isTradingDay = { date -> WorkCalendarRepository.isTradingDay(date) },
        resetEngines = {
            ShortEngineRegistry.flow.resetDailyState()
            ShortEngineRegistry.smartMoney.resetDailyState()
            ShortEngineRegistry.flowMid.resetDailyState()
            ShortEngineRegistry.smartMoneyMid.resetDailyState()
        }
    )

    suspend fun <T> withTradingCycle(dataDate: JalaliDate, block: () -> T): T? =
        gate.withTradingCycle(dataDate, block)
}
