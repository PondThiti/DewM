package com.stardewhub.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.stardewhub.app.data.local.entity.ModProfileEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ModProfileDao {
    @Query("SELECT * FROM mod_profiles ORDER BY createdAtMillis DESC")
    fun observeProfiles(): Flow<List<ModProfileEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(profile: ModProfileEntity): Long

    @Query("DELETE FROM mod_profiles WHERE id = :id")
    suspend fun deleteById(id: Long)
}
