package ir.miaad.optionheatmap.core.diagnostics

import android.content.Context
import ir.miaad.optionheatmap.core.calendar.CalendarUiState
import ir.miaad.optionheatmap.core.calendar.WorkCalendarRepository
import ir.miaad.optionheatmap.core.data.WatchlistItem
import ir.miaad.optionheatmap.core.data.WatchlistRepository
import ir.miaad.optionheatmap.core.monitor.ApiHealth
import ir.miaad.optionheatmap.core.monitor.FlowEngineResult
import ir.miaad.optionheatmap.core.monitor.FlowMidResult
import ir.miaad.optionheatmap.core.monitor.MonitorDataStore
import ir.miaad.optionheatmap.core.monitor.MonitorSymbolSnapshot
import ir.miaad.optionheatmap.core.monitor.ShortEngineRegistry
import ir.miaad.optionheatmap.core.monitor.SmartMoneyEngineResult
import ir.miaad.optionheatmap.core.monitor.SmartMoneyMidResult
import ir.miaad.optionheatmap.core.monitor.hasRecentError
import ir.miaad.optionheatmap.core.network.ConnectionRecoveryPhase
import ir.miaad.optionheatmap.core.network.ConnectionRecoveryStatus
import ir.miaad.optionheatmap.core.network.ConnectionRecoveryController
import ir.miaad.optionheatmap.core.service.DataSyncService
import ir.miaad.optionheatmap.core.settings.AppSettings
import ir.miaad.optionheatmap.core.settings.SettingsRepository
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class DiagnosticHealthLevel { GOOD, DELAYED, BROKEN, STOPPED }

data class DiagnosticStatus(
    val level: DiagnosticHealthLevel = DiagnosticHealthLevel.DELAYED,
    val issues: List<DiagnosticIssue> = emptyList(),
    val primaryIssue: DiagnosticIssue? = null,
    val changedAtMs: Long = 0L,
    val initialized: Boolean = false
)

private data class BaseInputs(
    val settings: AppSettings,
    val watchlist: List<WatchlistItem>,
    val snapshots: List<MonitorSymbolSnapshot>
)

private data class EngineInputs(
    val flowShort: Map<String, FlowEngineResult>,
    val smartShort: Map<String, SmartMoneyEngineResult>,
    val flowMid: Map<String, FlowMidResult>,
    val smartMid: Map<String, SmartMoneyMidResult>
)

private data class RuntimeInputs(
    val connection: ConnectionRecoveryStatus,
    val calendar: CalendarUiState,
    val serviceActive: Boolean,
    val nowMs: Long
)

internal data class DiagnosticEvaluationInput(
    val settings: AppSettings,
    val watchlist: List<WatchlistItem>,
    val snapshots: List<MonitorSymbolSnapshot>,
    val connection: ConnectionRecoveryStatus,
    val calendar: CalendarUiState,
    val serviceActive: Boolean,
    val flowShort: Map<String, FlowEngineResult>,
    val smartShort: Map<String, SmartMoneyEngineResult>,
    val flowMid: Map<String, FlowMidResult>,
    val smartMid: Map<String, SmartMoneyMidResult>,
    val nowMs: Long
)

/**
 * Single source of truth for the status dot and Doctor screen. It evaluates
 * runtime state outside Compose and is the only writer of user-facing history.
 */
object DiagnosticStatusCenter {
    private const val ENDPOINT_REFRESH_INTERVAL_MS = 10_000L
    private const val HEALTH_GRACE_MULTIPLIER = 2L
    private const val CALENDAR_REFRESH_INTERVAL_MS = 24L * 60L * 60L * 1_000L
    private const val STATUS_TICK_MS = 5_000L
    private const val HISTORY_PRUNE_INTERVAL_MS = 60_000L
    private val TRACKED_OUTBOX_ISSUE_IDS = setOf(
        "archive.outbox.FLOW_SHORT",
        "archive.outbox.FLOW_MID",
        "archive.outbox.SMART_MONEY_SHORT",
        "archive.outbox.SMART_MONEY_MID"
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mutableStatus = MutableStateFlow(DiagnosticStatus())
    val status: StateFlow<DiagnosticStatus> = mutableStatus.asStateFlow()
    private val mutableHistory = MutableStateFlow<List<DiagnosticEvent>>(emptyList())
    val history: StateFlow<List<DiagnosticEvent>> = mutableHistory.asStateFlow()
    private val externalIssues = MutableStateFlow<Map<String, DiagnosticIssue>>(emptyMap())
    @Volatile private var initialized = false

    fun initialize(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            initialized = true
            val appContext = context.applicationContext
            scope.launch {
                val restored = withContext(Dispatchers.IO) {
                    DiagnosticEventStore.initialize(appContext)
                    DiagnosticEventStore.snapshot()
                }
                mutableHistory.value = restored
                externalIssues.value = restorableExternalIssues(restored)
                observeRuntime()
            }
            scope.launch {
                while (currentCoroutineContext().isActive) {
                    delay(HISTORY_PRUNE_INTERVAL_MS)
                    mutableHistory.value = withContext(Dispatchers.IO) {
                        DiagnosticEventStore.snapshot()
                    }
                }
            }
        }
    }

    /**
     * Only active lane problems that still have a live owner are restored.
     * Legacy archive events without a current producer are resolved by the
     * first reconciliation instead of remaining active forever after upgrade.
     */
    internal fun restorableExternalIssues(
        restored: List<DiagnosticEvent>
    ): Map<String, DiagnosticIssue> = restored.asSequence()
        .filter { it.resolvedAtMs == null && it.issueId in TRACKED_OUTBOX_ISSUE_IDS }
        .associate { event ->
            event.issueId to DiagnosticIssue(
                event.issueId,
                event.component,
                event.severity,
                event.title,
                event.detail
            )
        }

    internal fun mergeExternalIssues(
        evaluated: List<DiagnosticIssue>,
        external: Collection<DiagnosticIssue>,
        monitoringRequested: Boolean
    ): List<DiagnosticIssue> =
        if (monitoringRequested) evaluated + external else evaluated

    fun reportExternalIssue(issue: DiagnosticIssue) {
        externalIssues.update { current ->
            val existing = current[issue.id]
            // Preserve the first useful detail while the same problem remains active.
            if (existing != null &&
                existing.component == issue.component &&
                existing.severity == issue.severity &&
                existing.title == issue.title
            ) {
                current
            } else {
                current + (issue.id to issue)
            }
        }
    }

    fun resolveExternalIssue(id: String) {
        externalIssues.update { current ->
            if (id in current) current - id else current
        }
    }

    private suspend fun observeRuntime() {
        val base = combine(
            SettingsRepository.settings,
            WatchlistRepository.items,
            MonitorDataStore.snapshots
        ) { settings, watchlist, snapshots ->
            BaseInputs(settings, watchlist, snapshots)
        }
        val engines = combine(
            ShortEngineRegistry.flow.results,
            ShortEngineRegistry.smartMoney.results,
            ShortEngineRegistry.flowMid.results,
            ShortEngineRegistry.smartMoneyMid.results
        ) { flowShort, smartShort, flowMid, smartMid ->
            EngineInputs(flowShort, smartShort, flowMid, smartMid)
        }
        val runtime = combine(
            ConnectionRecoveryController.status,
            WorkCalendarRepository.state,
            DataSyncService.serviceActive,
            clockFlow()
        ) { connection, calendar, serviceActive, nowMs ->
            RuntimeInputs(connection, calendar, serviceActive, nowMs)
        }

        combine(base, engines, runtime, externalIssues) { baseValue, engineValue, runtimeValue, external ->
            val evaluated = evaluate(
                DiagnosticEvaluationInput(
                    settings = baseValue.settings,
                    watchlist = baseValue.watchlist,
                    snapshots = baseValue.snapshots,
                    connection = runtimeValue.connection,
                    calendar = runtimeValue.calendar,
                    serviceActive = runtimeValue.serviceActive,
                    flowShort = engineValue.flowShort,
                    smartShort = engineValue.smartShort,
                    flowMid = engineValue.flowMid,
                    smartMid = engineValue.smartMid,
                    nowMs = runtimeValue.nowMs
                )
            )
            mergeExternalIssues(
                evaluated,
                external.values,
                baseValue.settings.monitoringRequested
            )
        }.collect(::publish)
    }

    private suspend fun publish(rawIssues: List<DiagnosticIssue>) {
        val issues = rawIssues.distinctBy { it.id }.sortedWith(issueComparator)
        val level = when {
            issues.any { it.id == "monitoring.off" } -> DiagnosticHealthLevel.STOPPED
            issues.any { it.severity == DiagnosticSeverity.ERROR } -> DiagnosticHealthLevel.BROKEN
            issues.any { it.severity == DiagnosticSeverity.WARNING } -> DiagnosticHealthLevel.DELAYED
            else -> DiagnosticHealthLevel.GOOD
        }
        val current = mutableStatus.value
        if (current.initialized && current.level == level && current.issues == issues) return

        val now = System.currentTimeMillis()
        mutableStatus.value = DiagnosticStatus(
            level = level,
            issues = issues,
            primaryIssue = issues.firstOrNull(),
            changedAtMs = now,
            initialized = true
        )
        mutableHistory.value = withContext(Dispatchers.IO) {
            DiagnosticEventStore.replaceActiveIssues(issues, now)
        }
    }

    private fun clockFlow(): Flow<Long> = flow {
        while (currentCoroutineContext().isActive) {
            emit(System.currentTimeMillis())
            delay(STATUS_TICK_MS)
        }
    }

    private val issueComparator = compareBy<DiagnosticIssue>(
        { issue ->
            when {
                issue.id == "monitoring.off" -> -1
                issue.severity == DiagnosticSeverity.ERROR -> 0
                issue.severity == DiagnosticSeverity.WARNING -> 1
                else -> 2
            }
        },
        { issuePriority(it.id) },
        { it.id }
    )

    private fun issuePriority(id: String): Int = when {
        id == "service.inactive" -> 0
        id.startsWith("connection.") -> 10
        id.startsWith("data.") || id.startsWith("symbol.") -> 20
        id.startsWith("engine.") -> 30
        id.startsWith("archive.") -> 40
        id.startsWith("calendar.") -> 50
        else -> 100
    }

    internal fun evaluate(input: DiagnosticEvaluationInput): List<DiagnosticIssue> = buildList {
        if (!input.settings.monitoringRequested) {
            add(
                DiagnosticIssue(
                    "monitoring.off",
                    "رصد",
                    DiagnosticSeverity.INFO,
                    "رصد خاموش است",
                    "درخواست رصد غیرفعال شده است."
                )
            )
            return@buildList
        }

        if (!input.serviceActive) {
            add(
                DiagnosticIssue(
                    "service.inactive",
                    "سرویس دریافت",
                    DiagnosticSeverity.ERROR,
                    "سرویس دریافت داده فعال نیست",
                    "رصد درخواست شده، اما سرویس دریافت داده در حال اجرا نیست."
                )
            )
            return@buildList
        }

        when (input.connection.phase) {
            ConnectionRecoveryPhase.DEVICE_OFFLINE -> {
                add(
                    DiagnosticIssue(
                        "connection.offline",
                        "اتصال",
                        DiagnosticSeverity.ERROR,
                        "اینترنت دستگاه قطع است",
                        "اتصال شبکه معتبر در دستگاه شناسایی نشده است."
                    )
                )
                return@buildList
            }
            ConnectionRecoveryPhase.RETRYING -> {
                add(
                    DiagnosticIssue(
                        "connection.retrying",
                        "اتصال به TSETMC",
                        DiagnosticSeverity.ERROR,
                        "ارتباط با TSETMC برقرار نیست",
                        "سامانه در حال تلاش مجدد برای اتصال است."
                    )
                )
                return@buildList
            }
            ConnectionRecoveryPhase.STARTING -> {
                add(
                    DiagnosticIssue(
                        "connection.starting",
                        "اتصال به TSETMC",
                        DiagnosticSeverity.WARNING,
                        "اتصال در حال راه‌اندازی است",
                        "کنترل‌کننده اتصال هنوز بررسی اولیه را کامل نکرده است."
                    )
                )
                return@buildList
            }
            ConnectionRecoveryPhase.VERIFYING -> {
                add(
                    DiagnosticIssue(
                        "connection.verifying",
                        "اتصال به TSETMC",
                        DiagnosticSeverity.WARNING,
                        "دسترسی به TSETMC در حال تأیید است",
                        "پاسخ سرور هنوز برای تأیید دسترسی کافی نیست."
                    )
                )
                return@buildList
            }
            ConnectionRecoveryPhase.STOPPED -> {
                add(
                    DiagnosticIssue(
                        "connection.controller_stopped",
                        "کنترل‌کننده اتصال",
                        DiagnosticSeverity.ERROR,
                        "کنترل‌کننده اتصال متوقف است",
                        "سرویس رصد فعال است، اما کنترل‌کننده اتصال متوقف شده است."
                    )
                )
                return@buildList
            }
            ConnectionRecoveryPhase.CONNECTED,
            ConnectionRecoveryPhase.RECOVERED -> Unit
        }

        val tehranNow = Instant.ofEpochMilli(input.nowMs).atZone(ZoneId.of("Asia/Tehran"))
        val marketOpen = marketWindowOpen(input, tehranNow)
        val enabledItems = input.watchlist.filter { it.enabled }
        val snapshotsByCode = input.snapshots.mapNotNull { snapshot ->
            snapshot.insCode?.let { it to snapshot }
        }.toMap()

        if (marketOpen) {
            var snapshotMissing = false
            val aggregatedEndpointIssues = LinkedHashMap<String, DiagnosticIssue>()
            enabledItems.forEach { item ->
                val snapshot = snapshotsByCode[item.insCode]
                if (snapshot == null) {
                    snapshotMissing = true
                } else {
                    endpointIssues(snapshot, input.nowMs).forEach { issue ->
                        aggregatedEndpointIssues[issue.id] = issue
                    }
                }
            }
            if (snapshotMissing) {
                add(
                    DiagnosticIssue(
                        "symbol.snapshot.missing",
                        "دریافت نماد",
                        DiagnosticSeverity.WARNING,
                        "دادهٔ برخی نمادها دریافت نشده است",
                        "برای یک یا چند نماد فعال هنوز تصویر داده‌ای ثبت نشده است."
                    )
                )
            }
            addAll(aggregatedEndpointIssues.values)
            addEngineIssues(input, enabledItems)
        }

        if (input.calendar.lastUpdatedMs <= 0L ||
            input.nowMs - input.calendar.lastUpdatedMs > CALENDAR_REFRESH_INTERVAL_MS
        ) {
            add(
                DiagnosticIssue(
                    "calendar.stale",
                    "تقویم معاملاتی",
                    DiagnosticSeverity.WARNING,
                    "تقویم معاملاتی به‌روز نیست",
                    "آخرین بررسی موفق تقویم بیش از ۲۴ ساعت قبل بوده است."
                )
            )
        }
    }

    private fun endpointIssues(
        snapshot: MonitorSymbolSnapshot,
        nowMs: Long
    ): List<DiagnosticIssue> = buildList {
        listOf(
            Triple("info", "اطلاعات نماد", snapshot.infoHealth),
            Triple("price", "قیمت", snapshot.priceHealth),
            Triple("best", "دفتر سفارش", snapshot.bestHealth)
        ).forEach { (code, label, health) ->
            val issueId = "data.$code"
            if (health.hasRecentError(
                    nowMs,
                    ENDPOINT_REFRESH_INTERVAL_MS * HEALTH_GRACE_MULTIPLIER
                )
            ) {
                add(
                    DiagnosticIssue(
                        issueId,
                        "دریافت داده",
                        DiagnosticSeverity.ERROR,
                        "دریافت $label ناموفق است",
                        "منبع داده برای یک یا چند نماد فعال پاسخ معتبر نداده است."
                    )
                )
            } else if (isDelayed(health, nowMs)) {
                add(
                    DiagnosticIssue(
                        issueId,
                        "دریافت داده",
                        DiagnosticSeverity.WARNING,
                        "دریافت $label عقب افتاده است",
                        "دادهٔ یک یا چند نماد فعال در بازه مورد انتظار به‌روز نشده است."
                    )
                )
            }
        }
    }

    private fun isDelayed(health: ApiHealth, nowMs: Long): Boolean =
        health.lastSuccessMs?.let {
            nowMs - it > ENDPOINT_REFRESH_INTERVAL_MS * HEALTH_GRACE_MULTIPLIER
        } ?: true

    private fun marketWindowOpen(
        input: DiagnosticEvaluationInput,
        now: java.time.ZonedDateTime
    ): Boolean {
        val seconds = now.hour * 3_600 + now.minute * 60 + now.second
        if (seconds < 8 * 3_600 + 44 * 60 || seconds >= 13 * 3_600) return false
        val date = WorkCalendarRepository.jalaliDateAt(input.nowMs)
        if (WorkCalendarRepository.isWeekend(date)) return false
        val hasValidYear = input.calendar.officialHolidays.any {
            it.startsWith("${date.year}/")
        }
        if (!hasValidYear) return false
        val holiday = input.calendar.manualOverrides[date.key()]
            ?: input.calendar.officialHolidays.contains(date.key())
        return !holiday
    }

    private fun MutableList<DiagnosticIssue>.addEngineIssues(
        input: DiagnosticEvaluationInput,
        enabledItems: List<WatchlistItem>
    ) {
        fun addIfAnyLate(
            id: String,
            title: String,
            timestamps: Map<String, Long>,
            intervalSeconds: Int
        ) {
            val late = enabledItems.any { item ->
                val timestamp = timestamps[item.insCode]
                timestamp == null ||
                    input.nowMs - timestamp > intervalSeconds * 1_000L * HEALTH_GRACE_MULTIPLIER
            }
            if (late) {
                add(
                    DiagnosticIssue(
                        id,
                        "موتورهای تحلیل",
                        DiagnosticSeverity.WARNING,
                        "$title خروجی به‌روز ندارد",
                        "خروجی تحلیل یک یا چند نماد در بازه تنظیم‌شده به‌روز نشده است."
                    )
                )
            }
        }
        addIfAnyLate(
            "engine.flow.short",
            "موتور جریان سفارش کوتاه",
            input.flowShort.mapValues { it.value.timestampMs },
            input.settings.flowRefreshSeconds
        )
        addIfAnyLate(
            "engine.smart.short",
            "موتور پول هوشمند کوتاه",
            input.smartShort.mapValues { it.value.timestampMs },
            input.settings.smartRefreshSeconds
        )
        addIfAnyLate(
            "engine.flow.mid",
            "موتور جریان سفارش میانی",
            input.flowMid.mapValues { it.value.timestampMs },
            input.settings.flowMidRefreshSeconds
        )
        addIfAnyLate(
            "engine.smart.mid",
            "موتور پول هوشمند میانی",
            input.smartMid.mapValues { it.value.timestampMs },
            input.settings.smartMidRefreshSeconds
        )
    }
}
