package com.tracker.expensetracker.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.tracker.expensetracker.data.local.entity.PortableSettingsEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface PortableSettingsDao {
    @Query("SELECT * FROM portable_settings WHERE id = 1")
    fun observe(): Flow<PortableSettingsEntity?>

    @Query("SELECT * FROM portable_settings WHERE id = 1")
    suspend fun read(): PortableSettingsEntity?

    @Upsert
    suspend fun save(settings: PortableSettingsEntity)
}
