package com.hyypucs.y2sync.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.hyypucs.y2sync.data.model.SyncLogEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SyncLogDao {
    @Query("SELECT * FROM sync_logs ORDER BY timestamp DESC LIMIT :limit")
    fun getRecentLogsFlow(limit: Int = 200): Flow<List<SyncLogEntity>>

    @Query("SELECT * FROM sync_logs WHERE log_type = :logType ORDER BY timestamp DESC LIMIT :limit")
    fun getLogsByTypeFlow(logType: String, limit: Int = 200): Flow<List<SyncLogEntity>>

    @Query("SELECT * FROM sync_logs WHERE job_id = :jobId ORDER BY timestamp DESC LIMIT :limit")
    fun getLogsByJobFlow(jobId: Long, limit: Int = 100): Flow<List<SyncLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLog(log: SyncLogEntity): Long

    @Query("DELETE FROM sync_logs")
    suspend fun clearAllLogs()

    @Query("DELETE FROM sync_logs WHERE id IN (SELECT id FROM sync_logs ORDER BY timestamp ASC LIMIT :count)")
    suspend fun deleteOldestLogs(count: Int)

    @Query("SELECT COUNT(*) FROM sync_logs")
    fun getTotalLogCountFlow(): Flow<Int>

    @Query("SELECT COUNT(*) FROM sync_logs")
    suspend fun getTotalLogCount(): Int

    @Query("DELETE FROM sync_logs WHERE id NOT IN (SELECT id FROM sync_logs ORDER BY timestamp DESC LIMIT :maxCount)")
    suspend fun pruneOldLogs(maxCount: Int)
}
