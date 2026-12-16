package ir.miaad.optionheatmap.core.archive

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ArchiveDayEntity::class,
        ArchiveSymbolEntity::class,
        ArchiveEngineMinuteEntity::class,
        ArchiveObservationReceiptEntity::class,
        ArchiveOutboxEntity::class,
        ArchiveOutboxEvictionAuditEntity::class,
        MonitorSymbolSnapshotEntity::class,
        MonitorSymbolSparkPointEntity::class,
        MonitorSymbolAlertEntity::class,
        MonitorAlertHistoryEntity::class
    ],
    version = 4,
    exportSchema = true
)
abstract class ArchiveDatabase : RoomDatabase() {
    abstract fun archiveDao(): ArchiveDao

    companion object {
        private const val DATABASE_NAME = "option-archive.db"

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    """
                    ALTER TABLE archive_outbox
                    ADD COLUMN payload_size_bytes INTEGER NOT NULL DEFAULT 0
                    """.trimIndent()
                )
                database.execSQL(
                    """
                    UPDATE archive_outbox
                    SET payload_size_bytes =
                        length(CAST(observation_id AS BLOB)) +
                        length(CAST(engine_type AS BLOB)) +
                        length(CAST(bias AS BLOB)) +
                        length(CAST(symbol AS BLOB)) +
                        length(CAST(ins_code AS BLOB)) +
                        length(CAST(day_key AS BLOB)) +
                        COALESCE(length(CAST(full_name AS BLOB)), 0) +
                        8 + 8 + 8 + 8 + 4 + 8 +
                        CASE WHEN order_index IS NULL THEN 0 ELSE 4 END
                    """.trimIndent()
                )
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS archive_outbox_eviction_audit (
                        batch_id TEXT NOT NULL,
                        engine_type TEXT NOT NULL,
                        deleted_count INTEGER NOT NULL,
                        symbols TEXT NOT NULL,
                        ins_codes TEXT NOT NULL,
                        first_timestamp_ms INTEGER NOT NULL,
                        last_timestamp_ms INTEGER NOT NULL,
                        deleted_bytes INTEGER NOT NULL,
                        deleted_at_ms INTEGER NOT NULL,
                        PRIMARY KEY(batch_id, engine_type)
                    )
                    """.trimIndent()
                )
                database.execSQL(
                    """
                    CREATE INDEX IF NOT EXISTS
                    index_archive_outbox_eviction_audit_deleted_at_ms
                    ON archive_outbox_eviction_audit(deleted_at_ms)
                    """.trimIndent()
                )
            }
        }


        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS monitor_symbol_snapshots (
    ins_code TEXT NOT NULL,
    symbol TEXT NOT NULL,
    price_last_trade REAL,
    price_yesterday REAL,
    price_total_volume REAL,
    price_c_etaval TEXT,
    price_last_trade_at_ms INTEGER,
    best_bid_price REAL,
    best_bid_qty REAL,
    best_ask_price REAL,
    best_ask_qty REAL,
    limits_max_price REAL,
    limits_min_price REAL,
    result_side TEXT,
    result_queue_volume REAL,
    result_queue_change_pct REAL,
    result_volume_multiple REAL,
    search_health_status TEXT NOT NULL,
    search_health_last_success_ms INTEGER,
    search_health_message TEXT,
    info_health_status TEXT NOT NULL,
    info_health_last_success_ms INTEGER,
    info_health_message TEXT,
    price_health_status TEXT NOT NULL,
    price_health_last_success_ms INTEGER,
    price_health_message TEXT,
    best_health_status TEXT NOT NULL,
    best_health_last_success_ms INTEGER,
    best_health_message TEXT,
    last_complete_cycle_ms INTEGER,
    level_1_present INTEGER NOT NULL,
    level_1_number INTEGER,
    level_1_bid_price REAL,
    level_1_bid_qty REAL,
    level_1_bid_order_count REAL,
    level_1_ask_price REAL,
    level_1_ask_qty REAL,
    level_1_ask_order_count REAL,
    level_2_present INTEGER NOT NULL,
    level_2_number INTEGER,
    level_2_bid_price REAL,
    level_2_bid_qty REAL,
    level_2_bid_order_count REAL,
    level_2_ask_price REAL,
    level_2_ask_qty REAL,
    level_2_ask_order_count REAL,
    level_3_present INTEGER NOT NULL,
    level_3_number INTEGER,
    level_3_bid_price REAL,
    level_3_bid_qty REAL,
    level_3_bid_order_count REAL,
    level_3_ask_price REAL,
    level_3_ask_qty REAL,
    level_3_ask_order_count REAL,
    level_4_present INTEGER NOT NULL,
    level_4_number INTEGER,
    level_4_bid_price REAL,
    level_4_bid_qty REAL,
    level_4_bid_order_count REAL,
    level_4_ask_price REAL,
    level_4_ask_qty REAL,
    level_4_ask_order_count REAL,
    level_5_present INTEGER NOT NULL,
    level_5_number INTEGER,
    level_5_bid_price REAL,
    level_5_bid_qty REAL,
    level_5_bid_order_count REAL,
    level_5_ask_price REAL,
    level_5_ask_qty REAL,
    level_5_ask_order_count REAL,
    PRIMARY KEY(ins_code)
)
                    """.trimIndent()
                )
                database.execSQL("CREATE INDEX IF NOT EXISTS index_monitor_symbol_snapshots_symbol ON monitor_symbol_snapshots(symbol)")
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS monitor_symbol_spark_points (
                        ins_code TEXT NOT NULL,
                        timestamp_ms INTEGER NOT NULL,
                        queue_volume REAL NOT NULL,
                        PRIMARY KEY(ins_code, timestamp_ms),
                        FOREIGN KEY(ins_code) REFERENCES monitor_symbol_snapshots(ins_code) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                database.execSQL("CREATE INDEX IF NOT EXISTS index_monitor_symbol_spark_points_ins_code_timestamp_ms ON monitor_symbol_spark_points(ins_code, timestamp_ms)")
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS monitor_symbol_alerts (
                        ins_code TEXT NOT NULL,
                        alert_time_ms INTEGER NOT NULL,
                        alert_kind TEXT NOT NULL,
                        alert_text TEXT NOT NULL,
                        alert_code TEXT NOT NULL,
                        PRIMARY KEY(ins_code, alert_time_ms, alert_kind),
                        FOREIGN KEY(ins_code) REFERENCES monitor_symbol_snapshots(ins_code) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                database.execSQL("CREATE INDEX IF NOT EXISTS index_monitor_symbol_alerts_ins_code_alert_time_ms ON monitor_symbol_alerts(ins_code, alert_time_ms)")
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("""
                    CREATE TABLE IF NOT EXISTS monitor_alert_history (
                        id TEXT NOT NULL,
                        timestamp_ms INTEGER NOT NULL,
                        day_key TEXT NOT NULL,
                        gregorian_epoch_day INTEGER NOT NULL,
                        symbol TEXT NOT NULL,
                        alert_kind TEXT NOT NULL,
                        alert_text TEXT NOT NULL,
                        alert_code TEXT NOT NULL,
                        PRIMARY KEY(id)
                    )
                """.trimIndent())
                database.execSQL("CREATE INDEX IF NOT EXISTS index_monitor_alert_history_gregorian_epoch_day ON monitor_alert_history(gregorian_epoch_day)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_monitor_alert_history_timestamp_ms ON monitor_alert_history(timestamp_ms)")
            }
        }

        @Volatile
        private var instance: ArchiveDatabase? = null

        fun getInstance(context: Context): ArchiveDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    ArchiveDatabase::class.java,
                    DATABASE_NAME
                ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4).build().also { instance = it }
            }
    }
}
