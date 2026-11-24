package com.hyypucs.y2sync.worker

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.PowerManager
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
import com.hyypucs.y2sync.data.model.FileTimeCondition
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
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Locale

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
        /** 원격 스캔 최대 디렉터리 깊이 (심볼릭 링크 루프로 경로가 계속 길어지는 경우 차단) */
        private const val MAX_SCAN_DEPTH = 64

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

        // 화면이 꺼져도 CPU가 딥슬립(Deep Sleep)에 빠져 다운로드가 멈추거나 킬되지 않도록 WakeLock 획득
        val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val wakeLock = powerManager?.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "y2sync:DownloadWorkerWakeLock"
        )?.apply {
            // 대용량 작업 안전을 위해 최대 6시간 타임아웃 지정 후 획득
            acquire(6 * 60 * 60 * 1000L)
        }

        try {
            for (job in activeJobs) {
                if (isStopped || wifiDisconnected) break

                val timeWindows = com.hyypucs.y2sync.data.model.TimeWindow.parseList(job.executionTimeWindows)
                if (!com.hyypucs.y2sync.data.model.TimeWindow.isCurrentTimeInWindows(timeWindows)) {
                    repository.insertLog(job.id, job.title, "INFO", "", "현재 설정된 수행 허용 시간대(${job.executionTimeWindows}) 밖이므로 건너뜁니다.")
                    continue
                }

                if (!job.allowCellular && !isCurrentWifiConnected()) {
                    repository.insertLog(job.id, job.title, "WARNING", "", "Wi-Fi 미연결 상태로 다운로드 대기 (셀룰러 허용 안 됨)")
                    continue
                }

                processJob(job)
            }
        } finally {
            try {
                if (wakeLock?.isHeld == true) {
                    wakeLock.release()
                }
            } catch (_: Exception) {}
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
        val context = JobRunContext(
            wifiCount = todayStats.wifiDownloadCount,
            cellularCount = todayStats.cellularDownloadCount,
            cellularBytes = todayStats.cellularBytesUsed,
            extraLimit = todayStats.extraDownloadCount
        )
        val maxCellularBytes = if (job.cellularDailyMaxMb > 0) job.cellularDailyMaxMb * 1024 * 1024 else Long.MAX_VALUE

        // 1차: 이전 실행에서 중단된 태스크부터 먼저 처리한다
        if (downloadPendingTasks(job, server, password, localDir, context, maxCellularBytes)) return

        // 2차: 원격 디렉터리를 스캔하며 디렉터리 단위로 신규 등록된 태스크를 즉시 다운로드한다 (인터리브).
        // 기존의 "전체 스캔 완료 후 다운로드 시작" 구조에서는 트리가 클수록 첫 파일 도착이 늦어졌다.
        // 파일 시간 조건은 잡마다 한 번만 파싱한다. 빈 문자열이면 ANY(상관없음)로 기존 동작과 동일하다.
        val fileTimeCondition = FileTimeCondition.parse(job.fileTimeCondition)
        var excludedByFileTime = 0
        setForeground(createForegroundInfo("원격 파일 목록 스캔 중 [${server.protocol}]: ${job.remotePath}"))
        val queue = ArrayDeque<String>()
        queue.add(job.remotePath)
        // 서버가 자기 자신이나 상위 디렉터리를 자식으로 돌려주거나(심볼릭 링크 루프 등)
        // 같은 경로를 다시 주면 스캔이 끝나지 않는다. 방문한 경로는 다시 넣지 않는다.
        val visitedDirs = HashSet<String>().apply { add(normalizeScanPath(job.remotePath)) }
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
            var addedInBatch = 0

            for (res in resources) {
                if (isStopped || wifiDisconnected) break

                if (res.isDirectory) {
                    val key = normalizeScanPath(res.path)
                    if (key.count { it == '/' } < MAX_SCAN_DEPTH && visitedDirs.add(key)) {
                        queue.add(res.path)
                    }
                } else {
                    if (!isSupportedMediaFile(res.name)) continue
                    // 파일 시간 조건: 스캔 시점에 태스크 등록 전에 거른다. 태스크에는 원격 수정시간이
                    // 저장되지 않아 나중에 걸러낼 수 없으며, 이미 대기열에 있는 태스크는 영향받지 않는다.
                    // 시간 정보가 없는 파일은 조건이 걸린 잡에서 제외한다 (FileTimeCondition.matches 참조).
                    if (!fileTimeCondition.matches(RemoteTimeParser.parseRemoteLastModified(res.lastModified))) {
                        excludedByFileTime++
                        continue
                    }
                    if (repository.isFileAlreadyDownloaded(job.id, res.path)) continue

                    // 로컬 파일 중복 체크 (DB에 없으나 기기 내 동일 파일이 이미 존재하는 경우)
                    if (job.duplicateStrategy == "SKIP") {
                        val cleanName = com.hyypucs.y2sync.data.network.EncodingUtils.sanitizeFileName(res.name)
                        val targetSubFolder = SyncPathHelper.resolveMediaStoreSubfolder(job.mediaStoreSubfolder, job.remotePath, res.path)
                        val existingLocal = if (job.saveToMediaStore) {
                            mediaStoreHelper.findExistingMedia(cleanName, targetSubFolder)
                                ?: mediaStoreHelper.findExistingMedia(res.name, targetSubFolder)
                        } else null

                        if (existingLocal != null && (res.contentLength <= 0L || existingLocal.size == res.contentLength)) {
                            // 크기가 같거나 검증 완료된 경우 다운로드 건너뛰고 DB에 완료 등록
                            val expireAt = if (job.autoDeleteHours > 0) {
                                System.currentTimeMillis() + (job.autoDeleteHours.toLong() * 3600 * 1000)
                            } else 0L

                            repository.insertDownloadedFile(
                                DownloadedFileEntity(
                                    jobId = job.id,
                                    remotePath = res.path,
                                    localFileUri = existingLocal.uri.toString(),
                                    fileName = cleanName,
                                    fileSize = existingLocal.size,
                                    isMediaStore = job.saveToMediaStore,
                                    downloadedAt = System.currentTimeMillis(),
                                    expireAt = expireAt,
                                    isDeleted = false,
                                    isSkipped = true
                                )
                            )
                            repository.deleteTaskByRemotePath(job.id, res.path)
                            repository.insertLog(
                                job.id,
                                job.title,
                                "DOWNLOAD",
                                cleanName,
                                "기기에 동일 파일 이미 존재 (스킵 정책 적용) -> 로컬 등록 완료 (다운로드 스킵)",
                                remotePath = res.path
                            )
                            continue
                        }
                    }

                    val existingTask = repository.getTaskByRemotePath(job.id, res.path)
                    if (existingTask == null) {
                        val cleanTaskName = com.hyypucs.y2sync.data.network.EncodingUtils.sanitizeFileName(res.name)
                        repository.saveOrUpdateTask(
                            DownloadTaskEntity(
                                jobId = job.id,
                                remotePath = res.path,
                                fileName = cleanTaskName,
                                totalBytes = res.contentLength,
                                status = "PENDING"
                            )
                        )
                        addedInBatch++
                    }
                }
            }
            scannedFilesCount += addedInBatch

            if (addedInBatch > 0 && !isStopped && !wifiDisconnected) {
                if (downloadPendingTasks(job, server, password, localDir, context, maxCellularBytes)) return
            }
        }

        if (scannedFilesCount > 0) {
            repository.insertLog(job.id, job.title, "INFO", "", "원격 하위 디렉토리 스캔 완료: 신규 다운로드 대상 ${scannedFilesCount}건 큐 등록")
        }

        if (excludedByFileTime > 0) {
            repository.insertLog(job.id, job.title, "INFO", "", "파일 시간 조건(${fileTimeCondition.describe()})에 맞지 않아 제외: ${excludedByFileTime}건")
        }
    }

    /** 한 번의 워커 실행 안에서 공유되는 잡 단위 진행 상태 (한도 계상용) */
    private class JobRunContext(
        var wifiCount: Int,
        var cellularCount: Int,
        var cellularBytes: Long,
        var extraLimit: Int = 0
    ) {
        /** 이번 실행에서 이미 시도한 태스크 — 실패한 태스크가 스캔 배치마다 재시도되는 것을 막는다 */
        val attemptedTaskIds = mutableSetOf<Long>()
    }

    /** MediaStore 모드에서는 임시 파일과 최종 파일이 같은 볼륨에 동시에 존재해 필요 공간이 2배가 된다 */
    private fun requiredBytesFor(job: DownloadJobEntity, remainingBytes: Long): Long {
        return if (job.saveToMediaStore) remainingBytes * 2 else remainingBytes
    }

    /**
     * 대기 중인 태스크를 순차 다운로드한다.
     * @return true면 저장공간·한도 등의 이유로 잡 전체를 중단해야 한다.
     */
    private suspend fun downloadPendingTasks(
        job: DownloadJobEntity,
        server: WebDavServerEntity,
        pass: String,
        localDir: DocumentFile?,
        context: JobRunContext,
        maxCellularBytes: Long
    ): Boolean {
        val pendingTasks = repository.getUnfinishedTasksByJob(job.id)
        for (task in pendingTasks) {
            if (isStopped || wifiDisconnected) break
            if (!context.attemptedTaskIds.add(task.id)) continue

            // 1. 이미 다운로드 히스토리에 완료로 등록되어 있는 경우 (중복 태스크 정리)
            if (repository.isFileAlreadyDownloaded(job.id, task.remotePath)) {
                repository.deleteTask(task.id)
                continue
            }

            // 2. 로컬 중복 파일 체크 및 스킵 처리 (기존에 DB 없이 로컬 파일이 존재할 때)
            if (job.duplicateStrategy == "SKIP") {
                val cleanTaskName = com.hyypucs.y2sync.data.network.EncodingUtils.sanitizeFileName(task.fileName)
                val targetSubFolder = SyncPathHelper.resolveMediaStoreSubfolder(job.mediaStoreSubfolder, job.remotePath, task.remotePath)
                val existingLocal = if (job.saveToMediaStore) {
                    mediaStoreHelper.findExistingMedia(cleanTaskName, targetSubFolder)
                        ?: mediaStoreHelper.findExistingMedia(task.fileName, targetSubFolder)
                } else null

                if (existingLocal != null && (task.totalBytes <= 0L || existingLocal.size == task.totalBytes)) {
                    val expireAt = if (job.autoDeleteHours > 0) {
                        System.currentTimeMillis() + (job.autoDeleteHours.toLong() * 3600 * 1000)
                    } else 0L

                    repository.insertDownloadedFile(
                        DownloadedFileEntity(
                            jobId = job.id,
                            remotePath = task.remotePath,
                            localFileUri = existingLocal.uri.toString(),
                            fileName = cleanTaskName,
                            fileSize = existingLocal.size,
                            isMediaStore = job.saveToMediaStore,
                            downloadedAt = System.currentTimeMillis(),
                            expireAt = expireAt,
                            isDeleted = false,
                            isSkipped = true
                        )
                    )
                    repository.deleteTask(task.id)
                    repository.insertLog(
                        job.id,
                        job.title,
                        "DOWNLOAD",
                        cleanTaskName,
                        "기기에 동일 파일 이미 존재 (스킵 정책 적용) -> 로컬 등록 완료 (대기열에서 완료탭으로 전환)",
                        remotePath = task.remotePath
                    )
                    continue
                }
            }

            val isWifiNow = isCurrentWifiConnected()
            val isCellularNow = isCurrentCellularConnected()

            val timeWindows = com.hyypucs.y2sync.data.model.TimeWindow.parseList(job.executionTimeWindows)
            if (!com.hyypucs.y2sync.data.model.TimeWindow.isCurrentTimeInWindows(timeWindows)) {
                repository.insertLog(job.id, job.title, "INFO", task.fileName, "설정된 수행 허용 시간대 종료로 다운로드 중지")
                return true
            }

            if (!job.allowCellular && !isWifiNow) {
                wifiDisconnected = true
                repository.insertLog(job.id, job.title, "WARNING", task.fileName, "다운로드 중 Wi-Fi 끊김 감지 (셀룰러 비허용) -> 중지 후 Wi-Fi 재연결 대기")
                break
            }

            if (!isWifiNow && !isCellularNow) {
                repository.insertLog(job.id, job.title, "WARNING", task.fileName, "네트워크 연결 끊김 -> 대기")
                break
            }

            val remainingBytes = (task.totalBytes - task.downloadedBytes).coerceAtLeast(0L)
            if (!storageSafetyManager.hasSafeStorageMargin(requiredBytesFor(job, remainingBytes), job.minFreeStorageMb)) {
                notifyStorageLow(job.title, storageSafetyManager.getAvailableStorageMb(), job.minFreeStorageMb)
                repository.insertLog(
                    job.id,
                    job.title,
                    "WARNING",
                    task.fileName,
                    "기기 잔여 공간(${storageSafetyManager.getAvailableStorageMb()}MB) 부족으로 다운로드 일시 중단"
                )
                return true
            }

            // Wi-Fi 환경 일일 파일 개수 한도 검증 (기본 한도 + 당일 추가 부스트 한도)
            val effectiveWifiMax = if (job.wifiDailyMaxCount > 0) job.wifiDailyMaxCount + context.extraLimit else 0
            if (isWifiNow && effectiveWifiMax > 0 && context.wifiCount >= effectiveWifiMax) {
                repository.insertLog(job.id, job.title, "INFO", "", "Wi-Fi 일일 최대 다운로드 개수(${effectiveWifiMax}개, 기본 ${job.wifiDailyMaxCount} + 추가 ${context.extraLimit}) 도달")
                return true
            }

            // 셀룰러 환경 일일 파일 개수 및 데이터 트래픽 한도 검증
            if (isCellularNow) {
                val effectiveCellularMax = if (job.cellularDailyMaxCount > 0) job.cellularDailyMaxCount + context.extraLimit else 0
                if (effectiveCellularMax > 0 && context.cellularCount >= effectiveCellularMax) {
                    repository.insertLog(job.id, job.title, "INFO", "", "셀룰러 일일 최대 다운로드 개수(${effectiveCellularMax}개) 도달")
                    return true
                }
                if (maxCellularBytes < Long.MAX_VALUE && (context.cellularBytes + remainingBytes > maxCellularBytes)) {
                    repository.insertLog(job.id, job.title, "WARNING", "", "셀룰러 일일 데이터 한도(${job.cellularDailyMaxMb}MB) 초과로 중단")
                    return true
                }
            }

            val res = WebDavResource(
                name = task.fileName,
                path = task.remotePath,
                isDirectory = false,
                contentLength = task.totalBytes,
                lastModified = null
            )

            var outcome = downloadFileWithTaskResume(server, pass, res, localDir, job, task)
            // 대용량 파일 등 전송 중 네트워크 일시 단절/지연으로 실패 시 즉시 최대 2회 이어받기 재시도
            var retryCount = 0
            while (!outcome.success && retryCount < 2 && !isStopped) {
                if (!job.allowCellular && !isCurrentWifiConnected()) break
                retryCount++
                kotlinx.coroutines.delay(1000L * retryCount)
                outcome = downloadFileWithTaskResume(server, pass, res, localDir, job, task)
            }
            val cleanFileName = com.hyypucs.y2sync.data.network.EncodingUtils.sanitizeFileName(task.fileName)

            // 데이터 사용량 및 건수 통계 반영
            val bytesUsed = if (isCellularNow) outcome.transferredBytes else 0L
            if (bytesUsed > 0L) {
                context.cellularBytes += bytesUsed
            }

            val wifiSuccessCount = if (outcome.success && isWifiNow) 1 else 0
            val cellularSuccessCount = if (outcome.success && isCellularNow) 1 else 0

            if (wifiSuccessCount > 0) {
                context.wifiCount += wifiSuccessCount
            }
            if (cellularSuccessCount > 0) {
                context.cellularCount += cellularSuccessCount
            }

            if (outcome.success || bytesUsed > 0L) {
                repository.incrementTodayStats(
                    jobId = job.id,
                    wifiCount = wifiSuccessCount,
                    cellularCount = cellularSuccessCount,
                    cellularBytes = bytesUsed
                )
            }

            if (outcome.success) {
                val sizeMb = String.format("%.2f", task.totalBytes / (1024.0 * 1024.0))
                val verb = if (task.downloadedBytes > 0L) "이어받기 완료" else "다운로드 완료"
                val netTag = if (isWifiNow) "Wi-Fi" else "Cellular"
                repository.insertLog(
                    job.id,
                    job.title,
                    "DOWNLOAD",
                    cleanFileName,
                    "$verb ($sizeMb MB) [$netTag / ${server.protocol}] -> ${if (job.saveToMediaStore) "구글포토 미디어스토어" else "로컬 폴더"}",
                    remotePath = task.remotePath
                )
            }
        }
        return false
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
        val cleanDisplayName = com.hyypucs.y2sync.data.network.EncodingUtils.sanitizeFileName(res.name)
        val tempFile = File(cacheDir, "${task.id}_${safeName}.part")
        var transferredBytes = 0L

        return try {
            val initialDownloaded = if (tempFile.exists()) tempFile.length() else task.downloadedBytes
            val initialMb = String.format(Locale.US, "%.1f", initialDownloaded / (1024.0 * 1024.0))
            val totalMb = String.format(Locale.US, "%.1f", task.totalBytes / (1024.0 * 1024.0))
            setForeground(
                createForegroundInfo(
                    content = cleanDisplayName,
                    subText = "$initialMb / $totalMb MB [${server.protocol}]",
                    progressCurrent = initialDownloaded,
                    progressMax = task.totalBytes
                )
            )

            var currentDownloaded = if (tempFile.exists()) tempFile.length() else 0L
            // 기존 part 파일이 예상 총 크기를 이미 초과한 경우 오염된 파일이므로 삭제하고 0부터 시작
            if (task.totalBytes > 0L && currentDownloaded > task.totalBytes) {
                if (tempFile.exists()) tempFile.delete()
                currentDownloaded = 0L
            }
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
                        val buffer = ByteArray(64 * 1024)
                        var bytesRead: Int
                        var writtenSinceUpdate = 0L
                        var lastNotificationTime = System.currentTimeMillis()

                        while (input.read(buffer).also { bytesRead = it } != -1) {
                            out.write(buffer, 0, bytesRead)
                            writtenSinceUpdate += bytesRead
                            transferredBytes += bytesRead

                            // 초과 다운로드 방지: 서버가 offset을 무시하거나 스트림 이상으로 예상 크기 초과 시 즉시 중단
                            if (task.totalBytes > 0L && tempFile.length() > task.totalBytes) {
                                out.flush()
                                throw RangeNotSupportedException("다운로드 크기가 예상 크기를 초과하여 0바이트부터 재시도합니다.")
                            }
                            if (writtenSinceUpdate >= 128 * 1024) {
                                val currentLen = tempFile.length()
                                val now = System.currentTimeMillis()
                                if (now - lastNotificationTime >= 1000L) {
                                    val currentMb = String.format(Locale.US, "%.1f", currentLen / (1024.0 * 1024.0))
                                    val totalMb = String.format(Locale.US, "%.1f", task.totalBytes / (1024.0 * 1024.0))
                                    try {
                                        setForeground(
                                            createForegroundInfo(
                                                content = cleanDisplayName,
                                                subText = "$currentMb / $totalMb MB [${server.protocol}]",
                                                progressCurrent = currentLen,
                                                progressMax = task.totalBytes
                                            )
                                        )
                                    } catch (_: Exception) {}
                                    lastNotificationTime = now
                                }

                                if (!job.allowCellular && !isCurrentWifiConnected()) {
                                    wifiDisconnected = true
                                    repository.updateTaskProgress(task.id, currentLen, "PAUSED")
                                    out.flush()
                                    return DownloadOutcome(false, transferredBytes)
                                }
                                if (isStopped) {
                                    repository.updateTaskProgress(task.id, currentLen, "PAUSED")
                                    out.flush()
                                    return DownloadOutcome(false, transferredBytes)
                                }
                                repository.updateTaskProgress(task.id, currentLen, "DOWNLOADING")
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

            val remoteTimestampMs = if (job.preserveTimestamp) RemoteTimeParser.parseRemoteLastModified(res.lastModified) else null
            val cleanFileName = com.hyypucs.y2sync.data.network.EncodingUtils.sanitizeFileName(res.name)
            val targetSubFolder = SyncPathHelper.resolveMediaStoreSubfolder(job.mediaStoreSubfolder, job.remotePath, res.path)

            // 덮어쓰기 모드(OVERWRITE)이거나 동일 파일이 MediaStore에 남아있을 경우 중복 (1) 생성을 막기 위해 기존 항목 정리
            if (job.saveToMediaStore) {
                val existing = mediaStoreHelper.findExistingMedia(cleanFileName, targetSubFolder)
                    ?: mediaStoreHelper.findExistingMedia(res.name, targetSubFolder)
                if (existing != null) {
                    mediaStoreHelper.deleteMediaUri(existing.uri)
                }
            }

            val finalUriString = if (job.saveToMediaStore) {
                FileInputStream(tempFile).use { fis ->
                    val (savedUri, _) = mediaStoreHelper.saveMediaStream(
                        fileName = cleanFileName,
                        subFolder = targetSubFolder,
                        inputStream = fis,
                        timestampEpochMs = remoteTimestampMs
                    )
                    savedUri?.toString()
                }
            } else {
                localDir?.let { dir ->
                    val relDir = SyncPathHelper.calculateRelativeDirectory(job.remotePath, res.path)
                    val targetDir = if (relDir.isNotEmpty()) SyncPathHelper.getOrCreateSubDirectory(dir, relDir) else dir
                    val ext = cleanFileName.substringAfterLast('.', "").lowercase()
                    val mimeType = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
                        ?: "application/octet-stream"
                    val finalFile = targetDir.createFile(mimeType, cleanFileName)
                    finalFile?.let { ff ->
                        appContext.contentResolver.openOutputStream(ff.uri)?.use { fos ->
                            FileInputStream(tempFile).use { fis -> fis.copyTo(fos) }
                        }
                        // 일반 SAF 문서인 경우 문서 제공자가 지원하면 마지막 수정 시간 반영 시도
                        if (remoteTimestampMs != null && remoteTimestampMs > 0L) {
                            try {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                    val cv = android.content.ContentValues().apply {
                                        put(android.provider.DocumentsContract.Document.COLUMN_LAST_MODIFIED, remoteTimestampMs)
                                    }
                                    appContext.contentResolver.update(ff.uri, cv, null, null)
                                }
                            } catch (_: Exception) {}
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
                    fileName = cleanFileName,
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

    private fun normalizeScanPath(path: String): String =
        "/" + path.replace('\\', '/').split('/').filter { it.isNotEmpty() && it != "." }.joinToString("/")

    private fun isSupportedMediaFile(fileName: String): Boolean =
        SUPPORTED_EXTENSIONS.contains(fileName.substringAfterLast('.', "").lowercase())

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

    private fun createForegroundInfo(
        content: String,
        subText: String? = null,
        progressCurrent: Long = 0L,
        progressMax: Long = 0L
    ): ForegroundInfo {
        val intent = Intent(appContext, com.hyypucs.y2sync.MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            appContext,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setContentTitle("y2sync 미디어 동기화")
            .setContentText(content)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)

        if (!subText.isNullOrBlank()) {
            builder.setSubText(subText)
        }

        if (progressMax > 0L) {
            val progressPercent = ((progressCurrent * 100) / progressMax).toInt().coerceIn(0, 100)
            builder.setProgress(100, progressPercent, false)
        } else if (progressCurrent > 0L) {
            builder.setProgress(0, 0, true)
        }

        val notification: Notification = builder.build()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        return if (type != 0) ForegroundInfo(NOTIFICATION_ID, notification, type) else ForegroundInfo(NOTIFICATION_ID, notification)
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
