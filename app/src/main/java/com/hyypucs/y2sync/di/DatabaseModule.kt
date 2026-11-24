package com.hyypucs.y2sync.di

import android.content.Context
import androidx.room.Room
import com.hyypucs.y2sync.data.dao.DailyJobStatsDao
import com.hyypucs.y2sync.data.dao.DownloadJobDao
import com.hyypucs.y2sync.data.dao.DownloadTaskDao
import com.hyypucs.y2sync.data.dao.DownloadedFileDao
import com.hyypucs.y2sync.data.dao.SyncLogDao
import com.hyypucs.y2sync.data.dao.WebDavServerDao
import com.hyypucs.y2sync.data.database.AppDatabase
import com.hyypucs.y2sync.data.database.MIGRATION_3_4
import com.hyypucs.y2sync.data.database.MIGRATION_6_7
import com.hyypucs.y2sync.data.database.MIGRATION_7_8
import com.hyypucs.y2sync.data.database.MIGRATION_8_9
import com.hyypucs.y2sync.data.database.MIGRATION_9_10
import com.hyypucs.y2sync.data.database.MIGRATION_10_11
import com.hyypucs.y2sync.data.database.MIGRATION_11_12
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
    fun provideDatabase(@ApplicationContext context: Context): AppDatabase {
        return Room.databaseBuilder(
            context,
            AppDatabase::class.java,
            "y2sync_database"
        )
            .addMigrations(MIGRATION_3_4, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12)
            .fallbackToDestructiveMigration()
            .build()
    }

    @Provides
    fun provideWebDavServerDao(db: AppDatabase): WebDavServerDao = db.webDavServerDao()

    @Provides
    fun provideDownloadJobDao(db: AppDatabase): DownloadJobDao = db.downloadJobDao()

    @Provides
    fun provideDownloadedFileDao(db: AppDatabase): DownloadedFileDao = db.downloadedFileDao()

    @Provides
    fun provideDailyJobStatsDao(db: AppDatabase): DailyJobStatsDao = db.dailyJobStatsDao()

    @Provides
    fun provideSyncLogDao(db: AppDatabase): SyncLogDao = db.syncLogDao()

    @Provides
    fun provideDownloadTaskDao(db: AppDatabase): DownloadTaskDao = db.downloadTaskDao()
}
