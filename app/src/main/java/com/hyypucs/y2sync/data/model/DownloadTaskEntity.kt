package com.hyypucs.y2sync.data.model

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "download_tasks",
    foreignKeys = [
        ForeignKey(
            entity = DownloadJobEntity::class,
            parentColumns = ["id"],
            childColumns = ["job_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["job_id"]),
        Index(value = ["job_id", "remote_path"], unique = true),
        Index(value = ["status"])
    ]
)
data class DownloadTaskEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    @ColumnInfo(name = "job_id")
    val jobId: Long,
    @ColumnInfo(name = "remote_path")
    val remotePath: String,
    @ColumnInfo(name = "file_name")
    val fileName: String,
    @ColumnInfo(name = "total_bytes")
    val totalBytes: Long,
    @ColumnInfo(name = "downloaded_bytes")
    val downloadedBytes: Long = 0L,
    @ColumnInfo(name = "temp_file_uri")
    val tempFileUri: String = "",
    @ColumnInfo(name = "temp_file_path")
    val tempFilePath: String = "", // 앱 캐시/전용 공간 임시 파일 절대경로 (MediaStore 등 완충용)
    @ColumnInfo(name = "status")
    val status: String = "PENDING", // PENDING, DOWNLOADING, PAUSED, COMPLETED, FAILED
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long = System.currentTimeMillis()
)
