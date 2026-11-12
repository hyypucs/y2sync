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

    @Query(
        "SELECT " +
            "SUM(wifi_download_count) as total_wifi_count, " +
            "SUM(cellular_download_count) as total_cellular_count, " +
            "SUM(wifi_download_count + cellular_download_count) as total_count, " +
            "SUM(cellular_bytes_used) as total_bytes " +
            "FROM daily_job_stats WHERE date = :date"
    )
    fun getTodayTotalStatsFlow(date: String): Flow<TodayTotalStats?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrUpdate(stats: DailyJobStatsEntity)

    @Query(
        "UPDATE daily_job_stats " +
            "SET wifi_download_count = wifi_download_count + :wifiCount, " +
            "cellular_download_count = cellular_download_count + :cellularCount, " +
            "cellular_bytes_used = cellular_bytes_used + :cellularBytes " +
            "WHERE job_id = :jobId AND date = :date"
    )
    suspend fun incrementStats(jobId: Long, date: String, wifiCount: Int, cellularCount: Int, cellularBytes: Long)

    @Query(
        "INSERT INTO daily_job_stats (job_id, date, wifi_download_count, cellular_download_count, cellular_bytes_used) " +
            "VALUES (:jobId, :date, :wifiCount, :cellularCount, :cellularBytes) " +
            "ON CONFLICT(job_id, date) DO UPDATE SET " +
            "wifi_download_count = wifi_download_count + :wifiCount, " +
            "cellular_download_count = cellular_download_count + :cellularCount, " +
            "cellular_bytes_used = cellular_bytes_used + :cellularBytes"
    )
    suspend fun upsertIncrement(jobId: Long, date: String, wifiCount: Int, cellularCount: Int, cellularBytes: Long)

    @Query(
        "INSERT INTO daily_job_stats (job_id, date, wifi_download_count, cellular_download_count, cellular_bytes_used, extra_download_count) " +
            "VALUES (:jobId, :date, 0, 0, 0, :extraCount) " +
            "ON CONFLICT(job_id, date) DO UPDATE SET " +
            "extra_download_count = extra_download_count + :extraCount"
    )
    suspend fun addExtraDownloadCount(jobId: Long, date: String, extraCount: Int)
}

data class TodayTotalStats(
    val total_wifi_count: Int?,
    val total_cellular_count: Int?,
    val total_count: Int?,
    val total_bytes: Long?
)
