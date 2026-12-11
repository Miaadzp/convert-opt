package ir.miaad.optionheatmap.core.archive

import android.content.Context

data class ArchiveDiagnosticsSnapshot(
    val pendingBytes: Long,
    val pendingCounts: Map<String, Long>
)

/** Exposes archive health data without leaking Room types into the app module. */
object ArchiveDiagnosticsRepository {
    suspend fun read(context: Context): ArchiveDiagnosticsSnapshot {
        val dao = ArchiveDatabase.getInstance(context.applicationContext).archiveDao()
        val bytes = dao.sumPendingOutboxBytes()
        val counts = ArchiveEngineType.values().associate { it.name to dao.countPendingOutbox(it.name) }
        return ArchiveDiagnosticsSnapshot(bytes, counts)
    }
}
