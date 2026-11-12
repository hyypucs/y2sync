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
import com.hyypucs.y2sync.data.model.DownloadedFileEntity
import com.hyypucs.y2sync.data.network.WebDavClient
import com.hyypucs.y2sync.data.network.WebDavResource
import com.hyypucs.y2sync.data.repository.SyncRepository
import com.hyypucs.y2sync.data.storage.StorageSafetyManager
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream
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

        val isWifi = isCurrentWifiConnected()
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
            // Wi-Fi 연결 끊김으로 중단된 경우 WorkManager에 재시도(Retry)를 요청하여 Wi-Fi 복구 시 자동 재개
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

                    val success = if (job.saveToMediaStore) {
                        downloadToMediaStoreWithResume(server.baseUrl, server.username, password, res, job)
                    } else {
                        downloadToSafWithResume(server.baseUrl, server.username, password, res, localDir!!, job)
                    }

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

    private suspend fun downloadToMediaStoreWithResume(
        baseUrl: String,
        user: String,
        pass: String,
        res: WebDavResource,
        job: DownloadJobEntity
    ): Boolean {
        return try {
            setForeground(createForegroundInfo("구글포토 폴더 다운로드 중: ${res.name}"))
            val (response, inputStream) = webDavClient.openDownloadStream(baseUrl, res.path, user, pass, 0L)
            response.use {
                inputStream.use { stream ->
                    val (savedUri, copiedBytes) = mediaStoreHelper.saveMediaStream(
                        fileName = res.name,
                        subFolder = job.mediaStoreSubfolder.ifBlank { "y2sync" },
                        inputStream = stream,
                        append = false,
                        onProgress = { currentCopied ->
                            if (job.wifiOnly && !isCurrentWifiConnected()) {
                                wifiDisconnected = true
                                false // 스트림 중단
                            } else {
                                !isStopped
                            }
                        }
                    )

                    if (wifiDisconnected) {
                        return false
                    }

                    if (savedUri == null || (res.contentLength > 0 && copiedBytes < res.contentLength)) {
                        return false
                    }

                    val expireAt = if (job.autoDeleteHours > 0) {
                        System.currentTimeMillis() + (job.autoDeleteHours.toLong() * 3600 * 1000)
                    } else {
                        0L
                    }

                    repository.insertDownloadedFile(
                        DownloadedFileEntity(
                            jobId = job.id,
                            remotePath = res.path,
                            localFileUri = savedUri.toString(),
                            fileName = res.name,
                            fileSize = res.contentLength,
                            isMediaStore = true,
                            downloadedAt = System.currentTimeMillis(),
                            expireAt = expireAt,
                            isDeleted = false
                        )
                    )
                    true
                }
            }
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun downloadToSafWithResume(
        baseUrl: String,
        user: String,
        pass: String,
        res: WebDavResource,
        localDir: DocumentFile,
        job: DownloadJobEntity
    ): Boolean {
        return try {
            setForeground(createForegroundInfo("로컬 다운로드 중: ${res.name}"))
            val partName = "${res.name}.part"
            var partFile = localDir.findFile(partName)
            var existingLength = partFile?.length() ?: 0L

            if (partFile == null) {
                partFile = localDir.createFile("application/octet-stream", partName) ?: return false
                existingLength = 0L
            }

            val (response, inputStream) = webDavClient.openDownloadStream(
                baseUrl = baseUrl,
                remotePath = res.path,
                username = user,
                password = pass,
                bytesDownloaded = existingLength
            )

            response.use {
                inputStream.use { input ->
                    val outputStream = appContext.contentResolver.openOutputStream(
                        partFile.uri,
                        if (existingLength > 0L) "wa" else "w"
                    ) ?: return false

                    outputStream.use { output ->
                        val buffer = ByteArray(8192)
                        var bytesRead: Int
                        while (input.read(buffer).also { bytesRead = it } != -1) {
                            if (job.wifiOnly && !isCurrentWifiConnected()) {
                                wifiDisconnected = true
                                output.flush()
                                return false
                            }
                            if (isStopped) {
                                output.flush()
                                return false
                            }
                            output.write(buffer, 0, bytesRead)
                        }
                        output.flush()
                    }
                }
            }

            partFile.renameTo(res.name)

            val expireAt = if (job.autoDeleteHours > 0) {
                System.currentTimeMillis() + (job.autoDeleteHours.toLong() * 3600 * 1000)
            } else {
                0L
            }

            repository.insertDownloadedFile(
                DownloadedFileEntity(
                    jobId = job.id,
                    remotePath = res.path,
                    localFileUri = partFile.uri.toString(),
                    fileName = res.name,
                    fileSize = res.contentLength,
                    isMediaStore = false,
                    downloadedAt = System.currentTimeMillis(),
                    expireAt = expireAt,
                    isDeleted = false
                )
            )
            true
        } catch (_: Exception) {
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
