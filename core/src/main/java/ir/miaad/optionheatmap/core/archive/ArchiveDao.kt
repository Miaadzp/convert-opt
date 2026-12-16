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

    @Query("SELECT MIN(queued_at_ms) FROM archive_outbox")
    suspend fun oldestPendingQueuedAtMs(): Long?

    @Query("""
        SELECT COUNT(*) FROM archive_days AS d
        WHERE d.day_state = 'ARCHIVED'
          AND EXISTS (
              SELECT 1 FROM archive_engine_minutes AS m
              WHERE m.day_key = d.day_key
          )
    """)
    suspend fun countArchivedDaysWithData(): Long

    @Query("SELECT COUNT(*) FROM archive_engine_minutes")
    suspend fun countArchiveMinutes(): Long

    @Query("""
        SELECT d.* FROM archive_days AS d
        WHERE d.day_state = 'ARCHIVED'
          AND EXISTS (
              SELECT 1 FROM archive_engine_minutes AS m
              WHERE m.day_key = d.day_key
          )
        ORDER BY d.gregorian_epoch_day DESC, d.day_key DESC
        LIMIT 1
    """)
    suspend fun getLatestArchivedDayWithData(): ArchiveDayEntity?

    @Query("""
        SELECT COUNT(*) FROM archive_days AS d
        WHERE d.day_state NOT IN ('OPEN', 'ARCHIVED')
           OR d.first_data_at_ms <= 0
           OR d.last_data_at_ms < d.first_data_at_ms
           OR d.block_format_version != 1
           OR d.first_data_at_ms IS NOT (SELECT MIN(r.timestamp_ms) FROM archive_observation_receipts AS r WHERE r.day_key = d.day_key)
           OR d.last_data_at_ms IS NOT (SELECT MAX(r.timestamp_ms) FROM archive_observation_receipts AS r WHERE r.day_key = d.day_key)
           OR NOT EXISTS (
               SELECT 1 FROM archive_engine_minutes AS m
               WHERE m.day_key = d.day_key
           )
    """)
    suspend fun countInvalidArchiveDays(): Long

    @Query("""
        SELECT COUNT(*) FROM archive_engine_minutes AS m
        WHERE m.engine_type NOT IN ('FLOW_SHORT', 'FLOW_MID', 'SMART_MONEY_SHORT', 'SMART_MONEY_MID')
           OR m.minute_index NOT BETWEEN 0 AND 255
           OR m.buy_max_score < 0 OR m.buy_max_score > 1.7976931348623157e308
           OR m.sell_max_abs_score < 0 OR m.sell_max_abs_score > 1.7976931348623157e308
           OR m.buy_count < 0 OR m.sell_count < 0
           OR (m.buy_count = 0 AND m.first_buy_at_ms IS NOT NULL)
           OR (m.buy_count > 0 AND (m.first_buy_at_ms IS NULL OR m.first_buy_at_ms <= 0))
           OR (m.sell_count = 0 AND m.first_sell_at_ms IS NOT NULL)
           OR (m.sell_count > 0 AND (m.first_sell_at_ms IS NULL OR m.first_sell_at_ms <= 0))
           OR m.price_sum < 0 OR m.price_sum > 1.7976931348623157e308
           OR m.price_count < 0
           OR (m.price_count = 0 AND (
               m.price_sum != 0 OR m.first_price IS NOT NULL OR m.first_price_at_ms IS NOT NULL
               OR m.last_price IS NOT NULL OR m.last_price_at_ms IS NOT NULL
               OR m.min_price IS NOT NULL OR m.max_price IS NOT NULL
           ))
           OR (m.price_count > 0 AND (
               m.first_price IS NULL OR m.first_price <= 0 OR m.first_price > 1.7976931348623157e308
               OR m.last_price IS NULL OR m.last_price <= 0 OR m.last_price > 1.7976931348623157e308
               OR m.min_price IS NULL OR m.min_price <= 0 OR m.min_price > 1.7976931348623157e308
               OR m.max_price IS NULL OR m.max_price <= 0 OR m.max_price > 1.7976931348623157e308
               OR m.first_price_at_ms IS NULL OR m.first_price_at_ms <= 0
               OR m.last_price_at_ms IS NULL OR m.last_price_at_ms < m.first_price_at_ms
               OR m.min_price > m.max_price
               OR m.first_price < m.min_price OR m.first_price > m.max_price
               OR m.last_price < m.min_price OR m.last_price > m.max_price
           ))
    """)
    suspend fun countInvalidArchiveMinutes(): Long

    @Query("""
        SELECT COUNT(*) FROM archive_observation_receipts AS r
        WHERE NOT EXISTS (
            SELECT 1 FROM archive_engine_minutes AS m
            WHERE m.day_key = r.day_key
              AND m.ins_code = r.ins_code
              AND m.engine_type = r.engine_type
              AND m.minute_index = r.minute_index
        )
    """)
    suspend fun countOrphanArchiveReceipts(): Long

    @Query("""
        SELECT COUNT(*) FROM archive_engine_minutes AS m
        LEFT JOIN (
            SELECT day_key, ins_code, engine_type, minute_index,
                SUM(CASE WHEN bias LIKE 'خرید%' THEN 1 ELSE 0 END) AS buy_count,
                SUM(CASE WHEN bias LIKE 'فروش%' THEN 1 ELSE 0 END) AS sell_count,
                MAX(CASE WHEN bias LIKE 'خرید%' THEN score ELSE 0 END) AS buy_max_score,
                MAX(CASE WHEN bias LIKE 'فروش%' THEN ABS(score) ELSE 0 END) AS sell_max_abs_score,
                MIN(CASE WHEN bias LIKE 'خرید%' THEN timestamp_ms END) AS first_buy_at_ms,
                MIN(CASE WHEN bias LIKE 'فروش%' THEN timestamp_ms END) AS first_sell_at_ms,
                SUM(CASE WHEN price > 0 AND price <= 1.7976931348623157e308 THEN price ELSE 0 END) AS price_sum,
                SUM(CASE WHEN price > 0 AND price <= 1.7976931348623157e308 THEN 1 ELSE 0 END) AS price_count,
                MIN(CASE WHEN price > 0 AND price <= 1.7976931348623157e308 THEN timestamp_ms END) AS first_price_at_ms,
                MAX(CASE WHEN price > 0 AND price <= 1.7976931348623157e308 THEN timestamp_ms END) AS last_price_at_ms,
                MIN(CASE WHEN price > 0 AND price <= 1.7976931348623157e308 THEN price END) AS min_price,
                MAX(CASE WHEN price > 0 AND price <= 1.7976931348623157e308 THEN price END) AS max_price
            FROM archive_observation_receipts
            GROUP BY day_key, ins_code, engine_type, minute_index
        ) AS r
        ON r.day_key = m.day_key AND r.ins_code = m.ins_code
           AND r.engine_type = m.engine_type AND r.minute_index = m.minute_index
        WHERE r.day_key IS NULL
           OR m.buy_count != COALESCE(r.buy_count, 0)
           OR m.sell_count != COALESCE(r.sell_count, 0)
           OR m.buy_max_score != MAX(0, COALESCE(r.buy_max_score, 0))
           OR m.sell_max_abs_score != MAX(0, COALESCE(r.sell_max_abs_score, 0))
           OR m.first_buy_at_ms IS NOT r.first_buy_at_ms
           OR m.first_sell_at_ms IS NOT r.first_sell_at_ms
           OR m.price_count != COALESCE(r.price_count, 0)
           OR ABS(m.price_sum - COALESCE(r.price_sum, 0)) >
                0.000001 * MAX(1, ABS(COALESCE(r.price_sum, 0)))
           OR m.first_price_at_ms IS NOT r.first_price_at_ms
           OR m.last_price_at_ms IS NOT r.last_price_at_ms
           OR m.min_price IS NOT r.min_price
           OR m.max_price IS NOT r.max_price
           OR (m.price_count > 0 AND NOT EXISTS (
               SELECT 1 FROM archive_observation_receipts AS first_receipt
               WHERE first_receipt.day_key = m.day_key
                 AND first_receipt.ins_code = m.ins_code
                 AND first_receipt.engine_type = m.engine_type
                 AND first_receipt.minute_index = m.minute_index
                 AND first_receipt.timestamp_ms = m.first_price_at_ms
                 AND first_receipt.price = m.first_price
           ))
           OR (m.price_count > 0 AND NOT EXISTS (
               SELECT 1 FROM archive_observation_receipts AS last_receipt
               WHERE last_receipt.day_key = m.day_key
                 AND last_receipt.ins_code = m.ins_code
                 AND last_receipt.engine_type = m.engine_type
                 AND last_receipt.minute_index = m.minute_index
                 AND last_receipt.timestamp_ms = m.last_price_at_ms
                 AND last_receipt.price = m.last_price
           ))
    """)
    suspend fun countInconsistentArchiveMinuteAggregates(): Long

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

    @Query("DELETE FROM monitor_symbol_spark_points")
    suspend fun deleteAllMonitorSymbolSparkPoints()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMonitorSymbolAlerts(entities: List<MonitorSymbolAlertEntity>)

    @Query("SELECT * FROM monitor_symbol_alerts WHERE ins_code = :insCode ORDER BY alert_time_ms ASC")
    suspend fun getMonitorSymbolAlerts(insCode: String): List<MonitorSymbolAlertEntity>

    @Query("DELETE FROM monitor_symbol_alerts WHERE ins_code = :insCode")
    suspend fun deleteMonitorSymbolAlerts(insCode: String)

    @Query("DELETE FROM monitor_symbol_spark_points")
    suspend fun deleteAllMonitorSymbolSparkPoints()

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAlertHistory(entities: List<MonitorAlertHistoryEntity>)

    @Query("SELECT * FROM monitor_alert_history ORDER BY timestamp_ms DESC, id DESC")
    suspend fun getAlertHistory(): List<MonitorAlertHistoryEntity>

    @Query("SELECT COUNT(*) FROM monitor_alert_history")
    suspend fun countAlertHistory(): Long

    @Query("""
        SELECT day_key, gregorian_epoch_day FROM monitor_alert_history
        GROUP BY day_key, gregorian_epoch_day
        ORDER BY gregorian_epoch_day DESC, day_key DESC
    """)
    suspend fun getAlertHistoryDays(): List<AlertHistoryDay>

    @Query("DELETE FROM monitor_alert_history WHERE day_key IN (:dayKeys)")
    suspend fun deleteAlertHistoryDays(dayKeys: List<String>)

}
