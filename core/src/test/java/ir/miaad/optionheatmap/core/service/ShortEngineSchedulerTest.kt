package ir.miaad.optionheatmap.core.service

import ir.miaad.optionheatmap.core.data.WatchlistItem
import ir.miaad.optionheatmap.core.settings.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

class ShortEngineSchedulerTest {
    private val item = WatchlistItem("123", "نماد", "نماد آزمایشی")

    @Test
    fun refreshIntervalIsMeasuredBetweenCycleStartsForMultiSymbolCycle() = runBlocking {
        val starts = CopyOnWriteArrayList<Long>()
        val processed = AtomicInteger()
        val items = (1..4).map { index ->
            WatchlistItem(index.toString(), "SYM$index", "نماد $index")
        }
        val scheduler = ShortEngineScheduler(
            isTradingDayProvider = { true },
            settingsFlowProvider = { MutableStateFlow(AppSettings(flowRefreshSeconds = 1, smartRefreshSeconds = 120)) },
            watchlistProvider = { items },
            flowCycleOverride = {
                if (processed.getAndIncrement() % items.size == 0) starts += System.nanoTime()
                delay(35)
            },
            smartCycleOverride = { delay(10_000) },
            intervalScale = 0.15,
            workerCount = 2
        )
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        scheduler.start(scope)
        withTimeout(1_500) {
            while (starts.size < 3) delay(5)
        }
        scheduler.stop()
        scope.cancel()

        val intervals = starts.zipWithNext { a, b -> (b - a) / 1_000_000L }
        assertTrue("processing time must not be added to refresh interval: $intervals", intervals.all { it in 120L..190L })
    }

    @Test
    fun nextCycleStartsImmediatelyWhenProcessingExceedsTargetInterval() = runBlocking {
        val starts = CopyOnWriteArrayList<Long>()
        val scheduler = ShortEngineScheduler(
            isTradingDayProvider = { true },
            settingsFlowProvider = { MutableStateFlow(AppSettings(flowRefreshSeconds = 1, smartRefreshSeconds = 120)) },
            watchlistProvider = { listOf(item) },
            flowCycleOverride = {
                starts += System.nanoTime()
                delay(250)
            },
            smartCycleOverride = { delay(10_000) },
            intervalScale = 0.1
        )
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        scheduler.start(scope)
        withTimeout(2_000) {
            while (starts.size < 3) delay(5)
        }
        scheduler.stop()
        scope.cancel()

        val intervals = starts.zipWithNext { a, b -> (b - a) / 1_000_000L }
        assertTrue("long cycles should not receive an additional refresh delay: $intervals", intervals.all { it in 230L..320L })
    }

    @Test
    fun aSingleEngineNeverOverlapsItsOwnCycles() = runBlocking {
        val active = AtomicInteger()
        val maximumActive = AtomicInteger()
        val calls = AtomicInteger()
        val scheduler = ShortEngineScheduler(
            isTradingDayProvider = { true },
            settingsFlowProvider = { MutableStateFlow(AppSettings(flowRefreshSeconds = 1, smartRefreshSeconds = 120)) },
            watchlistProvider = { listOf(item) },
            flowCycleOverride = {
                val now = active.incrementAndGet()
                maximumActive.updateAndGet { maxOf(it, now) }
                calls.incrementAndGet()
                delay(45)
                active.decrementAndGet()
            },
            smartCycleOverride = { delay(10_000) },
            intervalScale = 0.005
        )
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        scheduler.start(scope)
        delay(220)
        scheduler.stop()
        scope.cancel()

        assertTrue(calls.get() >= 3)
        assertEquals(1, maximumActive.get())
    }

    @Test
    fun enginesRemainIndependentAndOneEngineFailureDoesNotStopTheOther() = runBlocking {
        val settings = MutableStateFlow(AppSettings(flowRefreshSeconds = 1, smartRefreshSeconds = 2))
        val flowCalls = AtomicInteger()
        val smartCalls = AtomicInteger()
        val scheduler = ShortEngineScheduler(
            isTradingDayProvider = { true },
            settingsFlowProvider = { settings },
            watchlistProvider = { listOf(item) },
            flowCycleOverride = {
                flowCalls.incrementAndGet()
                throw IllegalStateException("flow failure")
            },
            smartCycleOverride = {
                smartCalls.incrementAndGet()
                delay(5)
            },
            intervalScale = 0.01,
            errorLogger = { _, _ -> }
        )
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        scheduler.start(scope)
        delay(180)
        scheduler.stop()
        scope.cancel()

        assertTrue(flowCalls.get() > smartCalls.get())
        assertTrue(smartCalls.get() > 0)
    }

    @Test
    fun workerPoolProcessesAllSymbolsAndIsolatesFailuresInBothEngines() = runBlocking {
        val items = (1..25).map { index ->
            WatchlistItem(index.toString(), "SYM$index", "نماد $index")
        }
        val flowAttempted = AtomicInteger()
        val flowSuccessful = AtomicInteger()
        val smartAttempted = AtomicInteger()
        val smartSuccessful = AtomicInteger()
        val activeWorkers = AtomicInteger()
        val maximumWorkers = AtomicInteger()
        val scheduler = ShortEngineScheduler(
            isTradingDayProvider = { true },
            settingsFlowProvider = { MutableStateFlow(AppSettings(flowRefreshSeconds = 120, smartRefreshSeconds = 120)) },
            watchlistProvider = { items },
            flowCycleOverride = { symbol ->
                val active = activeWorkers.incrementAndGet()
                maximumWorkers.updateAndGet { maxOf(it, active) }
                flowAttempted.incrementAndGet()
                try {
                    if (symbol.symbol == "SYM1") error("simulated Flow endpoint failure")
                    delay(12)
                    flowSuccessful.incrementAndGet()
                } finally {
                    activeWorkers.decrementAndGet()
                }
            },
            smartCycleOverride = { symbol ->
                smartAttempted.incrementAndGet()
                if (symbol.symbol == "SYM2") error("simulated ClientType failure")
                delay(12)
                smartSuccessful.incrementAndGet()
            },
            intervalScale = 0.01,
            workerCount = 3,
            errorLogger = { _, _ -> }
        )
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        scheduler.start(scope)
        withTimeout(2_000) {
            while (flowSuccessful.get() < 24 || smartSuccessful.get() < 24) delay(5)
        }
        scheduler.stop()
        scope.cancel()

        assertEquals(25, flowAttempted.get())
        assertEquals(24, flowSuccessful.get())
        assertEquals(25, smartAttempted.get())
        assertEquals(24, smartSuccessful.get())
        assertTrue("worker pool should process symbols concurrently", maximumWorkers.get() in 2..3)
    }

    @Test
    fun monitoringOffStopsBothLoopsAndTurningItOnRestartsThem() = runBlocking {
        val settings = MutableStateFlow(AppSettings(monitoringEnabled = true))
        val flowCalls = AtomicInteger()
        val smartCalls = AtomicInteger()
        val scheduler = ShortEngineScheduler(
            isTradingDayProvider = { true },
            settingsFlowProvider = { settings },
            watchlistProvider = { listOf(item) },
            flowCycleOverride = { flowCalls.incrementAndGet() },
            smartCycleOverride = { smartCalls.incrementAndGet() },
            intervalScale = 0.001
        )
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        scheduler.start(scope)
        delay(50)
        assertTrue(flowCalls.get() > 0)
        assertTrue(smartCalls.get() > 0)

        settings.value = settings.value.copy(monitoringRequested = false)
        delay(30)
        val stoppedFlow = flowCalls.get()
        val stoppedSmart = smartCalls.get()
        delay(50)
        assertEquals(stoppedFlow, flowCalls.get())
        assertEquals(stoppedSmart, smartCalls.get())

        settings.value = settings.value.copy(monitoringRequested = true)
        delay(50)
        assertTrue(flowCalls.get() > stoppedFlow)
        assertTrue(smartCalls.get() > stoppedSmart)
        scheduler.stop()
        scope.cancel()
    }
    @Test
    fun changingMidRefreshDoesNotRestartTheShortRefreshLoop() = runBlocking {
        val settings = MutableStateFlow(AppSettings(flowRefreshSeconds = 120, smartRefreshSeconds = 120, monitoringEnabled = true))
        val flowCalls = AtomicInteger()
        val scheduler = ShortEngineScheduler(
            isTradingDayProvider = { true },
            settingsFlowProvider = { settings },
            watchlistProvider = { listOf(item) },
            flowCycleOverride = { flowCalls.incrementAndGet() },
            smartCycleOverride = { delay(10_000) },
            intervalScale = 0.01
        )
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        scheduler.start(scope)
        withTimeout(500) { while (flowCalls.get() == 0) delay(5) }
        settings.value = settings.value.copy(flowMidRefreshSeconds = 90)
        delay(100)
        assertEquals("mid refresh edits must not restart short polling", 1, flowCalls.get())
        scheduler.stop()
        scope.cancel()
    }

    @Test
    fun calendarRefreshDelaySubtractsTheTimeSpentChecking() {
        assertEquals(
            CALENDAR_REFRESH_INTERVAL_MS - 5_000L,
            calendarRefreshDelayMs(5_000L)
        )
    }

    @Test
    fun calendarRefreshStartsImmediatelyWhenCheckTakesAtLeastTwentyFourHours() {
        assertEquals(0L, calendarRefreshDelayMs(CALENDAR_REFRESH_INTERVAL_MS))
        assertEquals(0L, calendarRefreshDelayMs(CALENDAR_REFRESH_INTERVAL_MS + 1L))
    }

    @Test
    fun calendarRefreshWaitsAFullDayWhenCheckFinishesImmediately() {
        assertEquals(CALENDAR_REFRESH_INTERVAL_MS, calendarRefreshDelayMs(0L))
    }
}
