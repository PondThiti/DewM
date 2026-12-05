package com.stardewhub.app.di

import android.content.Context
import androidx.room.Room
import com.stardewhub.app.data.local.StardewHubDatabase
import com.stardewhub.app.data.local.dao.CachedModDao
import com.stardewhub.app.data.local.dao.DownloadRecordDao
import com.stardewhub.app.data.local.dao.ModProfileDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): StardewHubDatabase {
        return Room.databaseBuilder(
            context,
            StardewHubDatabase::class.java,
            "stardewhub.db"
        ).fallbackToDestructiveMigration().build()
    }

    @Provides
    fun provideCachedModDao(db: StardewHubDatabase): CachedModDao = db.cachedModDao()

    @Provides
    fun provideModProfileDao(db: StardewHubDatabase): ModProfileDao = db.modProfileDao()

    @Provides
    fun provideDownloadRecordDao(db: StardewHubDatabase): DownloadRecordDao = db.downloadRecordDao()
}
