package com.hyypucs.y2sync.data.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.hyypucs.y2sync.data.model.DownloadJobEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadJobDao {
    @Query("SELECT * FROM download_jobs ORDER BY id DESC")
    fun getAllJobsFlow(): Flow<List<DownloadJobEntity>>

    @Query("SELECT * FROM download_jobs WHERE is_active = 1")
    suspend fun getActiveJobs(): List<DownloadJobEntity>

    @Query("SELECT * FROM download_jobs WHERE id = :id")
    suspend fun getJobById(id: Long): DownloadJobEntity?

    @Query("SELECT * FROM download_jobs WHERE id = :id")
    fun getJobByIdFlow(id: Long): Flow<DownloadJobEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertJob(job: DownloadJobEntity): Long

    @Update
    suspend fun updateJob(job: DownloadJobEntity)

    @Query("UPDATE download_jobs SET is_active = :isActive WHERE id = :id")
    suspend fun updateJobActiveStatus(id: Long, isActive: Boolean)

    @Delete
    suspend fun deleteJob(job: DownloadJobEntity)
}
