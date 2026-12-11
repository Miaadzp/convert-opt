package ir.miaad.optionheatmap.core.archive

import android.content.Context
import android.os.SystemClock
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class ArchiveDataIntegritySnapshot(
    val sqliteIntegrity: String,
    val foreignKeyViolations: Long,
    val invalidDayRows: Long,
    val invalidMinuteRows: Long,
    val inconsistentMinuteAggregates: Long,
    val orphanReceipts: Long
) {
    val isHealthy: Boolean
        get() = sqliteIntegrity == "ok" &&
            foreignKeyViolations == 0L &&
            invalidDayRows == 0L &&
            invalidMinuteRows == 0L &&
            inconsistentMinuteAggregates == 0L &&
            orphanReceipts == 0L
}

enum class ArchiveOutboxDrainHealth {
    IDLE,
    WAITING_FOR_WORKER,
    ACTIVE,
    STOPPED_WITH_PENDING,
    STALLED
}

data class ArchiveDiagnosticsSnapshot(
    val pendingBytes: Long,
    val pendingCounts: Map<String, Long>,
    val oldestPendingQueuedAtMs: Long?,
    val archiveDayCount: Long,
    val archiveMinuteCount: Long,
    val latestArchivedDayKey: String?,
    val dataIntegrity: ArchiveDataIntegritySnapshot,
    val drainRuntime: ArchiveOutboxDrainRuntimeSnapshot
) {
    val pendingCount: Long
        get() = pendingCounts.values.sum()
}

/** Exposes database, archive-content, and Outbox-drain health without leaking Room types into the app module. */
object ArchiveDiagnosticsRepository {
    private const val INTEGRITY_CACHE_MS = 60_000L
    private val integrityMutex = Mutex()

    @Volatile
    private var cachedIntegrity: ArchiveDataIntegritySnapshot? = null

    @Volatile
    private var integrityCheckedAtElapsedMs: Long = 0L

    suspend fun read(context: Context): ArchiveDiagnosticsSnapshot {
        val database = ArchiveDatabase.getInstance(context.applicationContext)
        // Close any prior OPEN day before reporting the latest completed archive date.
        ArchiveStorage(database).reconcileDay()
        val dao = database.archiveDao()
        val bytes = dao.sumPendingOutboxBytes()
        val counts = ArchiveEngineType.values().associate { it.name to dao.countPendingOutbox(it.name) }
        val integrity = readDataIntegrity(database, dao)

        return ArchiveDiagnosticsSnapshot(
            pendingBytes = bytes,
            pendingCounts = counts,
            oldestPendingQueuedAtMs = dao.oldestPendingQueuedAtMs(),
            archiveDayCount = dao.countArchivedDaysWithData(),
            archiveMinuteCount = dao.countArchiveMinutes(),
            latestArchivedDayKey = dao.getLatestArchivedDayWithData()?.dayKey,
            dataIntegrity = integrity,
            drainRuntime = ArchiveOutboxDrainMonitor.snapshot()
        )
    }

    private suspend fun readDataIntegrity(
        database: ArchiveDatabase,
        dao: ArchiveDao
    ): ArchiveDataIntegritySnapshot = integrityMutex.withLock {
        val now = SystemClock.elapsedRealtime()
        val cached = cachedIntegrity
        if (cached != null && now - integrityCheckedAtElapsedMs < INTEGRITY_CACHE_MS) {
            return@withLock cached
        }

        val sqliteIntegrity = database.openHelper.readableDatabase.readIntegrityCheck()
        val foreignKeyViolations = database.openHelper.readableDatabase.countRows("PRAGMA foreign_key_check")
        val result = ArchiveDataIntegritySnapshot(
            sqliteIntegrity = sqliteIntegrity,
            foreignKeyViolations = foreignKeyViolations,
            invalidDayRows = dao.countInvalidArchiveDays(),
            invalidMinuteRows = dao.countInvalidArchiveMinutes(),
            inconsistentMinuteAggregates = dao.countInconsistentArchiveMinuteAggregates(),
            orphanReceipts = dao.countOrphanArchiveReceipts()
        )
        cachedIntegrity = result
        integrityCheckedAtElapsedMs = now
        result
    }

    private fun SupportSQLiteDatabase.readIntegrityCheck(): String =
        query("PRAGMA integrity_check").use { cursor ->
            val messages = mutableListOf<String>()
            while (cursor.moveToNext() && messages.size < 10) {
                messages += cursor.getString(0)
            }
            messages.joinToString("; ").ifBlank { "no_result" }
        }

    private fun SupportSQLiteDatabase.countRows(sql: String): Long =
        query(sql).use { cursor ->
            var count = 0L
            while (cursor.moveToNext()) count++
            count
        }

    fun outboxDrainHealth(
        pendingCount: Long,
        runtime: ArchiveOutboxDrainRuntimeSnapshot,
        nowMs: Long
    ): ArchiveOutboxDrainHealth {
        if (pendingCount <= 0L) return ArchiveOutboxDrainHealth.IDLE
        if (!runtime.hasStarted) return ArchiveOutboxDrainHealth.WAITING_FOR_WORKER
        if (!runtime.workerActive) return ArchiveOutboxDrainHealth.STOPPED_WITH_PENDING

        val cycleStartedAt = runtime.cycleStartedAtMs
        if (cycleStartedAt != null) {
            val lastProgress = runtime.lastProgressAtMs ?: cycleStartedAt
            val noProgressFor = (nowMs - lastProgress).coerceAtLeast(0L)
            if (noProgressFor > runtime.intervalMs * 2L) {
                return ArchiveOutboxDrainHealth.STALLED
            }
        }
        return ArchiveOutboxDrainHealth.ACTIVE
    }
}
