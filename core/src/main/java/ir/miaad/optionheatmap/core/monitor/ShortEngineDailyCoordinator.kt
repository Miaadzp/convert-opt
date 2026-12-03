package ir.miaad.optionheatmap.core.monitor

import ir.miaad.optionheatmap.core.calendar.JalaliDate
import ir.miaad.optionheatmap.core.calendar.WorkCalendarRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Process-wide reader/writer barrier. Concurrent Flow and Smart Money cycles share read leases;
 * a daily reset closes admission and waits for every Short-to-Mid cycle to finish.
 */
object ShortEngineDailyCoordinator {
    private val stateMutex = Mutex()
    private val resetMutex = Mutex()
    private var activeCycles = 0
    private var resetting = false
    private var drained = CompletableDeferred<Unit>().also { it.complete(Unit) }
    private var gateOpened = CompletableDeferred<Unit>().also { it.complete(Unit) }
    private var activeDate: JalaliDate? = null

    suspend fun <T> withTradingCycle(block: suspend () -> T): T? {
        while (true) {
            val date = WorkCalendarRepository.currentJalaliDate()
            if (!WorkCalendarRepository.isTradingDay(date)) return null
            ensureReset(date)
            val admitted = stateMutex.withLock {
                if (resetting) false else {
                    activeCycles++
                    true
                }
            }
            if (!admitted) {
                val opened = stateMutex.withLock { gateOpened }
                opened.await()
                continue
            }
            try {
                val currentDate = WorkCalendarRepository.currentJalaliDate()
                if (currentDate != date || !WorkCalendarRepository.isTradingDay(currentDate)) return null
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
                if (activeCycles == 0) CompletableDeferred<Unit>().also { it.complete(Unit) }
                else drained
            }
            waitForCycles.await()
            try {
                // All four are the exact process-wide instances exposed by ShortEngineRegistry.
                ShortEngineRegistry.flow.resetDailyState()
                ShortEngineRegistry.smartMoney.resetDailyState()
                ShortEngineRegistry.flowMid.resetDailyState()
                ShortEngineRegistry.smartMoneyMid.resetDailyState()
                stateMutex.withLock {
                    activeDate = date
                    resetting = false
                    drained = CompletableDeferred()
                    gateOpened.complete(Unit)
                }
            } catch (error: Throwable) {
                // Fail closed: no cycle can enter with partially cleared state.
                throw error
            }
        }
    }
}
