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

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val activeJobs = repository.getActiveJobs()
        if (activeJobs.isEmpty()) {
            return@withContext Result.success()
        }

        createNotificationChannel()
        setForeground(createForegroundInfo("미디어 동기화 준비 중..."))

        val connectivityManager =
            appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val activeNetwork = connectivityManager.activeNetwork
        val networkCaps = connectivityManager.getNetworkCapabilities(activeNetwork)
        val isWifi = networkCaps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        val isCellular = networkCaps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true

        for (job in activeJobs) {
            if (isStopped) break

            if (job.wifiOnly && !isWifi) {
                continue
            }

            processJob(job, isCellular)
        }

        Result.success()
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

        while (queue.isNotEmpty() && !isStopped) {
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
                if (isStopped) break

                if (res.isDirectory) {
                    queue.add(res.path)
                } else {
                    if (!isSupportedMediaFile(res.name)) continue
                    if (repository.isFileAlreadyDownloaded(res.path)) continue

                    // [안전장치 1] 기기 저장공간 안전 마진 검증 (저장소 부족 시 다운로드 즉시 중단)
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

                    // [안전장치 2] 일일 최대 다운로드 개수 초과 방지
                    if (job.dailyMaxCount > 0 && currentDownloadedCount >= job.dailyMaxCount) {
                        repository.insertLog(job.id, job.title, "INFO", "", "일일 최대 다운로드 개수(${job.dailyMaxCount}개) 도달")
                        return
                    }

                    // [안전장치 3] 모바일 데이터 사용량 초과 방지
                    if (isCellular && (currentMobileBytes + res.contentLength > maxMobileBytes)) {
                        repository.insertLog(job.id, job.title, "WARNING", "", "일일 모바일 데이터 한도 초과로 중단")
                        return
                    }

                    val success = if (job.saveToMediaStore) {
                        downloadToMediaStore(server.baseUrl, server.username, password, res, job)
                    } else {
                        downloadToSaf(server.baseUrl, server.username, password, res, localDir!!, job)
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
                    } else {
                        repository.insertLog(job.id, job.title, "ERROR", res.name, "다운로드 실패")
                    }
                }
            }
        }
    }

    private suspend fun downloadToMediaStore(
        baseUrl: String,
        user: String,
        pass: String,
        res: WebDavResource,
        job: DownloadJobEntity
    ): Boolean {
        return try {
            setForeground(createForegroundInfo("구글포토 동기화 폴더로 다운로드: ${res.name}"))
            val (response, inputStream) = webDavClient.openDownloadStream(baseUrl, res.path, user, pass)
            response.use {
                inputStream.use { stream ->
                    val savedUri = mediaStoreHelper.saveMediaStream(
                        fileName = res.name,
                        subFolder = job.mediaStoreSubfolder.ifBlank { "y2sync" },
                        inputStream = stream
                    ) ?: return false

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

    private suspend fun downloadToSaf(
        baseUrl: String,
        user: String,
        pass: String,
        res: WebDavResource,
        localDir: DocumentFile,
        job: DownloadJobEntity
    ): Boolean {
        return try {
            setForeground(createForegroundInfo("로컬 다운로드 중: ${res.name}"))
            val tempName = "${res.name}.tmp_${System.currentTimeMillis()}"
            val tempFile = localDir.createFile("application/octet-stream", tempName) ?: return false

            val (response, inputStream) = webDavClient.openDownloadStream(baseUrl, res.path, user, pass)
            response.use {
                inputStream.use { input ->
                    val outputStream: OutputStream? = appContext.contentResolver.openOutputStream(tempFile.uri)
                    if (outputStream == null) {
                        tempFile.delete()
                        return false
                    }
                    outputStream.use { output ->
                        input.copyTo(output)
                    }
                }
            }

            tempFile.renameTo(res.name)

            val expireAt = if (job.autoDeleteHours > 0) {
                System.currentTimeMillis() + (job.autoDeleteHours.toLong() * 3600 * 1000)
            } else {
                0L
            }

            repository.insertDownloadedFile(
                DownloadedFileEntity(
                    jobId = job.id,
                    remotePath = res.path,
                    localFileUri = tempFile.uri.toString(),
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
