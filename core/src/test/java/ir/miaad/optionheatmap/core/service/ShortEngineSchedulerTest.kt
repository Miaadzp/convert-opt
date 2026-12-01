package ir.miaad.optionheatmap.core.service

import ir.miaad.optionheatmap.core.data.WatchlistItem
import ir.miaad.optionheatmap.core.settings.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class ShortEngineSchedulerTest {
    private val item = WatchlistItem("123", "نماد", "نماد آزمایشی")

    @Test
    fun enginesRunOnIndependentIntervalsWithoutOverlappingTheirOwnCycles() = runBlocking {
        val settings = MutableStateFlow(AppSettings(flowRefreshSeconds = 1, smartRefreshSeconds = 2))
        val flowCalls = AtomicInteger()
        val smartCalls = AtomicInteger()
        val flowActive = AtomicInteger()
        val smartActive = AtomicInteger()
        val maxFlowActive = AtomicInteger()
        val maxSmartActive = AtomicInteger()
        val scheduler = ShortEngineScheduler(
            settingsFlowProvider = { settings },
            watchlistProvider = { listOf(item) },
            flowCycleOverride = {
                val active = flowActive.incrementAndGet()
                maxFlowActive.updateAndGet { maxOf(it, active) }
                flowCalls.incrementAndGet()
                delay(30)
                flowActive.decrementAndGet()
            },
            smartCycleOverride = {
                val active = smartActive.incrementAndGet()
                maxSmartActive.updateAndGet { maxOf(it, active) }
                smartCalls.incrementAndGet()
                delay(30)
                smartActive.decrementAndGet()
            },
            intervalScale = 0.01
        )
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        scheduler.start(scope)
        delay(520)
        scheduler.stop()
        scope.cancel()

        assertTrue(flowCalls.get() > smartCalls.get())
        assertEquals(1, maxFlowActive.get())
        assertEquals(1, maxSmartActive.get())
    }

    @Test
    fun monitoringOffStopsBothLoopsAndTurningItOnRestartsThem() = runBlocking {
        val settings = MutableStateFlow(AppSettings())
        val flowCalls = AtomicInteger()
        val smartCalls = AtomicInteger()
        val scheduler = ShortEngineScheduler(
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

        settings.value = settings.value.copy(monitoringEnabled = false)
        delay(30)
        val stoppedFlow = flowCalls.get()
        val stoppedSmart = smartCalls.get()
        delay(50)
        assertEquals(stoppedFlow, flowCalls.get())
        assertEquals(stoppedSmart, smartCalls.get())

        settings.value = settings.value.copy(monitoringEnabled = true)
        delay(50)
        assertTrue(flowCalls.get() > stoppedFlow)
        assertTrue(smartCalls.get() > stoppedSmart)
        scheduler.stop()
        scope.cancel()
    }

    @Test
    fun oneEngineFailureDoesNotStopTheOther() = runBlocking {
        val settings = MutableStateFlow(AppSettings())
        val smartCalls = AtomicInteger()
        val scheduler = ShortEngineScheduler(
            settingsFlowProvider = { settings },
            watchlistProvider = { listOf(item) },
            flowCycleOverride = { throw IllegalStateException("flow failure") },
            smartCycleOverride = { smartCalls.incrementAndGet() },
            intervalScale = 0.001,
            errorLogger = { _, _ -> }
        )
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        scheduler.start(scope)
        delay(60)
        scheduler.stop()
        scope.cancel()
        assertTrue(smartCalls.get() > 0)
    }
}
