package com.hyypucs.y2sync.data.repository

import com.hyypucs.y2sync.data.dao.DailyJobStatsDao
import com.hyypucs.y2sync.data.dao.DownloadJobDao
import com.hyypucs.y2sync.data.dao.DownloadTaskDao
import com.hyypucs.y2sync.data.dao.DownloadedFileDao
import com.hyypucs.y2sync.data.dao.SyncLogDao
import com.hyypucs.y2sync.data.dao.TodayTotalStats
import com.hyypucs.y2sync.data.dao.WebDavServerDao
import com.hyypucs.y2sync.data.model.DailyJobStatsEntity
import com.hyypucs.y2sync.data.model.DownloadJobEntity
import com.hyypucs.y2sync.data.model.DownloadTaskEntity
import com.hyypucs.y2sync.data.model.DownloadedFileEntity
import com.hyypucs.y2sync.data.model.SyncLogEntity
import com.hyypucs.y2sync.data.model.WebDavServerEntity
import com.hyypucs.y2sync.data.security.SecurityStorage
import kotlinx.coroutines.flow.Flow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SyncRepository @Inject constructor(
    private val serverDao: WebDavServerDao,
    private val jobDao: DownloadJobDao,
    private val fileDao: DownloadedFileDao,
    private val statsDao: DailyJobStatsDao,
    private val syncLogDao: SyncLogDao,
    private val taskDao: DownloadTaskDao,
    private val securityStorage: SecurityStorage
) {
    // Servers
    fun getAllServersFlow(): Flow<List<WebDavServerEntity>> = serverDao.getAllServersFlow()

    suspend fun getServerById(id: Long): WebDavServerEntity? = serverDao.getServerById(id)

    suspend fun saveServer(server: WebDavServerEntity, password: String): Long {
        val serverId = serverDao.insertServer(server)
        securityStorage.saveServerPassword(serverId, password)
        return serverId
    }

    suspend fun deleteServer(server: WebDavServerEntity) {
        securityStorage.removeServerPassword(server.id)
        serverDao.deleteServer(server)
    }

    fun getServerPassword(serverId: Long): String? = securityStorage.getServerPassword(serverId)

    // Jobs
    fun getAllJobsFlow(): Flow<List<DownloadJobEntity>> = jobDao.getAllJobsFlow()

    suspend fun getActiveJobs(): List<DownloadJobEntity> = jobDao.getActiveJobs()

    suspend fun getJobById(id: Long): DownloadJobEntity? = jobDao.getJobById(id)

    fun getJobByIdFlow(id: Long): Flow<DownloadJobEntity?> = jobDao.getJobByIdFlow(id)

    suspend fun saveJob(job: DownloadJobEntity): Long = jobDao.insertJob(job)

    suspend fun updateJob(job: DownloadJobEntity) = jobDao.updateJob(job)

    suspend fun updateJobActiveStatus(id: Long, isActive: Boolean) =
        jobDao.updateJobActiveStatus(id, isActive)

    suspend fun deleteJob(job: DownloadJobEntity) = jobDao.deleteJob(job)

    // Files
    fun getFilesByJobFlow(jobId: Long): Flow<List<DownloadedFileEntity>> =
        fileDao.getFilesByJobFlow(jobId)

    suspend fun isFileAlreadyDownloaded(remotePath: String): Boolean =
        fileDao.isFileAlreadyDownloaded(remotePath)

    suspend fun insertDownloadedFile(file: DownloadedFileEntity): Long =
        fileDao.insertFile(file)

    suspend fun getExpiredFiles(currentTime: Long, limit: Int = 100): List<DownloadedFileEntity> =
        fileDao.getExpiredFiles(currentTime, limit)

    fun getPendingDeletionCountFlow(jobId: Long, currentTime: Long): Flow<Int> =
        fileDao.getPendingDeletionCountFlow(jobId, currentTime)

    suspend fun markFileAsDeleted(id: Long) = fileDao.markAsDeleted(id)

    // Download Tasks (이어받기 체크포인트 관리)
    suspend fun getTaskByRemotePath(remotePath: String): DownloadTaskEntity? =
        taskDao.getTaskByRemotePath(remotePath)

    suspend fun getUnfinishedTasksByJob(jobId: Long): List<DownloadTaskEntity> =
        taskDao.getUnfinishedTasksByJob(jobId)

    fun getPendingTaskCountFlow(jobId: Long): Flow<Int> =
        taskDao.getPendingTaskCountFlow(jobId)

    suspend fun getAllUnfinishedTasks(): List<DownloadTaskEntity> =
        taskDao.getAllUnfinishedTasks()

    fun getActiveDownloadingTasksFlow(): Flow<List<DownloadTaskEntity>> =
        taskDao.getActiveDownloadingTasksFlow()

    suspend fun saveOrUpdateTask(task: DownloadTaskEntity): Long =
        taskDao.insertOrUpdateTask(task)

    suspend fun updateTaskProgress(id: Long, downloadedBytes: Long, status: String) =
        taskDao.updateProgress(id, downloadedBytes, status)

    suspend fun markAllDownloadingAsPaused() =
        taskDao.markAllDownloadingAsPaused()

    suspend fun deleteTask(id: Long) = taskDao.deleteTask(id)

    // Daily Stats
    private fun getTodayDateString(): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
        return sdf.format(Date())
    }

    suspend fun getTodayStats(jobId: Long): DailyJobStatsEntity {
        val date = getTodayDateString()
        return statsDao.getStats(jobId, date) ?: DailyJobStatsEntity(jobId = jobId, date = date)
    }

    fun getTodayStatsFlow(jobId: Long): Flow<DailyJobStatsEntity?> {
        return statsDao.getStatsFlow(jobId, getTodayDateString())
    }

    fun getTodayTotalStatsFlow(): Flow<TodayTotalStats?> {
        return statsDao.getTodayTotalStatsFlow(getTodayDateString())
    }

    suspend fun incrementTodayStats(jobId: Long, count: Int, bytes: Long) {
        val date = getTodayDateString()
        val current = statsDao.getStats(jobId, date)
        if (current == null) {
            statsDao.insertOrUpdate(
                DailyJobStatsEntity(
                    jobId = jobId,
                    date = date,
                    downloadCount = count,
                    mobileBytesUsed = bytes
                )
            )
        } else {
            statsDao.incrementStats(jobId, date, count, bytes)
        }
    }

    // Sync Logs
    fun getRecentLogsFlow(limit: Int = 200): Flow<List<SyncLogEntity>> =
        syncLogDao.getRecentLogsFlow(limit)

    fun getLogsByTypeFlow(logType: String, limit: Int = 200): Flow<List<SyncLogEntity>> =
        syncLogDao.getLogsByTypeFlow(logType, limit)

    fun getTotalLogCountFlow(): Flow<Int> = syncLogDao.getTotalLogCountFlow()

    suspend fun insertLog(
        jobId: Long,
        jobTitle: String,
        logType: String,
        fileName: String,
        message: String,
        remotePath: String = ""
    ): Long {
        return syncLogDao.insertLog(
            SyncLogEntity(
                jobId = jobId,
                jobTitle = jobTitle,
                logType = logType,
                fileName = fileName,
                remotePath = remotePath,
                message = message
            )
        )
    }

    suspend fun requestRedownload(jobId: Long, remotePath: String, fileName: String) {
        // 1. 이미 다운로드된 기록에서 삭제하여 스캔/다운로드 방어 해제
        fileDao.deleteDownloadedFileByRemotePath(remotePath)
        // 2. 대기 큐에 재등록
        val task = taskDao.getTaskByRemotePath(remotePath)
        if (task != null) {
            taskDao.updateProgress(task.id, 0L, "PENDING")
        } else {
            taskDao.insertOrUpdateTask(
                DownloadTaskEntity(
                    jobId = jobId,
                    remotePath = remotePath,
                    fileName = fileName,
                    totalBytes = 0L,
                    status = "PENDING"
                )
            )
        }
    }

    suspend fun clearAllLogs() = syncLogDao.clearAllLogs()

    suspend fun deleteOldestLogs(count: Int) = syncLogDao.deleteOldestLogs(count)
}
