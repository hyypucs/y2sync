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
import android.webkit.MimeTypeMap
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
import com.hyypucs.y2sync.data.model.WebDavServerEntity
import com.hyypucs.y2sync.data.network.RangeNotSupportedException
import com.hyypucs.y2sync.data.network.RemoteStorageManager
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
import java.util.ArrayDeque

@HiltWorker
class DownloadWorker @AssistedInject constructor(
    @Assisted private val appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val repository: SyncRepository,
    private val remoteStorageManager: RemoteStorageManager,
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

        repository.markAllDownloadingAsPaused()

        for (job in activeJobs) {
            if (isStopped || wifiDisconnected) break

            if (job.wifiOnly && !isCurrentWifiConnected()) {
                repository.insertLog(job.id, job.title, "WARNING", "", "Wi-Fi 미연결 상태로 다운로드 대기")
                continue
            }

            processJob(job)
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

    private suspend fun processJob(job: DownloadJobEntity) {
        val server = repository.getServerById(job.serverId)
        if (server == null) {
            repository.insertLog(job.id, job.title, "ERROR", "", "서버 접속 정보(ID: ${job.serverId})가 존재하지 않아 중단합니다.")
            return
        }

        val password = repository.getServerPassword(job.serverId)
        if (password == null) {
            repository.insertLog(
                job.id,
                job.title,
                "ERROR",
                "",
                "서버(${server.protocol}://${server.baseUrl})의 인증 비밀번호가 저장되어 있지 않아 이어받기 및 다운로드를 진행할 수 없습니다."
            )
            return
        }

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

        val unfinishedTasks = repository.getUnfinishedTasksByJob(job.id)
        for (task in unfinishedTasks) {
            if (isStopped || wifiDisconnected) break

            // 이어받기 태스크에도 신규 다운로드와 동일한 한도·안전 검사를 적용한다 (누락 시 한도 우회)
            val remainingBytes = (task.totalBytes - task.downloadedBytes).coerceAtLeast(0L)
            if (!storageSafetyManager.hasSafeStorageMargin(remainingBytes, job.minFreeStorageMb)) {
                notifyStorageLow(job.title, storageSafetyManager.getAvailableStorageMb(), job.minFreeStorageMb)
                repository.insertLog(
                    job.id,
                    job.title,
                    "WARNING",
                    task.fileName,
                    "기기 잔여 공간(${storageSafetyManager.getAvailableStorageMb()}MB) 부족으로 다운로드 일시 중단"
                )
                return
            }
            if (job.dailyMaxCount > 0 && currentDownloadedCount >= job.dailyMaxCount) {
                repository.insertLog(job.id, job.title, "INFO", "", "일일 최대 다운로드 개수(${job.dailyMaxCount}개) 도달")
                return
            }
            // 네트워크 종류는 실행 중 바뀔 수 있어 태스크마다 다시 평가한다
            val cellularNow = isCurrentCellularConnected()
            if (cellularNow && (currentMobileBytes + remainingBytes > maxMobileBytes)) {
                repository.insertLog(job.id, job.title, "WARNING", "", "일일 모바일 데이터 한도 초과로 중단")
                return
            }

            val res = WebDavResource(
                name = task.fileName,
                path = task.remotePath,
                isDirectory = false,
                contentLength = task.totalBytes,
                lastModified = null
            )
            val outcome = downloadFileWithTaskResume(server, password, res, localDir, job, task)
            if (outcome.success) {
                currentDownloadedCount++
                val bytesUsed = if (cellularNow) outcome.transferredBytes else 0L
                currentMobileBytes += bytesUsed
                repository.incrementTodayStats(job.id, 1, bytesUsed)
                val sizeMb = String.format("%.2f", res.contentLength / (1024.0 * 1024.0))
                repository.insertLog(
                    job.id,
                    job.title,
                    "DOWNLOAD",
                    res.name,
                    "이어받기 완료 ($sizeMb MB) [${server.protocol}] -> ${if (job.saveToMediaStore) "구글포토 미디어스토어" else "로컬 폴더"}",
                    remotePath = res.path
                )
            }
        }

        // 1단계: 원격 디렉토리 트리 선행 탐색 (Full Scan) & 대기 큐(DownloadTask) DB 일괄 등록
        setForeground(createForegroundInfo("원격 파일 목록 스캔 중 [${server.protocol}]: ${job.remotePath}"))
        val queue = ArrayDeque<String>()
        queue.add(job.remotePath)
        var scannedFilesCount = 0

        while (queue.isNotEmpty() && !isStopped && !wifiDisconnected) {
            val currentPath = queue.poll() ?: break
            val listResult = remoteStorageManager.listResources(server, currentPath, password)

            if (listResult.isFailure) {
                repository.insertLog(
                    job.id,
                    job.title,
                    "WARNING",
                    "",
                    "디렉터리 스캔 실패로 건너뜀: $currentPath (${listResult.exceptionOrNull()?.message ?: "알 수 없는 오류"})"
                )
                continue
            }
            val resources = listResult.getOrNull().orEmpty()

            for (res in resources) {
                if (isStopped || wifiDisconnected) break

                if (res.isDirectory) {
                    queue.add(res.path)
                } else {
                    if (!isSupportedMediaFile(res.name)) continue
                    if (repository.isFileAlreadyDownloaded(res.path)) continue

                    val existingTask = repository.getTaskByRemotePath(res.path)
                    if (existingTask == null) {
                        repository.saveOrUpdateTask(
                            DownloadTaskEntity(
                                jobId = job.id,
                                remotePath = res.path,
                                fileName = res.name,
                                totalBytes = res.contentLength,
                                status = "PENDING"
                            )
                        )
                        scannedFilesCount++
                    }
                }
            }
        }

        if (scannedFilesCount > 0) {
            repository.insertLog(job.id, job.title, "INFO", "", "원격 하위 디렉토리 스캔 완료: 신규 다운로드 대상 ${scannedFilesCount}건 큐 등록")
        }

        // 2단계: 등록된 대기 큐(DownloadTask) 순차 다운로드 파이프라인
        val pendingTasks = repository.getUnfinishedTasksByJob(job.id)
        for (task in pendingTasks) {
            if (isStopped || wifiDisconnected) break

            if (job.wifiOnly && !isCurrentWifiConnected()) {
                wifiDisconnected = true
                repository.insertLog(job.id, job.title, "WARNING", task.fileName, "다운로드 중 Wi-Fi 끊김 감지 -> 중지 후 Wi-Fi 재연결 대기")
                break
            }

            if (!storageSafetyManager.hasSafeStorageMargin(task.totalBytes, job.minFreeStorageMb)) {
                notifyStorageLow(job.title, storageSafetyManager.getAvailableStorageMb(), job.minFreeStorageMb)
                repository.insertLog(
                    job.id,
                    job.title,
                    "WARNING",
                    task.fileName,
                    "기기 잔여 공간(${storageSafetyManager.getAvailableStorageMb()}MB) 부족으로 다운로드 일시 중단"
                )
                return
            }

            if (job.dailyMaxCount > 0 && currentDownloadedCount >= job.dailyMaxCount) {
                repository.insertLog(job.id, job.title, "INFO", "", "일일 최대 다운로드 개수(${job.dailyMaxCount}개) 도달")
                return
            }

            val cellularNow = isCurrentCellularConnected()
            if (cellularNow && (currentMobileBytes + task.totalBytes > maxMobileBytes)) {
                repository.insertLog(job.id, job.title, "WARNING", "", "일일 모바일 데이터 한도 초과로 중단")
                return
            }

            val res = WebDavResource(
                name = task.fileName,
                path = task.remotePath,
                isDirectory = false,
                contentLength = task.totalBytes,
                lastModified = null
            )

            val outcome = downloadFileWithTaskResume(server, password, res, localDir, job, task)
            if (outcome.success) {
                currentDownloadedCount++
                val bytesUsed = if (cellularNow) outcome.transferredBytes else 0L
                currentMobileBytes += bytesUsed
                repository.incrementTodayStats(job.id, 1, bytesUsed)
                val sizeMb = String.format("%.2f", task.totalBytes / (1024.0 * 1024.0))
                repository.insertLog(
                    job.id,
                    job.title,
                    "DOWNLOAD",
                    task.fileName,
                    "다운로드 완료 ($sizeMb MB) [${server.protocol}] -> ${if (job.saveToMediaStore) "구글포토 미디어스토어" else "로컬 폴더"}",
                    remotePath = task.remotePath
                )
            }
        }
    }

    private data class DownloadOutcome(
        val success: Boolean,
        val transferredBytes: Long
    )

    private suspend fun downloadFileWithTaskResume(
        server: WebDavServerEntity,
        pass: String,
        res: WebDavResource,
        localDir: DocumentFile?,
        job: DownloadJobEntity,
        task: DownloadTaskEntity
    ): DownloadOutcome {
        val cacheDir = File(appContext.filesDir, "sync_temp")
        if (!cacheDir.exists()) cacheDir.mkdirs()
        // 파일명은 서버가 주는 값이라 경로 구분자가 섞이면 임시 폴더 밖으로 나갈 수 있어 제거한다
        val safeName = res.name.replace(Regex("[/\\\\]"), "_")
        val tempFile = File(cacheDir, "${task.id}_${safeName}.part")
        var transferredBytes = 0L

        return try {
            setForeground(createForegroundInfo("다운로드 중 [${server.protocol}] (${task.downloadedBytes * 100 / maxOf(1L, task.totalBytes)}%): ${res.name}"))

            var currentDownloaded = if (tempFile.exists()) tempFile.length() else 0L
            repository.updateTaskProgress(task.id, currentDownloaded, "DOWNLOADING")

            val streamResult = try {
                remoteStorageManager.openDownloadStream(
                    server = server,
                    remotePath = res.path,
                    password = pass,
                    bytesDownloaded = currentDownloaded
                )
            } catch (re: RangeNotSupportedException) {
                // 서버가 이어받기(Range/REST/Skip)를 거부하거나 지원하지 않는 경우: 임시 파일 삭제 후 0바이트부터 재시도
                repository.insertLog(
                    job.id,
                    job.title,
                    "WARNING",
                    res.name,
                    "서버에서 이어받기를 지원하지 않아 0바이트부터 새로 다운로드를 시작합니다: ${re.message}"
                )
                if (tempFile.exists()) tempFile.delete()
                currentDownloaded = 0L
                repository.updateTaskProgress(task.id, 0L, "DOWNLOADING")
                remoteStorageManager.openDownloadStream(
                    server = server,
                    remotePath = res.path,
                    password = pass,
                    bytesDownloaded = 0L
                )
            }

            // 서버가 Range를 무시하고 전체 파일(200 OK 등)을 처음부터 보낸 경우: 기존 part 파일 덮어쓰기 위해 초기화
            if (currentDownloaded > 0L && !streamResult.isPartial) {
                repository.insertLog(
                    job.id,
                    job.title,
                    "WARNING",
                    res.name,
                    "서버가 이어받기 오프셋을 지원하지 않고 전체 스트림을 반환하여 0바이트부터 덮어씁니다."
                )
                if (tempFile.exists()) tempFile.delete()
                currentDownloaded = 0L
                repository.updateTaskProgress(task.id, 0L, "DOWNLOADING")
            }

            val closeable = streamResult.closeable
            val inputStream = streamResult.inputStream

            var finished = false
            closeable.use {
                inputStream.use { input ->
                    val output = FileOutputStream(tempFile, currentDownloaded > 0L)
                    output.use { out ->
                        val buffer = ByteArray(8192)
                        var bytesRead: Int
                        var writtenSinceUpdate = 0L

                        while (input.read(buffer).also { bytesRead = it } != -1) {
                            out.write(buffer, 0, bytesRead)
                            writtenSinceUpdate += bytesRead
                            transferredBytes += bytesRead

                            // 네트워크 상태 확인은 매 8KB가 아니라 진행 갱신 주기(128KB)에 맞춰 수행
                            if (writtenSinceUpdate >= 128 * 1024) {
                                if (job.wifiOnly && !isCurrentWifiConnected()) {
                                    wifiDisconnected = true
                                    repository.updateTaskProgress(task.id, tempFile.length(), "PAUSED")
                                    out.flush()
                                    return DownloadOutcome(false, transferredBytes)
                                }
                                if (isStopped) {
                                    repository.updateTaskProgress(task.id, tempFile.length(), "PAUSED")
                                    out.flush()
                                    return DownloadOutcome(false, transferredBytes)
                                }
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
                return DownloadOutcome(false, transferredBytes)
            }

            // 완료 판정: 서버가 알려준 크기와 실제 받은 크기가 다르면 잘린 파일로 보고 이어받기 대상으로 남긴다
            val actualSize = tempFile.length()
            if (task.totalBytes > 0L && actualSize != task.totalBytes) {
                repository.updateTaskProgress(task.id, actualSize, "PAUSED")
                repository.insertLog(
                    job.id,
                    job.title,
                    "ERROR",
                    res.name,
                    "다운로드 크기 불일치로 중단 (예상 ${task.totalBytes}B, 실제 ${actualSize}B) — 다음 실행에서 이어받습니다"
                )
                return DownloadOutcome(false, transferredBytes)
            }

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
                    val ext = res.name.substringAfterLast('.', "").lowercase()
                    val mimeType = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
                        ?: "application/octet-stream"
                    val finalFile = dir.createFile(mimeType, res.name)
                    finalFile?.let { ff ->
                        appContext.contentResolver.openOutputStream(ff.uri)?.use { fos ->
                            FileInputStream(tempFile).use { fis -> fis.copyTo(fos) }
                        }
                        ff.uri.toString()
                    }
                }
            } ?: return DownloadOutcome(false, transferredBytes)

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
                    fileSize = actualSize,
                    isMediaStore = job.saveToMediaStore,
                    downloadedAt = System.currentTimeMillis(),
                    expireAt = expireAt,
                    isDeleted = false
                )
            )
            DownloadOutcome(true, transferredBytes)
        } catch (e: Exception) {
            // 진행률은 낡은 태스크 값이 아니라 실제 임시 파일 크기 기준으로 되돌린다
            val progress = if (tempFile.exists()) tempFile.length() else task.downloadedBytes
            repository.updateTaskProgress(task.id, progress, "PAUSED")
            repository.insertLog(
                job.id,
                job.title,
                "ERROR",
                res.name,
                "이어받기/다운로드 중 통신 오류 발생 (${server.protocol}://${server.baseUrl}): ${e.message ?: e.javaClass.simpleName}"
            )
            DownloadOutcome(false, transferredBytes)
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
