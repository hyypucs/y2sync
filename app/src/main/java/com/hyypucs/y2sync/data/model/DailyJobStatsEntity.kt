package com.hyypucs.y2sync.data.model

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

@Entity(
    tableName = "daily_job_stats",
    primaryKeys = ["job_id", "date"],
    foreignKeys = [
        ForeignKey(
            entity = DownloadJobEntity::class,
            parentColumns = ["id"],
            childColumns = ["job_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["job_id"])]
)
data class DailyJobStatsEntity(
    @ColumnInfo(name = "job_id")
    val jobId: Long,
    @ColumnInfo(name = "date")
    val date: String, // YYYY-MM-DD
    @ColumnInfo(name = "wifi_download_count")
    val wifiDownloadCount: Int = 0,
    @ColumnInfo(name = "cellular_download_count")
    val cellularDownloadCount: Int = 0,
    @ColumnInfo(name = "cellular_bytes_used")
    val cellularBytesUsed: Long = 0L,
    @ColumnInfo(name = "extra_download_count", defaultValue = "0")
    val extraDownloadCount: Int = 0
)
