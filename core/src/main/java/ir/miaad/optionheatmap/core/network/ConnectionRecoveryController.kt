package ir.miaad.optionheatmap.core.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import ir.miaad.optionheatmap.core.diagnostics.DiagnosticLog
import ir.miaad.optionheatmap.core.settings.ConnectionRecoveryPersistence
import ir.miaad.optionheatmap.core.settings.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicLong

enum class ConnectionRecoveryPhase { STOPPED, STARTING, DEVICE_OFFLINE, VERIFYING, RETRYING, CONNECTED, RECOVERED }

data class ConnectionEndpointStatus(
    val success: Boolean,
    val httpCode: Int?,
    val errorMessage: String?
)

data class ConnectionRecoveryStatus(
    val phase: ConnectionRecoveryPhase = ConnectionRecoveryPhase.STOPPED,
    val retryAttempt: Int = 0,
    val nextAttemptAtMs: Long = 0L
)

object ConnectionRetryPolicy {
    private val delaysMs = longArrayOf(5_000L, 10_000L, 20_000L, 30_000L, 60_000L, 120_000L, 300_000L, 600_000L)
    fun delayForAttempt(attempt: Int): Long =
        delaysMs[(attempt.coerceAtLeast(1) - 1).coerceAtMost(delaysMs.lastIndex)]
}

object ConnectionRecoveryController {
    private const val TAG = "OH-ConnectionRecovery"
    private const val RECOVERED_DISPLAY_MS = 3_000L
    private val mutex = Mutex()
    private val connectivityEventVersion = AtomicLong(0L)
    private val mutableStatus = MutableStateFlow(ConnectionRecoveryStatus())
    val status: StateFlow<ConnectionRecoveryStatus> = mutableStatus.asStateFlow()

    @Volatile private var running = false
    @Volatile private var initialized = false
    @Volatile private var internetValidated = false
    @Volatile private var tsetmcUnavailable = false
    @Volatile private var lastTsetmcSuccessAtMs = 0L
    private var scope: CoroutineScope? = null
    private var connectivityManager: ConnectivityManager? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var connectivityFallbackJob: Job? = null
    private var retryJob: Job? = null
    private var probeJob: Job? = null
    private var listener: ((ConnectionRecoveryStatus) -> Unit)? = null
    private var retryAttempt = 0
    private var nextAttemptAtMs = 0L
    private val api by lazy { TsetmcApi() }

    fun start(context: Context, serviceScope: CoroutineScope, onStatusChanged: (ConnectionRecoveryStatus) -> Unit) {
        synchronized(this) {
            listener = onStatusChanged
            if (running) {
                listener?.invoke(mutableStatus.value)
                return
            }
            running = true
            initialized = false
            scope = serviceScope
            connectivityManager = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            publish(ConnectionRecoveryStatus(ConnectionRecoveryPhase.STARTING))
        }
        registerNetworkCallback()
        serviceScope.launch { restoreAndProbe() }
    }

    suspend fun awaitRequestPermission() {
        // Calls made outside an active monitoring service keep the existing direct API behavior.
        if (!running) return
        mutableStatus.first {
            it.phase == ConnectionRecoveryPhase.CONNECTED ||
                it.phase == ConnectionRecoveryPhase.RECOVERED || !running
        }
        // Do not release requests that were waiting behind the gate after the owner stopped monitoring.
        if (!running) throw CancellationException("Connection recovery stopped")
    }

    fun onTsetmcHttpResponse(httpCode: Int) {
        if (httpCode in 200..299) markAvailable() else verifyTsetmcAvailability()
    }

    fun onTsetmcRequestFailure(httpCode: Int? = null) {
        if (httpCode != null && httpCode in 200..299) markAvailable() else verifyTsetmcAvailability()
    }

    fun reportMarketDataAttempt(statuses: List<ConnectionEndpointStatus>) {
        val serverResponded = statuses.any { result ->
            result.success || (result.httpCode != null && result.httpCode in 200..299)
        }
        if (serverResponded) {
            markAvailable()
        } else if (statuses.isNotEmpty() && statuses.all { result ->
                !result.success && (result.httpCode == null || result.httpCode !in 200..299)
            }) {
            DiagnosticLog.w(TAG, "MARKET_DATA_ALL_ENDPOINTS_FAILED details=" +
                statuses.joinToString { "${it.httpCode ?: "NO_HTTP"}:${it.errorMessage ?: "unknown"}" })
            verifyTsetmcAvailability()
        }
    }

    suspend fun stop(clearPersistedState: Boolean) {
        val callback = mutex.withLock {
            running = false
            initialized = false
            retryJob?.cancel()
            retryJob = null
            probeJob?.cancel()
            probeJob = null
            connectivityFallbackJob?.cancel()
            connectivityFallbackJob = null
            internetValidated = false
            publish(ConnectionRecoveryStatus(ConnectionRecoveryPhase.STOPPED))
            networkCallback.also { networkCallback = null }
        }
        unregisterNetworkCallback(callback)
        if (clearPersistedState) {
            runCatching { SettingsRepository.clearConnectionRecoveryPersistence() }
                .onFailure { DiagnosticLog.e(TAG, "Could not clear persisted retry state", it) }
        }
    }

    fun stopImmediately() {
        running = false
        initialized = false
        retryJob?.cancel()
        retryJob = null
        probeJob?.cancel()
        probeJob = null
        connectivityFallbackJob?.cancel()
        connectivityFallbackJob = null
        internetValidated = false
        listener = null
        val callback = networkCallback
        networkCallback = null
        publish(ConnectionRecoveryStatus(ConnectionRecoveryPhase.STOPPED))
        unregisterNetworkCallback(callback)
    }

    private suspend fun restoreAndProbe() {
        val saved = runCatching { SettingsRepository.readConnectionRecoveryPersistence() }
            .getOrElse {
                DiagnosticLog.e(TAG, "Could not restore retry state; starting with defaults", it)
                ConnectionRecoveryPersistence()
            }
        mutex.withLock {
            if (!running) return
            retryAttempt = saved.retryAttempt.coerceAtLeast(0)
            nextAttemptAtMs = saved.nextAttemptAtMs.coerceAtLeast(0L)
            tsetmcUnavailable = saved.tsetmcUnavailable
            internetValidated = hasValidatedInternet()
            initialized = true
            if (!internetValidated) {
                retryJob?.cancel()
                publish(ConnectionRecoveryStatus(ConnectionRecoveryPhase.DEVICE_OFFLINE, retryAttempt, nextAttemptAtMs))
            } else if (tsetmcUnavailable) scheduleSavedRetryLocked()
            else launchProbeLocked()
        }
    }

    private fun registerNetworkCallback() {
        val manager = connectivityManager ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            // Callback payloads can describe a network that is no longer the default.
            // Always re-read the device's current default network instead of trusting the event.
            override fun onAvailable(network: Network) = refreshConnectivity()
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) =
                refreshConnectivity()
            override fun onLost(network: Network) = refreshConnectivity()
        }
        try {
            manager.registerDefaultNetworkCallback(callback)
            networkCallback = callback
        } catch (error: Exception) {
            DiagnosticLog.e(TAG, "Could not register default network callback; using connectivity polling fallback", error)
            connectivityFallbackJob?.cancel()
            connectivityFallbackJob = scope?.launch {
                while (running && networkCallback == null) {
                    refreshConnectivity()
                    delay(10_000L)
                }
            }
        }
    }

    private fun refreshConnectivity() {
        val eventVersion = connectivityEventVersion.incrementAndGet()
        scope?.launch {
            // Read capabilities from activeNetwork, never from a possibly stale callback Network.
            val validated = hasValidatedInternet()
            mutex.withLock {
                if (!running || !initialized || eventVersion != connectivityEventVersion.get()) return@withLock
                val wasValidated = internetValidated
                internetValidated = validated
                if (!validated) {
                    retryJob?.cancel()
                    retryJob = null
                    probeJob?.cancel()
                    probeJob = null
                    publish(ConnectionRecoveryStatus(ConnectionRecoveryPhase.DEVICE_OFFLINE, retryAttempt, nextAttemptAtMs))
                } else if (!wasValidated) {
                    if (tsetmcUnavailable) scheduleSavedRetryLocked() else launchProbeLocked()
                }
            }
        }
    }

    private fun hasValidatedInternet(): Boolean {
        val manager = connectivityManager ?: return false
        return runCatching {
            val network = manager.activeNetwork ?: return false
            val capabilities = manager.getNetworkCapabilities(network) ?: return false
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }.getOrDefault(false)
    }

    /**
     * A failed symbol endpoint is not proof that the whole TSETMC service is down.
     * Confirm global availability with one independent probe before entering retry.
     */
    private fun verifyTsetmcAvailability() {
        val failureObservedAtMs = System.currentTimeMillis()
        scope?.launch {
            mutex.withLock {
                if (!running || !initialized || !internetValidated || tsetmcUnavailable) return@withLock
                if (lastTsetmcSuccessAtMs > failureObservedAtMs) return@withLock
                if (mutableStatus.value.phase == ConnectionRecoveryPhase.VERIFYING) return@withLock
                if (probeJob?.isActive == true) return@withLock
                publish(ConnectionRecoveryStatus(ConnectionRecoveryPhase.VERIFYING, retryAttempt, nextAttemptAtMs))
                probeJob = scope?.launch { runProbe() }
            }
        }
    }

    private fun markAvailable() {
        lastTsetmcSuccessAtMs = System.currentTimeMillis()
        if (!running || !initialized || !internetValidated) return
        if (!tsetmcUnavailable &&
            (mutableStatus.value.phase == ConnectionRecoveryPhase.CONNECTED ||
                mutableStatus.value.phase == ConnectionRecoveryPhase.RECOVERED)
        ) return
        scope?.launch {
            mutex.withLock {
                if (!running || !initialized) return@withLock
                if (!internetValidated) return@withLock
                val wasUnavailable = tsetmcUnavailable || mutableStatus.value.phase == ConnectionRecoveryPhase.RETRYING
                tsetmcUnavailable = false
                retryAttempt = 0
                nextAttemptAtMs = 0L
                probeJob?.cancel()
                probeJob = null
                retryJob?.cancel()
                retryJob = null
                publish(ConnectionRecoveryStatus(if (wasUnavailable) ConnectionRecoveryPhase.RECOVERED else ConnectionRecoveryPhase.CONNECTED))
                if (wasUnavailable) persistState()
                if (wasUnavailable) publishConnectedAfterRecovery()
            }
        }
    }

    private fun launchProbeLocked() {
        if (!running || !internetValidated) return
        retryJob?.cancel()
        retryJob = null
        publish(ConnectionRecoveryStatus(
            if (tsetmcUnavailable) ConnectionRecoveryPhase.RETRYING else ConnectionRecoveryPhase.STARTING,
            retryAttempt, nextAttemptAtMs
        ))
        probeJob?.cancel()
        probeJob = scope?.launch { runProbe() }
    }

    private fun scheduleSavedRetryLocked() {
        if (!running || !internetValidated) return
        val waitMs = (nextAttemptAtMs - System.currentTimeMillis()).coerceAtLeast(0L)
        publish(ConnectionRecoveryStatus(ConnectionRecoveryPhase.RETRYING, retryAttempt, nextAttemptAtMs))
        retryJob?.cancel()
        retryJob = scope?.launch {
            if (waitMs > 0L) delay(waitMs)
            runProbe()
        }
    }

    private suspend fun scheduleNextRetryLocked() {
        if (!running || !internetValidated) {
            publish(ConnectionRecoveryStatus(ConnectionRecoveryPhase.DEVICE_OFFLINE, retryAttempt, nextAttemptAtMs))
            return
        }
        retryAttempt += 1
        val waitMs = ConnectionRetryPolicy.delayForAttempt(retryAttempt)
        nextAttemptAtMs = System.currentTimeMillis() + waitMs
        publish(ConnectionRecoveryStatus(ConnectionRecoveryPhase.RETRYING, retryAttempt, nextAttemptAtMs))
        val currentJob = currentCoroutineContext()[Job]
        if (retryJob !== currentJob) retryJob?.cancel()
        retryJob = scope?.launch {
            persistState()
            delay(waitMs)
            runProbe()
        }
    }

    private suspend fun runProbe() {
        if (!running || !internetValidated) return
        val probeStartedAtMs = System.currentTimeMillis()
        val probeSucceeded = try {
            api.probeAvailability()
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            DiagnosticLog.w(TAG, "TSETMC_PROBE_FAILED attempt=" + retryAttempt + " message=" + (error.message ?: "unknown"))
            false
        }
        // A successful market request may complete while this probe is in flight.
        // Do not let an older failed probe overwrite that newer success.
        val succeeded = probeSucceeded || lastTsetmcSuccessAtMs > probeStartedAtMs
        mutex.withLock {
            if (!running || !internetValidated) return
            if (succeeded) {
                val wasUnavailable = tsetmcUnavailable || mutableStatus.value.phase == ConnectionRecoveryPhase.RETRYING
                tsetmcUnavailable = false
                retryAttempt = 0
                nextAttemptAtMs = 0L
                retryJob = null
                probeJob = null
                publish(ConnectionRecoveryStatus(if (wasUnavailable) ConnectionRecoveryPhase.RECOVERED else ConnectionRecoveryPhase.CONNECTED))
                persistState()
                if (wasUnavailable) publishConnectedAfterRecovery()
            } else if (mutableStatus.value.phase != ConnectionRecoveryPhase.CONNECTED &&
                mutableStatus.value.phase != ConnectionRecoveryPhase.RECOVERED
            ) {
                tsetmcUnavailable = true
                scheduleNextRetryLocked()
            } else {
                probeJob = null
            }
        }
    }

    private fun publishConnectedAfterRecovery() {
        scope?.launch {
            delay(RECOVERED_DISPLAY_MS)
            mutex.withLock {
                if (running && mutableStatus.value.phase == ConnectionRecoveryPhase.RECOVERED) {
                    publish(ConnectionRecoveryStatus(ConnectionRecoveryPhase.CONNECTED))
                }
            }
        }
    }

    private suspend fun persistState() {
        runCatching {
            SettingsRepository.saveConnectionRecoveryPersistence(
                ConnectionRecoveryPersistence(retryAttempt, nextAttemptAtMs, tsetmcUnavailable)
            )
        }.onFailure { DiagnosticLog.e(TAG, "Could not persist retry state", it) }
    }

    private fun publish(value: ConnectionRecoveryStatus) {
        val previous = mutableStatus.value
        if (previous != value) {
            DiagnosticLog.i(TAG, "CONNECTION_STATE_CHANGED from=${previous.phase} to=${value.phase} retryAttempt=${value.retryAttempt} nextAttemptAtMs=${value.nextAttemptAtMs} internetValidated=$internetValidated tsetmcUnavailable=$tsetmcUnavailable")
        }
        mutableStatus.value = value
        listener?.invoke(value)
    }

    private fun unregisterNetworkCallback(callback: ConnectivityManager.NetworkCallback?) {
        if (callback == null) return
        runCatching { connectivityManager?.unregisterNetworkCallback(callback) }
            .onFailure { DiagnosticLog.w(TAG, "Network callback unregister failed: " + (it.message ?: "unknown")) }
    }
}
