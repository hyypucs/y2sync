package com.hyypucs.y2sync.data.database

import androidx.room.Database
import androidx.room.RoomDatabase
import com.hyypucs.y2sync.data.dao.DailyJobStatsDao
import com.hyypucs.y2sync.data.dao.DownloadJobDao
import com.hyypucs.y2sync.data.dao.DownloadTaskDao
import com.hyypucs.y2sync.data.dao.DownloadedFileDao
import com.hyypucs.y2sync.data.dao.SyncLogDao
import com.hyypucs.y2sync.data.dao.WebDavServerDao
import com.hyypucs.y2sync.data.model.DailyJobStatsEntity
import com.hyypucs.y2sync.data.model.DownloadJobEntity
import com.hyypucs.y2sync.data.model.DownloadTaskEntity
import com.hyypucs.y2sync.data.model.DownloadedFileEntity
import com.hyypucs.y2sync.data.model.SyncLogEntity
import com.hyypucs.y2sync.data.model.WebDavServerEntity

@Database(
    entities = [
        WebDavServerEntity::class,
        DownloadJobEntity::class,
        DownloadedFileEntity::class,
        DailyJobStatsEntity::class,
        SyncLogEntity::class,
        DownloadTaskEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun webDavServerDao(): WebDavServerDao
    abstract fun downloadJobDao(): DownloadJobDao
    abstract fun downloadedFileDao(): DownloadedFileDao
    abstract fun dailyJobStatsDao(): DailyJobStatsDao
    abstract fun syncLogDao(): SyncLogDao
    abstract fun downloadTaskDao(): DownloadTaskDao
}
