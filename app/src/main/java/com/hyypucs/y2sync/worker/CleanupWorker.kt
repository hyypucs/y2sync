package com.hyypucs.y2sync.worker

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.hyypucs.y2sync.data.mediastore.MediaStoreHelper
import com.hyypucs.y2sync.data.model.DownloadedFileEntity
import com.hyypucs.y2sync.data.repository.SyncRepository
import com.hyypucs.y2sync.data.storage.DeviceConditionTracker
import com.hyypucs.y2sync.data.storage.StorageSafetyManager
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@HiltWorker
class CleanupWorker @AssistedInject constructor(
    @Assisted private val appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val repository: SyncRepository,
    private val mediaStoreHelper: MediaStoreHelper,
    private val storageSafetyManager: StorageSafetyManager,
    private val deviceConditionTracker: DeviceConditionTracker
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val currentTime = System.currentTimeMillis()

        // 1. 만료 시간 경과 파일 자동 삭제
        // 안전장치: 구글포토 백업 가능 조건(Wi-Fi + 충전 이력) 검증
        val isSafeCondition = deviceConditionTracker.isSafeForBackupRetention()

        val expiredFiles = repository.getExpiredFiles(currentTime, limit = 100)
        for (file in expiredFiles) {
            if (isStopped) break

            // 구글포토 연동(isMediaStore) 파일의 경우, 최근 Wi-Fi + 충전 이력이 전혀 없으면 구글포토 백업 미완료 위험이 있으므로 연기
            if (file.isMediaStore && !isSafeCondition) {
                repository.insertLog(
                    file.jobId,
                    "자동 삭제 엔진",
                    "WARNING",
                    file.fileName,
                    "구글포토 백업 안전 조건(최근 Wi-Fi+충전 이력) 미충족으로 삭제를 보류하고 다음 주기로 연기합니다."
                )
                continue
            }

            deleteSingleFile(file, isEmergency = false)
        }

        // 2. [비상 안전장치] 만약 기기 여유 공간이 1GB 미만으로 극도로 부족할 경우
        val freeSpaceMb = storageSafetyManager.getAvailableStorageMb()
        if (freeSpaceMb < StorageSafetyManager.DEFAULT_MIN_FREE_SPACE_MB) {
            val emergencyFiles = repository.getExpiredFiles(currentTime + (365L * 24 * 3600 * 1000), limit = 20)
            for (file in emergencyFiles) {
                if (isStopped) break
                if (storageSafetyManager.getAvailableStorageMb() >= StorageSafetyManager.DEFAULT_MIN_FREE_SPACE_MB) {
                    break
                }
                deleteSingleFile(file, isEmergency = true)
            }
        }

        Result.success()
    }

    private suspend fun deleteSingleFile(file: DownloadedFileEntity, isEmergency: Boolean) {
        val uri = Uri.parse(file.localFileUri)
        val deleted = try {
            if (file.isMediaStore) {
                mediaStoreHelper.deleteMediaUri(uri)
            } else {
                val docFile = DocumentFile.fromSingleUri(appContext, uri)
                when {
                    docFile == null -> false
                    !docFile.exists() -> true // 이미 없는 파일은 삭제된 것으로 간주
                    else -> docFile.delete()
                }
            }
        } catch (_: Exception) {
            false
        }

        if (deleted) {
            repository.markFileAsDeleted(file.id)
            cleanEmptySubFolderAfterDeletion(file)
            val logType = if (isEmergency) "EMERGENCY_CLEANUP" else "DELETE"
            val message = if (isEmergency) {
                "기기 저장공간 부족으로 비상 조기 삭제 완료 (필요 시 로그에서 언제든 재다운로드 가능)"
            } else {
                "보관 만료 시간 도달로 로컬 파일 자동 삭제 완료 (구글포토 클라우드 보존 / 원본 재다운로드 가능)"
            }
            repository.insertLog(
                file.jobId,
                "자동 삭제 엔진",
                logType,
                file.fileName,
                message,
                remotePath = file.remotePath
            )
        } else {
            // 실제 삭제에 실패했는데 삭제됨으로 표시하면 파일만 남아 영구히 추적에서 벗어난다.
            // 표시하지 않고 로그를 남겨 다음 주기에 재시도한다.
            repository.insertLog(
                file.jobId,
                "자동 삭제 엔진",
                "ERROR",
                file.fileName,
                "로컬 파일 자동 삭제 실패 — 다음 정리 주기에 재시도합니다",
                remotePath = file.remotePath
            )
        }
    }

    private suspend fun cleanEmptySubFolderAfterDeletion(file: DownloadedFileEntity) {
        val job = repository.getJobById(file.jobId) ?: return
        try {
            if (file.isMediaStore) {
                val isVideo = mediaStoreHelper.isVideoFile(file.fileName)
                val targetSubFolder = SyncPathHelper.resolveMediaStoreSubfolder(
                    job.mediaStoreSubfolder, job.remotePath, file.remotePath
                )
                mediaStoreHelper.cleanEmptySubFolderIfNoMedia(targetSubFolder, isVideo)
            } else {
                val rootTreeUri = Uri.parse(job.localTreeUri)
                val localRootDir = DocumentFile.fromTreeUri(appContext, rootTreeUri) ?: return
                val relDir = SyncPathHelper.calculateRelativeDirectory(job.remotePath, file.remotePath)
                if (relDir.isNotEmpty()) {
                    SyncPathHelper.cleanEmptySubDirectories(localRootDir, relDir)
                }
            }
        } catch (_: Exception) {
        }
    }
}
