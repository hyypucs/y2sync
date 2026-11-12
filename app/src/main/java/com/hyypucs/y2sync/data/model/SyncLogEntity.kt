package com.hyypucs.y2sync.data.model

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "sync_logs",
    indices = [
        Index(value = ["job_id"]),
        Index(value = ["timestamp"]),
        Index(value = ["log_type"])
    ]
)
data class SyncLogEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    @ColumnInfo(name = "job_id")
    val jobId: Long,
    @ColumnInfo(name = "job_title")
    val jobTitle: String,
    @ColumnInfo(name = "log_type")
    val logType: String, // DOWNLOAD, DELETE, WARNING, ERROR, EMERGENCY_CLEANUP
    @ColumnInfo(name = "file_name")
    val fileName: String,
    @ColumnInfo(name = "remote_path")
    val remotePath: String = "",
    @ColumnInfo(name = "message")
    val message: String,
    @ColumnInfo(name = "timestamp")
    val timestamp: Long = System.currentTimeMillis()
)
