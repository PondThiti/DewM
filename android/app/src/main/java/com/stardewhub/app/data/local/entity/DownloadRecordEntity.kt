package com.stardewhub.app.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "download_records")
data class DownloadRecordEntity(
    @PrimaryKey val workId: String,
    val modId: String,
    val modName: String,
    val fileName: String,
    val status: String,
    val progress: Int,
    val errorMessage: String?,
    val updatedAtMillis: Long
)
