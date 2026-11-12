package com.hyypucs.y2sync.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.hyypucs.y2sync.data.model.DailyJobStatsEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface DailyJobStatsDao {
    @Query("SELECT * FROM daily_job_stats WHERE job_id = :jobId AND date = :date")
    suspend fun getStats(jobId: Long, date: String): DailyJobStatsEntity?

    @Query("SELECT * FROM daily_job_stats WHERE job_id = :jobId AND date = :date")
    fun getStatsFlow(jobId: Long, date: String): Flow<DailyJobStatsEntity?>

    @Query("SELECT SUM(download_count) as total_count, SUM(mobile_bytes_used) as total_bytes FROM daily_job_stats WHERE date = :date")
    fun getTodayTotalStatsFlow(date: String): Flow<TodayTotalStats?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrUpdate(stats: DailyJobStatsEntity)

    @Query("UPDATE daily_job_stats SET download_count = download_count + :count, mobile_bytes_used = mobile_bytes_used + :bytes WHERE job_id = :jobId AND date = :date")
    suspend fun incrementStats(jobId: Long, date: String, count: Int, bytes: Long)

    @Query(
        "INSERT INTO daily_job_stats (job_id, date, download_count, mobile_bytes_used) VALUES (:jobId, :date, :count, :bytes) " +
            "ON CONFLICT(job_id, date) DO UPDATE SET download_count = download_count + :count, mobile_bytes_used = mobile_bytes_used + :bytes"
    )
    suspend fun upsertIncrement(jobId: Long, date: String, count: Int, bytes: Long)
}

data class TodayTotalStats(
    val total_count: Int?,
    val total_bytes: Long?
)
