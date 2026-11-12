package com.hyypucs.y2sync.ui.jobdetail

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hyypucs.y2sync.data.mediastore.MediaStoreHelper
import com.hyypucs.y2sync.data.model.DownloadJobEntity
import com.hyypucs.y2sync.data.model.DownloadTaskEntity
import com.hyypucs.y2sync.data.model.DownloadedFileEntity
import com.hyypucs.y2sync.data.model.SyncLogEntity
import com.hyypucs.y2sync.data.repository.SyncRepository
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
            repository.insertLog(
                file.jobId,
                "사용자 삭제",
                "DELETE",
                file.fileName,
                "사용자가 상세 화면에서 파일을 직접 삭제했습니다."
            )
        }
    }
}
