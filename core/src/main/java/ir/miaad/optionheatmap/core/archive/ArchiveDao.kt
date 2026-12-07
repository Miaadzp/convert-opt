package ir.miaad.optionheatmap.core.archive

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert

@Dao
interface ArchiveDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertDay(entity: ArchiveDayEntity): Long

    @Query("SELECT * FROM archive_days WHERE day_key = :dayKey LIMIT 1")
    suspend fun getDay(dayKey: String): ArchiveDayEntity?

    @Query(
        """
        UPDATE archive_days
        SET first_data_at_ms = MIN(first_data_at_ms, :timestampMs),
            last_data_at_ms = MAX(last_data_at_ms, :timestampMs)
        WHERE day_key = :dayKey
        """
    )
    suspend fun updateDayDataRange(dayKey: String, timestampMs: Long)

    @Query(
        """
        UPDATE archive_days
        SET day_state = 'ARCHIVED'
        WHERE day_state = 'OPEN' AND day_key < :currentDayKey
        """
    )
    suspend fun archiveOlderOpenDays(currentDayKey: String): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSymbol(entity: ArchiveSymbolEntity): Long

    @Query(
        """
        SELECT * FROM archive_symbols
        WHERE day_key = :dayKey AND ins_code = :insCode
        LIMIT 1
        """
    )
    suspend fun getSymbol(dayKey: String, insCode: String): ArchiveSymbolEntity?

    @Query(
        """
        SELECT * FROM archive_symbols
        WHERE day_key = :dayKey
        ORDER BY
            CASE WHEN order_index IS NULL THEN 1 ELSE 0 END,
            order_index ASC,
            symbol COLLATE NOCASE ASC,
            ins_code ASC
        """
    )
    suspend fun getSymbolsForDay(dayKey: String): List<ArchiveSymbolEntity>

    @Query(
        """
        SELECT * FROM archive_engine_minutes
        WHERE day_key = :dayKey
        ORDER BY ins_code ASC, minute_index ASC, engine_type ASC
        """
    )
    suspend fun getEngineMinutesForDay(dayKey: String): List<ArchiveEngineMinuteEntity>

    @Query(
        """
        SELECT * FROM archive_engine_minutes
        WHERE day_key = :dayKey
          AND ins_code = :insCode
          AND engine_type = :engineType
          AND minute_index = :minuteIndex
        LIMIT 1
        """
    )
    suspend fun getEngineMinute(
        dayKey: String,
        insCode: String,
        engineType: String,
        minuteIndex: Int
    ): ArchiveEngineMinuteEntity?

    @Upsert
    suspend fun upsertEngineMinute(entity: ArchiveEngineMinuteEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertReceipt(entity: ArchiveObservationReceiptEntity): Long

    @Query("SELECT * FROM archive_observation_receipts WHERE observation_id = :observationId LIMIT 1")
    suspend fun getReceipt(observationId: String): ArchiveObservationReceiptEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertOutbox(entity: ArchiveOutboxEntity): Long

    @Query("SELECT COALESCE(SUM(payload_size_bytes), 0) FROM archive_outbox")
    suspend fun sumPendingOutboxBytes(): Long

    @Query(
        """
        SELECT * FROM archive_outbox
        ORDER BY queue_id ASC
        LIMIT :limit
        """
    )
    suspend fun getOldestPendingOutbox(limit: Int): List<ArchiveOutboxEntity>

    @Query(
        """
        SELECT * FROM archive_outbox
        WHERE observation_id NOT IN (:protectedIds)
        ORDER BY queue_id ASC
        LIMIT :limit
        """
    )
    suspend fun getOldestPendingOutboxExcluding(
        protectedIds: List<String>,
        limit: Int
    ): List<ArchiveOutboxEntity>

    @Query("DELETE FROM archive_outbox WHERE queue_id IN (:queueIds)")
    suspend fun deleteOutboxRows(queueIds: List<Long>): Int

    @Insert
    suspend fun insertOutboxEvictionAudits(entities: List<ArchiveOutboxEvictionAuditEntity>)

    @Query(
        """
        SELECT * FROM archive_outbox_eviction_audit
        ORDER BY deleted_at_ms DESC, batch_id DESC, engine_type ASC
        LIMIT :limit
        """
    )
    suspend fun getOutboxEvictionAudit(limit: Int): List<ArchiveOutboxEvictionAuditEntity>

    @Query("SELECT * FROM archive_outbox WHERE observation_id = :observationId LIMIT 1")
    suspend fun getOutbox(observationId: String): ArchiveOutboxEntity?

    @Query(
        """
        SELECT * FROM archive_outbox
        WHERE engine_type = :engineType
        ORDER BY queue_id ASC
        LIMIT :limit
        """
    )
    suspend fun getPendingOutbox(engineType: String, limit: Int): List<ArchiveOutboxEntity>

    @Query("SELECT COUNT(*) FROM archive_outbox WHERE engine_type = :engineType")
    suspend fun countPendingOutbox(engineType: String): Long

    @Query("DELETE FROM archive_outbox WHERE observation_id = :observationId")
    suspend fun acknowledgeOutbox(observationId: String): Int

    @Query(
        """
        SELECT d.* FROM archive_days AS d
        WHERE EXISTS (
            SELECT 1 FROM archive_engine_minutes AS m
            WHERE m.day_key = d.day_key
        )
        ORDER BY d.gregorian_epoch_day DESC
        """
    )
    suspend fun getDaysWithData(): List<ArchiveDayEntity>

    @Query(
        """
        SELECT d.* FROM archive_days AS d
        WHERE d.day_state = 'ARCHIVED'
          AND EXISTS (
              SELECT 1 FROM archive_engine_minutes AS m
              WHERE m.day_key = d.day_key
          )
        ORDER BY d.gregorian_epoch_day DESC, d.day_key DESC
        """
    )
    suspend fun getArchivedDaysWithData(): List<ArchiveDayEntity>

    @Query("DELETE FROM archive_days WHERE day_key IN (:dayKeys)")
    suspend fun deleteDays(dayKeys: List<String>): Int

    @Upsert
    suspend fun upsertMonitorSymbolSnapshot(entity: MonitorSymbolSnapshotEntity)

    @Query("SELECT * FROM monitor_symbol_snapshots ORDER BY symbol COLLATE NOCASE ASC")
    suspend fun getAllMonitorSymbolSnapshots(): List<MonitorSymbolSnapshotEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMonitorSymbolSparkPoints(entities: List<MonitorSymbolSparkPointEntity>)

    @Query("SELECT * FROM monitor_symbol_spark_points WHERE ins_code = :insCode ORDER BY timestamp_ms ASC")
    suspend fun getMonitorSymbolSparkPoints(insCode: String): List<MonitorSymbolSparkPointEntity>

    @Query("DELETE FROM monitor_symbol_spark_points WHERE ins_code = :insCode")
    suspend fun deleteMonitorSymbolSparkPoints(insCode: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMonitorSymbolAlerts(entities: List<MonitorSymbolAlertEntity>)

    @Query("SELECT * FROM monitor_symbol_alerts WHERE ins_code = :insCode ORDER BY alert_time_ms ASC")
    suspend fun getMonitorSymbolAlerts(insCode: String): List<MonitorSymbolAlertEntity>

    @Query("DELETE FROM monitor_symbol_alerts WHERE ins_code = :insCode")
    suspend fun deleteMonitorSymbolAlerts(insCode: String)

}
