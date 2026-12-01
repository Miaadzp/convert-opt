package ir.miaad.optionheatmap.storage.spike

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query

@Dao
interface SpikeDao {
    @Insert
    suspend fun insert(entity: SpikeEntity)

    @Query("SELECT * FROM room_ksp_spike")
    suspend fun getAll(): List<SpikeEntity>
}
