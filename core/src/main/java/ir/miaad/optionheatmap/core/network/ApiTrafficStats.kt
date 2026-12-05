package ir.miaad.optionheatmap.core.network

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicLong

/**
 * Process-lifetime traffic totals for requests sent through TsetmcApi.
 * Values reset naturally when the Android process is created again.
 */
data class ApiTrafficSnapshot(
    val requestCount: Long = 0L,
    val receivedBodyBytes: Long = 0L
)

object ApiTrafficStats {
    private val requestCount = AtomicLong(0L)
    private val receivedBodyBytes = AtomicLong(0L)
    private val mutableStats = MutableStateFlow(ApiTrafficSnapshot())
    val stats: StateFlow<ApiTrafficSnapshot> = mutableStats.asStateFlow()

    fun onRequestStarted() {
        mutableStats.update { current ->
            current.copy(requestCount = requestCount.incrementAndGet())
        }
    }

    fun onResponseBodyReceived(bytes: Long) {
        if (bytes <= 0L) return
        mutableStats.update { current ->
            current.copy(receivedBodyBytes = receivedBodyBytes.addAndGet(bytes))
        }
    }
}
