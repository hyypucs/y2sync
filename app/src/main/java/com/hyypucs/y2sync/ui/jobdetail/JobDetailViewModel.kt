package com.hyypucs.y2sync.ui.jobdetail

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hyypucs.y2sync.data.mediastore.MediaStoreHelper
import com.hyypucs.y2sync.data.model.DailyJobStatsEntity
import com.hyypucs.y2sync.data.model.DownloadJobEntity
import com.hyypucs.y2sync.data.model.DownloadTaskEntity
import com.hyypucs.y2sync.data.model.DownloadedFileEntity
import com.hyypucs.y2sync.data.model.SyncLogEntity
import com.hyypucs.y2sync.data.repository.SyncRepository
import com.hyypucs.y2sync.worker.SyncPathHelper
import com.hyypucs.y2sync.worker.WorkScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@HiltViewModel
class JobDetailViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: SyncRepository,
    private val mediaStoreHelper: MediaStoreHelper,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    val jobId: Long = checkNotNull(savedStateHandle["jobId"])

    val job: StateFlow<DownloadJobEntity?> = repository.getJobByIdFlow(jobId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val pendingCount: StateFlow<Int> = repository.getPendingTaskCountFlow(jobId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val completedCount: StateFlow<Int> = repository.getCompletedFileCountFlow(jobId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val activeDownloadingTask: StateFlow<DownloadTaskEntity?> = repository.getActiveDownloadingTaskForJobFlow(jobId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val tasks: StateFlow<List<DownloadTaskEntity>> = repository.getTasksByJobFlow(jobId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val downloadedFiles: StateFlow<List<DownloadedFileEntity>> = repository.getFilesByJobFlow(jobId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val jobLogs: StateFlow<List<SyncLogEntity>> = repository.getLogsByJobFlow(jobId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val todayStats: StateFlow<DailyJobStatsEntity?> = repository.getTodayStatsFlow(jobId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    fun addExtraDownloadLimit(count: Int) {
        viewModelScope.launch {
            repository.addExtraDownloadLimit(jobId, count)
            repository.insertLog(
                jobId,
                "한도 임시 연장",
                "INFO",
                "",
                "오늘 다운로드 한도를 ${count}개 추가했습니다. (다운로드 즉시 재개)"
            )
            // 잡이 비활성화되어 있다면 자동 활성화
            val currentJob = job.value
            if (currentJob != null && !currentJob.isActive) {
                repository.updateJobActiveStatus(currentJob.id, true)
            }
            WorkScheduler.triggerImmediateDownload(context)
        }
    }

    fun toggleJobActive() {
        val currentJob = job.value ?: return
        viewModelScope.launch {
            repository.updateJobActiveStatus(currentJob.id, !currentJob.isActive)
        }
    }

    fun deleteDownloadedFile(file: DownloadedFileEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            val uri = Uri.parse(file.localFileUri)
            try {
                if (file.isMediaStore) {
                    mediaStoreHelper.deleteMediaUri(uri)
                } else {
                    val docFile = DocumentFile.fromSingleUri(context, uri)
                    if (docFile != null && docFile.exists()) {
                        docFile.delete()
                    }
                }
            } catch (_: Exception) {
            }
            repository.markFileAsDeleted(file.id)
            cleanEmptySubFolderAfterDeletion(file)
            repository.insertLog(
                file.jobId,
                "사용자 삭제",
                "DELETE",
                file.fileName,
                "사용자가 상세 화면에서 파일을 직접 삭제했습니다."
            )
        }
    }

    private suspend fun cleanEmptySubFolderAfterDeletion(file: DownloadedFileEntity) {
        val currentJob = repository.getJobById(file.jobId) ?: return
        try {
            if (file.isMediaStore) {
                val isVideo = mediaStoreHelper.isVideoFile(file.fileName)
                val targetSubFolder = SyncPathHelper.resolveMediaStoreSubfolder(
                    currentJob.mediaStoreSubfolder, currentJob.remotePath, file.remotePath
                )
                mediaStoreHelper.cleanEmptySubFolderIfNoMedia(targetSubFolder, isVideo)
            } else {
                val rootTreeUri = Uri.parse(currentJob.localTreeUri)
                val localRootDir = DocumentFile.fromTreeUri(context, rootTreeUri) ?: return
                val relDir = SyncPathHelper.calculateRelativeDirectory(currentJob.remotePath, file.remotePath)
                if (relDir.isNotEmpty()) {
                    SyncPathHelper.cleanEmptySubDirectories(localRootDir, relDir)
                }
            }
        } catch (_: Exception) {
        }
    }
}
