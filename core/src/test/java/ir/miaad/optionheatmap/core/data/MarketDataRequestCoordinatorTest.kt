package ir.miaad.optionheatmap.core.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.withLock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class MarketDataRequestCoordinatorTest {
    @Test
    fun concurrentIdenticalRequestsShareOneCallButLaterCycleIsFresh() = runBlocking {
        val calls = AtomicInteger()
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()

        val first = async {
            MarketDataRequestCoordinator.execute("BestLimits/123") {
                calls.incrementAndGet()
                started.complete(Unit)
                release.await()
                "snapshot-1"
            }
        }
        started.await()
        val second = async {
            MarketDataRequestCoordinator.execute("BestLimits/123") {
                calls.incrementAndGet()
                "unexpected"
            }
        }
        delay(30)
        release.complete(Unit)

        assertEquals("snapshot-1", first.await())
        assertEquals("snapshot-1", second.await())
        assertEquals(1, calls.get())

        val nextCycle = MarketDataRequestCoordinator.execute("BestLimits/123") {
            calls.incrementAndGet()
            "snapshot-2"
        }
        assertEquals("snapshot-2", nextCycle)
        assertEquals(2, calls.get())
    }

    @Test
    fun distinctEndpointsRunInParallelButGlobalConcurrencyIsBounded() = runBlocking {
        val active = AtomicInteger()
        val maximumActive = AtomicInteger()
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val requests = (1..12).map { index ->
            async {
                MarketDataRequestCoordinator.execute("endpoint-$index/symbol-$index") {
                    val now = active.incrementAndGet()
                    maximumActive.updateAndGet { maxOf(it, now) }
                    if (now == MarketDataRequestCoordinator.MAX_CONCURRENT_REQUESTS) started.complete(Unit)
                    try {
                        release.await()
                        index
                    } finally {
                        active.decrementAndGet()
                    }
                }
            }
        }

        started.await()
        assertEquals(MarketDataRequestCoordinator.MAX_CONCURRENT_REQUESTS, active.get())
        release.complete(Unit)
        requests.forEach { it.await() }

        assertEquals(MarketDataRequestCoordinator.MAX_CONCURRENT_REQUESTS, maximumActive.get())
    }
}
