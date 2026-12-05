package com.stardewhub.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.stardewhub.app.data.local.entity.CachedModEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CachedModDao {
    @Query("SELECT * FROM cached_mods ORDER BY endorsements DESC")
    fun observeAllByPopular(): Flow<List<CachedModEntity>>

    @Query("SELECT * FROM cached_mods ORDER BY updatedTimestamp DESC")
    fun observeAllByUpdated(): Flow<List<CachedModEntity>>

    @Query("SELECT * FROM cached_mods WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): CachedModEntity?

    @Query("SELECT COUNT(*) FROM cached_mods")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<CachedModEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: CachedModEntity)

    @Query("DELETE FROM cached_mods")
    suspend fun clearAll()
}
