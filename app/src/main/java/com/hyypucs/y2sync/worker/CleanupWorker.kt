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
    private val storageSafetyManager: StorageSafetyManager
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val currentTime = System.currentTimeMillis()

        // 1. 만료 시간 경과 파일 자동 삭제
        val expiredFiles = repository.getExpiredFiles(currentTime, limit = 100)
        for (file in expiredFiles) {
            if (isStopped) break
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
            val logType = if (isEmergency) "EMERGENCY_CLEANUP" else "DELETE"
            val message = if (isEmergency) {
                "기기 저장공간 부족으로 비상 조기 삭제 완료"
            } else {
                "보관 만료 시간 도달로 로컬 파일 자동 삭제 완료 (구글포토 클라우드 보존)"
            }
            repository.insertLog(file.jobId, "자동 삭제 엔진", logType, file.fileName, message)
        } else {
            // 실제 삭제에 실패했는데 삭제됨으로 표시하면 파일만 남아 영구히 추적에서 벗어난다.
            // 표시하지 않고 로그를 남겨 다음 주기에 재시도한다.
            repository.insertLog(
                file.jobId,
                "자동 삭제 엔진",
                "ERROR",
                file.fileName,
                "로컬 파일 자동 삭제 실패 — 다음 정리 주기에 재시도합니다"
            )
        }
    }
}
