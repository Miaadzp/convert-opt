package ir.miaad.optionheatmap.core.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * Shares only requests that are in flight at the same time.
 * Completed values are removed immediately; a later cycle always performs a fresh request.
 *
 * A single global permit pool coordinates short engines and the queue-monitor receiver,
 * preventing their combined endpoint fan-out from creating excessive parallel traffic.
 */
object MarketDataRequestCoordinator {
    const val MAX_CONCURRENT_REQUESTS: Int = 10

    private val mutex = Mutex()
    private val requestPermits = Semaphore(MAX_CONCURRENT_REQUESTS)
    private val inFlight = mutableMapOf<String, CompletableDeferred<Any>>()

    @Suppress("UNCHECKED_CAST")
    suspend fun <T : Any> execute(key: String, request: suspend () -> T): T {
        val (deferred, owner) = mutex.withLock {
            val current = inFlight[key]
            if (current != null) {
                current to false
            } else {
                CompletableDeferred<Any>().also { inFlight[key] = it } to true
            }
        }

        if (!owner) return deferred.await() as T

        try {
            val value = requestPermits.withPermit { request() }
            withContext(NonCancellable) {
                mutex.withLock {
                    // Remove and complete atomically: callers arriving after this
                    // cycle must create a new Deferred and fetch fresh data.
                    if (inFlight[key] === deferred) inFlight.remove(key)
                    deferred.complete(value)
                }
            }
            return value
        } catch (error: Throwable) {
            withContext(NonCancellable) {
                mutex.withLock {
                    if (inFlight[key] === deferred) inFlight.remove(key)
                    deferred.completeExceptionally(error)
                }
            }
            throw error
        }
    }
}
