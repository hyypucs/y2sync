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
    @ColumnInfo(name = "download_count")
    val downloadCount: Int = 0,
    @ColumnInfo(name = "mobile_bytes_used")
    val mobileBytesUsed: Long = 0L
)
