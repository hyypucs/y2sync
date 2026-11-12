package com.hyypucs.y2sync.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.hyypucs.y2sync.data.model.DownloadedFileEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadedFileDao {
    @Query("SELECT * FROM downloaded_files WHERE job_id = :jobId AND is_deleted = 0 ORDER BY downloaded_at DESC")
    fun getFilesByJobFlow(jobId: Long): Flow<List<DownloadedFileEntity>>

    @Query("SELECT COUNT(*) FROM downloaded_files WHERE job_id = :jobId AND is_deleted = 0")
    fun getCompletedFileCountFlow(jobId: Long): Flow<Int>

    @Query("SELECT EXISTS(SELECT 1 FROM downloaded_files WHERE job_id = :jobId AND remote_path = :remotePath)")
    suspend fun isFileAlreadyDownloaded(jobId: Long, remotePath: String): Boolean

    @Query("DELETE FROM downloaded_files WHERE job_id = :jobId AND remote_path = :remotePath")
    suspend fun deleteDownloadedFileByRemotePath(jobId: Long, remotePath: String)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertFile(file: DownloadedFileEntity): Long

    @Query("SELECT * FROM downloaded_files WHERE expire_at > 0 AND expire_at <= :currentTime AND is_deleted = 0 LIMIT :limit")
    suspend fun getExpiredFiles(currentTime: Long, limit: Int = 100): List<DownloadedFileEntity>

    @Query("SELECT COUNT(*) FROM downloaded_files WHERE job_id = :jobId AND expire_at > :currentTime AND is_deleted = 0")
    fun getPendingDeletionCountFlow(jobId: Long, currentTime: Long): Flow<Int>

    @Query("UPDATE downloaded_files SET is_deleted = 1 WHERE id = :id")
    suspend fun markAsDeleted(id: Long)

    @Update
    suspend fun updateFile(file: DownloadedFileEntity)
}
