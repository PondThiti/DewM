package com.stardewhub.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.stardewhub.app.data.local.entity.DownloadRecordEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadRecordDao {
    @Query("SELECT * FROM download_records ORDER BY updatedAtMillis DESC LIMIT 30")
    fun observeRecent(): Flow<List<DownloadRecordEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(record: DownloadRecordEntity)

    @Query("UPDATE download_records SET status = :status, progress = :progress, errorMessage = :error, updatedAtMillis = :updatedAt WHERE workId = :workId")
    suspend fun updateStatus(
        workId: String,
        status: String,
        progress: Int,
        error: String?,
        updatedAt: Long = System.currentTimeMillis()
    )
}
