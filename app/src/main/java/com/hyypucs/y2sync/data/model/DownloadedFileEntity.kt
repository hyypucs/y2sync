package com.hyypucs.y2sync.data.model

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "downloaded_files",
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
        Index(value = ["expire_at", "is_deleted"])
    ]
)
data class DownloadedFileEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    @ColumnInfo(name = "job_id")
    val jobId: Long,
    @ColumnInfo(name = "remote_path")
    val remotePath: String,
    @ColumnInfo(name = "local_file_uri")
    val localFileUri: String,
    @ColumnInfo(name = "file_name")
    val fileName: String,
    @ColumnInfo(name = "file_size")
    val fileSize: Long,
    @ColumnInfo(name = "is_mediastore")
    val isMediaStore: Boolean = false, // MediaStore 파일 여부
    @ColumnInfo(name = "downloaded_at")
    val downloadedAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "expire_at")
    val expireAt: Long = 0, // 0 = 만료 없음
    @ColumnInfo(name = "is_deleted")
    val isDeleted: Boolean = false,
    @ColumnInfo(name = "is_skipped")
    val isSkipped: Boolean = false
)
