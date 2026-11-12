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
        val serverId = if (server.id > 0) {
            serverDao.updateServer(server)
            server.id
        } else {
            serverDao.insertServer(server)
        }
        securityStorage.saveServerPassword(serverId, password)
        return serverId
    }

    suspend fun deleteServer(server: WebDavServerEntity) {
        securityStorage.removeServerPassword(server.id)
        securityStorage.removeSftpHostKey(server.id)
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

    suspend fun isFileAlreadyDownloaded(jobId: Long, remotePath: String): Boolean =
        fileDao.isFileAlreadyDownloaded(jobId, remotePath)

    suspend fun insertDownloadedFile(file: DownloadedFileEntity): Long =
        fileDao.insertFile(file)

    suspend fun getExpiredFiles(currentTime: Long, limit: Int = 100): List<DownloadedFileEntity> =
        fileDao.getExpiredFiles(currentTime, limit)

    fun getPendingDeletionCountFlow(jobId: Long, currentTime: Long): Flow<Int> =
        fileDao.getPendingDeletionCountFlow(jobId, currentTime)

    suspend fun markFileAsDeleted(id: Long) = fileDao.markAsDeleted(id)

    // Download Tasks (이어받기 체크포인트 관리)
    suspend fun getTaskByRemotePath(jobId: Long, remotePath: String): DownloadTaskEntity? =
        taskDao.getTaskByRemotePath(jobId, remotePath)

    suspend fun getUnfinishedTasksByJob(jobId: Long): List<DownloadTaskEntity> =
        taskDao.getUnfinishedTasksByJob(jobId)

    fun getPendingTaskCountFlow(jobId: Long): Flow<Int> =
        taskDao.getPendingTaskCountFlow(jobId)

    fun getActiveDownloadingTaskForJobFlow(jobId: Long): Flow<DownloadTaskEntity?> =
        taskDao.getActiveDownloadingTaskForJobFlow(jobId)

    fun getTasksByJobFlow(jobId: Long): Flow<List<DownloadTaskEntity>> =
        taskDao.getTasksByJobFlow(jobId)

    fun getCompletedFileCountFlow(jobId: Long): Flow<Int> =
        fileDao.getCompletedFileCountFlow(jobId)

    fun getLogsByJobFlow(jobId: Long, limit: Int = 100): Flow<List<SyncLogEntity>> =
        syncLogDao.getLogsByJobFlow(jobId, limit)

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

    suspend fun deleteTaskByRemotePath(jobId: Long, remotePath: String) =
        taskDao.deleteTaskByRemotePath(jobId, remotePath)

    suspend fun deleteTasksByJob(jobId: Long) = taskDao.deleteTasksByJob(jobId)

    suspend fun deleteAllUnfinishedTasks() = taskDao.deleteAllUnfinishedTasks()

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

    suspend fun incrementTodayStats(jobId: Long, wifiCount: Int, cellularCount: Int, cellularBytes: Long) {
        // 조회 후 삽입/갱신 패턴은 동시 실행 시 집계가 유실될 수 있어 단일 UPSERT로 원자적으로 처리
        statsDao.upsertIncrement(jobId, getTodayDateString(), wifiCount, cellularCount, cellularBytes)
    }

    suspend fun addExtraDownloadLimit(jobId: Long, extraCount: Int) {
        statsDao.addExtraDownloadCount(jobId, getTodayDateString(), extraCount)
    }

    // Sync Logs
    fun getRecentLogsFlow(limit: Int = 200): Flow<List<SyncLogEntity>> =
        syncLogDao.getRecentLogsFlow(limit)

    fun getLogsByTypeFlow(logType: String, limit: Int = 200): Flow<List<SyncLogEntity>> =
        syncLogDao.getLogsByTypeFlow(logType, limit)

    fun getTotalLogCountFlow(): Flow<Int> = syncLogDao.getTotalLogCountFlow()

    companion object {
        const val MAX_LOG_RETENTION_COUNT = 5000
    }

    suspend fun insertLog(
        jobId: Long,
        jobTitle: String,
        logType: String,
        fileName: String,
        message: String,
        remotePath: String = ""
    ): Long {
        val insertedId = syncLogDao.insertLog(
            SyncLogEntity(
                jobId = jobId,
                jobTitle = jobTitle,
                logType = logType,
                fileName = fileName,
                remotePath = remotePath,
                message = message
            )
        )
        // 5000건 초과 시 가장 오래된 로그 자동 롤링 정리 (DB 무한 비대화 방지)
        try {
            val total = syncLogDao.getTotalLogCount()
            if (total > MAX_LOG_RETENTION_COUNT + 100) {
                syncLogDao.pruneOldLogs(MAX_LOG_RETENTION_COUNT)
            }
        } catch (_: Exception) {}
        return insertedId
    }

    suspend fun requestRedownload(jobId: Long, remotePath: String, fileName: String) {
        // 1. 이미 다운로드된 기록에서 삭제하여 스캔/다운로드 방어 해제
        fileDao.deleteDownloadedFileByRemotePath(jobId, remotePath)
        // 2. 대기 큐에 재등록
        val task = taskDao.getTaskByRemotePath(jobId, remotePath)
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
