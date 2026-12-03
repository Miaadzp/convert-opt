package ir.miaad.optionheatmap.core.monitor

import ir.miaad.optionheatmap.core.calendar.JalaliDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class ShortEngineDailyCoordinatorTest {
    @Test
    fun resetWaitsForActiveShortToMidLeaseAndThenOpensGate() = runBlocking {
        val date = AtomicReference(JalaliDate(1405, 9, 1))
        val resets = AtomicInteger()
        val gate = ShortEngineDailyGate({ date.get() }, { true }) { resets.incrementAndGet() }
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)

        val active = async(Dispatchers.Default) {
            gate.withTradingCycle(date.get()) {
                entered.countDown()
                check(release.await(2, TimeUnit.SECONDS))
                "old-cycle"
            }
        }
        assertTrue(entered.await(2, TimeUnit.SECONDS))

        date.set(JalaliDate(1405, 9, 2))
        val next = async { gate.withTradingCycle(date.get()) { "new-cycle" } }
        kotlinx.coroutines.delay(50)
        assertEquals(1, resets.get())

        release.countDown()
        assertEquals("old-cycle", withTimeout(2_000) { active.await() })
        assertEquals("new-cycle", withTimeout(2_000) { next.await() })
        assertEquals(2, resets.get())
    }

    @Test
    fun drainedSignalIsRecreatedForEachConsecutiveCycleBatch() = runBlocking {
        val date = AtomicReference(JalaliDate(1405, 9, 1))
        val resets = AtomicInteger()
        val gate = ShortEngineDailyGate({ date.get() }, { true }) { resets.incrementAndGet() }

        assertEquals(1, gate.withTradingCycle(date.get()) { 1 })
        assertEquals(1, gate.withTradingCycle(date.get()) { 1 })
        date.set(JalaliDate(1405, 9, 2))
        assertEquals(2, gate.withTradingCycle(date.get()) { 2 })
        date.set(JalaliDate(1405, 9, 3))
        assertEquals(3, gate.withTradingCycle(date.get()) { 3 })
        assertEquals(3, resets.get())
    }

    @Test
    fun flowAndSmartMoneyLeasesCanRunConcurrently() = runBlocking {
        val date = JalaliDate(1405, 9, 1)
        val gate = ShortEngineDailyGate({ date }, { true }) {}
        val entered = CountDownLatch(2)
        val release = CountDownLatch(1)
        val active = AtomicInteger()
        val maximum = AtomicInteger()

        val flow = async(Dispatchers.Default) {
            gate.withTradingCycle(date) {
                maximum.updateAndGet { maxOf(it, active.incrementAndGet()) }
                entered.countDown()
                check(release.await(2, TimeUnit.SECONDS))
                active.decrementAndGet()
                "flow"
            }
        }
        val smart = async(Dispatchers.Default) {
            gate.withTradingCycle(date) {
                maximum.updateAndGet { maxOf(it, active.incrementAndGet()) }
                entered.countDown()
                check(release.await(2, TimeUnit.SECONDS))
                active.decrementAndGet()
                "smart"
            }
        }

        assertTrue(entered.await(2, TimeUnit.SECONDS))
        assertEquals(2, maximum.get())
        release.countDown()
        assertEquals("flow", withTimeout(2_000) { flow.await() })
        assertEquals("smart", withTimeout(2_000) { smart.await() })
    }

    @Test
    fun resetFailureKeepsAdmissionClosed() = runBlocking {
        val date = JalaliDate(1405, 9, 1)
        val gate = ShortEngineDailyGate({ date }, { true }) { error("reset failed") }

        assertTrue(runCatching { gate.withTradingCycle(date) { "must-not-run" } }.isFailure)
        var calculationRan = false
        assertTrue(runCatching {
            withTimeout(100) {
                gate.withTradingCycle(date) { calculationRan = true }
            }
        }.isFailure)
        assertEquals(false, calculationRan)
    }

    @Test
    fun cancellationDuringDrainStillCompletesResetAndReopensGate() = runBlocking {
        val date = AtomicReference(JalaliDate(1405, 9, 1))
        val resets = AtomicInteger()
        val gate = ShortEngineDailyGate({ date.get() }, { true }) { resets.incrementAndGet() }
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)

        val active = async(Dispatchers.Default) {
            gate.withTradingCycle(date.get()) {
                entered.countDown()
                check(release.await(2, TimeUnit.SECONDS))
                "active"
            }
        }
        assertTrue(entered.await(2, TimeUnit.SECONDS))

        date.set(JalaliDate(1405, 9, 2))
        val cancelledWaiter = async { gate.withTradingCycle(date.get()) { "cancelled" } }
        kotlinx.coroutines.delay(50)
        cancelledWaiter.cancel()
        release.countDown()

        assertEquals("active", withTimeout(2_000) { active.await() })
        runCatching { cancelledWaiter.await() }
        assertEquals("after-cancel", withTimeout(2_000) {
            gate.withTradingCycle(date.get()) { "after-cancel" }
        })
        assertEquals(2, resets.get())
    }

    @Test
    fun staleApiDataIsRejectedAfterCurrentDayReset() = runBlocking {
        val currentDate = AtomicReference(JalaliDate(1405, 9, 1))
        val resets = AtomicInteger()
        val gate = ShortEngineDailyGate({ currentDate.get() }, { true }) { resets.incrementAndGet() }
        val apiDataDate = currentDate.get()

        assertEquals("day-one", gate.withTradingCycle(apiDataDate) { "day-one" })
        assertEquals(1, resets.get())

        // API payload was tagged on day one, but calculation attempts to enter on day two.
        currentDate.set(JalaliDate(1405, 9, 2))
        var stalePayloadReachedEngine = false
        assertEquals(null, gate.withTradingCycle(apiDataDate) {
            stalePayloadReachedEngine = true
            "stale"
        })
        assertEquals(false, stalePayloadReachedEngine)
        assertEquals("day-two", gate.withTradingCycle(currentDate.get()) { "day-two" })
        assertEquals(2, resets.get())
    }
}
