package ir.miaad.optionheatmap.storage.spike

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [SpikeEntity::class],
    version = 1,
    exportSchema = false
)
abstract class SpikeDatabase : RoomDatabase() {
    abstract fun spikeDao(): SpikeDao
}
