package com.stardewhub.app.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import com.stardewhub.app.data.local.dao.CachedModDao
import com.stardewhub.app.data.local.dao.DownloadRecordDao
import com.stardewhub.app.data.local.dao.ModProfileDao
import com.stardewhub.app.data.local.entity.CachedModEntity
import com.stardewhub.app.data.local.entity.DownloadRecordEntity
import com.stardewhub.app.data.local.entity.ModProfileEntity

@Database(
    entities = [
        CachedModEntity::class,
        ModProfileEntity::class,
        DownloadRecordEntity::class
    ],
    version = 1,
    exportSchema = true
)
abstract class StardewHubDatabase : RoomDatabase() {
    abstract fun cachedModDao(): CachedModDao
    abstract fun modProfileDao(): ModProfileDao
    abstract fun downloadRecordDao(): DownloadRecordDao
}
