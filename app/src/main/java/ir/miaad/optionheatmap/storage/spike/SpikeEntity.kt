package ir.miaad.optionheatmap.storage.spike

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "room_ksp_spike")
data class SpikeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val value: String
)
