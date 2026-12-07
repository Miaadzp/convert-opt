package ir.miaad.optionheatmap.core.network

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Process-lifetime traffic totals for requests sent through TsetmcApi.
 * Values reset naturally when the Android process is created again.
 */
data class ApiTrafficSnapshot(
    val requestCount: Long = 0L,
    val receivedBodyBytes: Long = 0L
)

object ApiTrafficStats {
    private val mutableStats = MutableStateFlow(ApiTrafficSnapshot())
    val stats: StateFlow<ApiTrafficSnapshot> = mutableStats.asStateFlow()

    fun onRequestStarted() {
        mutableStats.update { current ->
            current.copy(requestCount = current.requestCount + 1L)
        }
    }

    fun onResponseBodyReceived(bytes: Long) {
        if (bytes <= 0L) return
        mutableStats.update { current ->
            current.copy(receivedBodyBytes = current.receivedBodyBytes + bytes)
        }
    }
}
