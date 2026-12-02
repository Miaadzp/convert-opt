package ir.miaad.optionheatmap.core.archive

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        ArchiveDayEntity::class,
        ArchiveSymbolEntity::class,
        ArchiveEngineMinuteEntity::class,
        ArchiveObservationReceiptEntity::class,
        ArchiveOutboxEntity::class
    ],
    version = 1,
    exportSchema = true
)
abstract class ArchiveDatabase : RoomDatabase() {
    abstract fun archiveDao(): ArchiveDao

    companion object {
        private const val DATABASE_NAME = "option-archive.db"

        @Volatile
        private var instance: ArchiveDatabase? = null

        fun getInstance(context: Context): ArchiveDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    ArchiveDatabase::class.java,
                    DATABASE_NAME
                ).build().also { instance = it }
            }
    }
}
