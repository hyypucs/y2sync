package com.hyypucs.y2sync.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.hyypucs.y2sync.data.model.DownloadTaskEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadTaskDao {
    @Query("SELECT * FROM download_tasks WHERE job_id = :jobId AND remote_path = :remotePath LIMIT 1")
    suspend fun getTaskByRemotePath(jobId: Long, remotePath: String): DownloadTaskEntity?

    @Query("SELECT * FROM download_tasks WHERE job_id = :jobId AND status IN ('PENDING', 'DOWNLOADING', 'PAUSED')")
    suspend fun getUnfinishedTasksByJob(jobId: Long): List<DownloadTaskEntity>

    @Query("SELECT * FROM download_tasks WHERE status IN ('PENDING', 'DOWNLOADING', 'PAUSED')")
    suspend fun getAllUnfinishedTasks(): List<DownloadTaskEntity>

    @Query("SELECT COUNT(*) FROM download_tasks WHERE job_id = :jobId AND status IN ('PENDING', 'DOWNLOADING', 'PAUSED')")
    fun getPendingTaskCountFlow(jobId: Long): Flow<Int>

    @Query("SELECT * FROM download_tasks WHERE job_id = :jobId AND status = 'DOWNLOADING' LIMIT 1")
    fun getActiveDownloadingTaskForJobFlow(jobId: Long): Flow<DownloadTaskEntity?>

    @Query("SELECT * FROM download_tasks WHERE job_id = :jobId ORDER BY id ASC")
    fun getTasksByJobFlow(jobId: Long): Flow<List<DownloadTaskEntity>>

    @Query("SELECT * FROM download_tasks WHERE status = 'DOWNLOADING'")
    fun getActiveDownloadingTasksFlow(): Flow<List<DownloadTaskEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrUpdateTask(task: DownloadTaskEntity): Long

    @Update
    suspend fun updateTask(task: DownloadTaskEntity)

    @Query("UPDATE download_tasks SET status = :status, downloaded_bytes = :downloadedBytes, updated_at = :updatedAt WHERE id = :id")
    suspend fun updateProgress(id: Long, downloadedBytes: Long, status: String, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE download_tasks SET status = 'PAUSED' WHERE status = 'DOWNLOADING'")
    suspend fun markAllDownloadingAsPaused()

    @Query("DELETE FROM download_tasks WHERE id = :id")
    suspend fun deleteTask(id: Long)

    @Query("DELETE FROM download_tasks WHERE job_id = :jobId AND remote_path = :remotePath")
    suspend fun deleteTaskByRemotePath(jobId: Long, remotePath: String)

    @Query("DELETE FROM download_tasks WHERE job_id = :jobId")
    suspend fun deleteTasksByJob(jobId: Long)

    @Query("DELETE FROM download_tasks WHERE status IN ('PENDING', 'DOWNLOADING', 'PAUSED')")
    suspend fun deleteAllUnfinishedTasks()
}
