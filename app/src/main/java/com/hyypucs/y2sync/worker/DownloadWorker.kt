package com.hyypucs.y2sync.worker

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.documentfile.provider.DocumentFile
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.hyypucs.y2sync.data.mediastore.MediaStoreHelper
import com.hyypucs.y2sync.data.model.DownloadJobEntity
import com.hyypucs.y2sync.data.model.DownloadTaskEntity
import com.hyypucs.y2sync.data.model.DownloadedFileEntity
import com.hyypucs.y2sync.data.network.WebDavClient
import com.hyypucs.y2sync.data.network.WebDavResource
import com.hyypucs.y2sync.data.repository.SyncRepository
import com.hyypucs.y2sync.data.storage.StorageSafetyManager
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.OutputStream
import java.util.ArrayDeque

@HiltWorker
class DownloadWorker @AssistedInject constructor(
    @Assisted private val appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val repository: SyncRepository,
    private val webDavClient: WebDavClient,
    private val mediaStoreHelper: MediaStoreHelper,
    private val storageSafetyManager: StorageSafetyManager
) : CoroutineWorker(appContext, workerParams) {

    companion object {
        const val CHANNEL_ID = "y2sync_download_channel"
        const val NOTIFICATION_ID = 1001

        private val SUPPORTED_EXTENSIONS = setOf(
            "jpg", "jpeg", "png", "gif", "webp", "heic",
            "mp4", "mkv", "mov", "avi", "webm"
        )
    }

    private var wifiDisconnected = false

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val activeJobs = repository.getActiveJobs()
        if (activeJobs.isEmpty()) {
            return@withContext Result.success()
        }

        createNotificationChannel()
        setForeground(createForegroundInfo("미디어 동기화 준비 중..."))

        // 이전 비정상 종료(강제 종료)로 인해 DOWNLOADING 상태로 남아있던 작업들을 PAUSED로 복구
        repository.markAllDownloadingAsPaused()

        val isCellular = isCurrentCellularConnected()

        for (job in activeJobs) {
            if (isStopped || wifiDisconnected) break

            if (job.wifiOnly && !isCurrentWifiConnected()) {
                repository.insertLog(job.id, job.title, "WARNING", "", "Wi-Fi 미연결 상태로 다운로드 대기")
                continue
            }

            processJob(job, isCellular)
        }

        if (wifiDisconnected) {
            Result.retry()
        } else {
            Result.success()
        }
    }

    private fun isCurrentWifiConnected(): Boolean {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    private fun isCurrentCellularConnected(): Boolean {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
    }

    private suspend fun processJob(job: DownloadJobEntity, isCellular: Boolean) {
        val server = repository.getServerById(job.serverId) ?: return
        val password = repository.getServerPassword(job.serverId) ?: return

        var localDir: DocumentFile? = null
        if (!job.saveToMediaStore) {
            localDir = DocumentFile.fromTreeUri(appContext, Uri.parse(job.localTreeUri))
            if (localDir == null || !localDir.canWrite()) {
                repository.insertLog(job.id, job.title, "ERROR", "", "로컬 저장소 접근 권한 오류")
                return
            }
        }

        val todayStats = repository.getTodayStats(job.id)
        var currentDownloadedCount = todayStats.downloadCount
        var currentMobileBytes = todayStats.mobileBytesUsed
        val maxMobileBytes = if (job.dailyMaxMobileMb > 0) job.dailyMaxMobileMb * 1024 * 1024 else Long.MAX_VALUE

        // 1. 강제 종료 등으로 중단되었던 미완료 작업(Unfinished Tasks)부터 최우선 복구하여 이어서 다운로드
        val unfinishedTasks = repository.getUnfinishedTasksByJob(job.id)
        for (task in unfinishedTasks) {
            if (isStopped || wifiDisconnected) break

            val res = WebDavResource(
                name = task.fileName,
                path = task.remotePath,
                isDirectory = false,
                contentLength = task.totalBytes,
                lastModified = null
            )
            downloadFileWithTaskResume(server.baseUrl, server.username, password, res, localDir, job, task)
        }

        // 2. 신규 파일 원격 탐색 (BFS)
        val queue = ArrayDeque<String>()
        queue.add(job.remotePath)

        while (queue.isNotEmpty() && !isStopped && !wifiDisconnected) {
            val currentPath = queue.poll() ?: break
            val listResult = webDavClient.listResources(
                baseUrl = server.baseUrl,
                remotePath = currentPath,
                username = server.username,
                password = password
            )

            if (listResult.isFailure) continue
            val resources = listResult.getOrNull().orEmpty()

            for (res in resources) {
                if (isStopped || wifiDisconnected) break

                if (job.wifiOnly && !isCurrentWifiConnected()) {
                    wifiDisconnected = true
                    repository.insertLog(job.id, job.title, "WARNING", res.name, "다운로드 중 Wi-Fi 끊김 감지 -> 중지 후 Wi-Fi 재연결 대기")
                    break
                }

                if (res.isDirectory) {
                    queue.add(res.path)
                } else {
                    if (!isSupportedMediaFile(res.name)) continue
                    if (repository.isFileAlreadyDownloaded(res.path)) continue

                    if (!storageSafetyManager.hasSafeStorageMargin(res.contentLength, job.minFreeStorageMb)) {
                        notifyStorageLow(job.title, storageSafetyManager.getAvailableStorageMb(), job.minFreeStorageMb)
                        repository.insertLog(
                            job.id,
                            job.title,
                            "WARNING",
                            res.name,
                            "기기 잔여 공간(${storageSafetyManager.getAvailableStorageMb()}MB) 부족으로 다운로드 일시 중단"
                        )
                        return
                    }

                    if (job.dailyMaxCount > 0 && currentDownloadedCount >= job.dailyMaxCount) {
                        repository.insertLog(job.id, job.title, "INFO", "", "일일 최대 다운로드 개수(${job.dailyMaxCount}개) 도달")
                        return
                    }

                    if (isCellular && (currentMobileBytes + res.contentLength > maxMobileBytes)) {
                        repository.insertLog(job.id, job.title, "WARNING", "", "일일 모바일 데이터 한도 초과로 중단")
                        return
                    }

                    var existingTask = repository.getTaskByRemotePath(res.path)
                    if (existingTask == null) {
                        val taskId = repository.saveOrUpdateTask(
                            DownloadTaskEntity(
                                jobId = job.id,
                                remotePath = res.path,
                                fileName = res.name,
                                totalBytes = res.contentLength,
                                status = "PENDING"
                            )
                        )
                        existingTask = repository.getTaskByRemotePath(res.path)
                    }

                    if (existingTask != null) {
                        val success = downloadFileWithTaskResume(
                            server.baseUrl,
                            server.username,
                            password,
                            res,
                            localDir,
                            job,
                            existingTask
                        )
                        if (success) {
                            currentDownloadedCount++
                            val bytesUsed = if (isCellular) res.contentLength else 0L
                            currentMobileBytes += bytesUsed
                            repository.incrementTodayStats(job.id, 1, bytesUsed)
                            val sizeMb = String.format("%.2f", res.contentLength / (1024.0 * 1024.0))
                            repository.insertLog(
                                job.id,
                                job.title,
                                "DOWNLOAD",
                                res.name,
                                "다운로드 완료 ($sizeMb MB) -> ${if (job.saveToMediaStore) "구글포토 미디어스토어" else "로컬 폴더"}"
                            )
                        }
                    }
                }
            }
        }
    }

    private suspend fun downloadFileWithTaskResume(
        baseUrl: String,
        user: String,
        pass: String,
        res: WebDavResource,
        localDir: DocumentFile?,
        job: DownloadJobEntity,
        task: DownloadTaskEntity
    ): Boolean {
        return try {
            setForeground(createForegroundInfo("다운로드 중 (${task.downloadedBytes * 100 / maxOf(1L, task.totalBytes)}%): ${res.name}"))
            val cacheDir = File(appContext.filesDir, "sync_temp")
            if (!cacheDir.exists()) cacheDir.mkdirs()
            val tempFile = File(cacheDir, "${task.id}_${res.name}.part")

            val currentDownloaded = if (tempFile.exists()) tempFile.length() else 0L
            repository.updateTaskProgress(task.id, currentDownloaded, "DOWNLOADING")

            val (response, inputStream) = webDavClient.openDownloadStream(
                baseUrl = baseUrl,
                remotePath = res.path,
                username = user,
                password = pass,
                bytesDownloaded = currentDownloaded
            )

            var finished = false
            response.use {
                inputStream.use { input ->
                    val output = FileOutputStream(tempFile, currentDownloaded > 0L)
                    output.use { out ->
                        val buffer = ByteArray(8192)
                        var bytesRead: Int
                        var writtenSinceUpdate = 0L

                        while (input.read(buffer).also { bytesRead = it } != -1) {
                            if (job.wifiOnly && !isCurrentWifiConnected()) {
                                wifiDisconnected = true
                                repository.updateTaskProgress(task.id, tempFile.length(), "PAUSED")
                                out.flush()
                                return false
                            }
                            if (isStopped) {
                                repository.updateTaskProgress(task.id, tempFile.length(), "PAUSED")
                                out.flush()
                                return false
                            }

                            out.write(buffer, 0, bytesRead)
                            writtenSinceUpdate += bytesRead

                            // 128KB마다 DB에 진행 상태 체크포인트 저장 (강제 종료 대비)
                            if (writtenSinceUpdate >= 128 * 1024) {
                                repository.updateTaskProgress(task.id, tempFile.length(), "DOWNLOADING")
                                writtenSinceUpdate = 0L
                            }
                        }
                        out.flush()
                        finished = true
                    }
                }
            }

            if (!finished) {
                repository.updateTaskProgress(task.id, tempFile.length(), "PAUSED")
                return false
            }

            // 다운로드 완료 시 최종 목적지(MediaStore 또는 SAF)로 이전
            val finalUriString = if (job.saveToMediaStore) {
                FileInputStream(tempFile).use { fis ->
                    val (savedUri, _) = mediaStoreHelper.saveMediaStream(
                        fileName = res.name,
                        subFolder = job.mediaStoreSubfolder.ifBlank { "y2sync" },
                        inputStream = fis
                    )
                    savedUri?.toString()
                }
            } else {
                localDir?.let { dir ->
                    val finalFile = dir.createFile("application/octet-stream", res.name)
                    finalFile?.let { ff ->
                        appContext.contentResolver.openOutputStream(ff.uri)?.use { fos ->
                            FileInputStream(tempFile).use { fis -> fis.copyTo(fos) }
                        }
                        ff.uri.toString()
                    }
                }
            } ?: return false

            tempFile.delete()
            repository.deleteTask(task.id)

            val expireAt = if (job.autoDeleteHours > 0) {
                System.currentTimeMillis() + (job.autoDeleteHours.toLong() * 3600 * 1000)
            } else {
                0L
            }

            repository.insertDownloadedFile(
                DownloadedFileEntity(
                    jobId = job.id,
                    remotePath = res.path,
                    localFileUri = finalUriString,
                    fileName = res.name,
                    fileSize = res.contentLength,
                    isMediaStore = job.saveToMediaStore,
                    downloadedAt = System.currentTimeMillis(),
                    expireAt = expireAt,
                    isDeleted = false
                )
            )
            true
        } catch (_: Exception) {
            repository.updateTaskProgress(task.id, task.downloadedBytes, "PAUSED")
            false
        }
    }

    private fun isSupportedMediaFile(fileName: String): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return SUPPORTED_EXTENSIONS.contains(ext)
    }

    private fun notifyStorageLow(jobTitle: String, currentFreeMb: Long, requiredMarginMb: Long) {
        val manager = appContext.getSystemService(NotificationManager::class.java)
        val notif = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setContentTitle("y2sync: 저장공간 부족으로 다운로드 일시 중단")
            .setContentText("[$jobTitle] 남은 공간: ${currentFreeMb}MB (최소 유지 기준: ${requiredMarginMb}MB)")
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setAutoCancel(true)
            .build()
        manager?.notify(1002, notif)
    }

    private fun createForegroundInfo(content: String): ForegroundInfo {
        val notification: Notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setContentTitle("y2sync 미디어 다운로더")
            .setContentText(content)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "WebDAV Download Service",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = appContext.getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }
}
