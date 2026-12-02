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
        ArchiveOutboxEvictionAuditEntity::class
    ],
    version = 2,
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

        @Volatile
        private var instance: ArchiveDatabase? = null

        fun getInstance(context: Context): ArchiveDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    ArchiveDatabase::class.java,
                    DATABASE_NAME
                ).addMigrations(MIGRATION_1_2).build().also { instance = it }
            }
    }
}
