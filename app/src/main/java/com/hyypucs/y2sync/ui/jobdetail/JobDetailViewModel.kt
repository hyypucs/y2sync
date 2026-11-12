package com.hyypucs.y2sync.ui.jobdetail

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hyypucs.y2sync.data.model.DownloadJobEntity
import com.hyypucs.y2sync.data.model.DownloadTaskEntity
import com.hyypucs.y2sync.data.model.DownloadedFileEntity
import com.hyypucs.y2sync.data.model.SyncLogEntity
import com.hyypucs.y2sync.data.repository.SyncRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class JobDetailViewModel @Inject constructor(
    private val repository: SyncRepository,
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
}
