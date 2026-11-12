package com.hyypucs.y2sync.ui.jobedit

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hyypucs.y2sync.data.model.DownloadJobEntity
import com.hyypucs.y2sync.data.model.WebDavServerEntity
import com.hyypucs.y2sync.data.network.WebDavClient
import com.hyypucs.y2sync.data.repository.SyncRepository
import com.hyypucs.y2sync.data.storage.StorageSafetyManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class JobEditUiState(
    val title: String = "",
    val serverId: Long = 0L,
    val remotePath: String = "/",
    val localTreeUri: String = "",
    val saveToMediaStore: Boolean = true, // 구글포토 연동을 기본값으로 활성화
    val mediaStoreSubfolder: String = "y2sync",
    val wifiOnly: Boolean = true,
    val dailyMaxCount: String = "0",
    val dailyMaxMobileMb: String = "0",
    val minFreeStorageMb: String = "1024", // 최소 잔여 용량 안전장치 (기본 1GB)
    val autoDeleteHours: String = "2", // 구글포토 백업 여유시간 고려 기본 2시간
    val serverName: String = "",
    val serverBaseUrl: String = "https://",
    val serverUsername: String = "",
    val serverPassword: String = "",
    val isTestingConnection: Boolean = false,
    val connectionTestResult: String? = null,
    val currentDeviceFreeMb: Long = 0L,
    val isSaved: Boolean = false
)

@HiltViewModel
class JobEditViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: SyncRepository,
    private val webDavClient: WebDavClient,
    private val storageSafetyManager: StorageSafetyManager
) : ViewModel() {

    private val jobId: Long = savedStateHandle.get<Long>("jobId") ?: -1L

    private val _uiState = MutableStateFlow(JobEditUiState())
    val uiState: StateFlow<JobEditUiState> = _uiState.asStateFlow()

    val servers: StateFlow<List<WebDavServerEntity>> = repository.getAllServersFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        val freeMb = storageSafetyManager.getAvailableStorageMb()
        _uiState.value = _uiState.value.copy(currentDeviceFreeMb = freeMb)

        if (jobId > 0) {
            viewModelScope.launch {
                val job = repository.getJobById(jobId)
                if (job != null) {
                    val server = repository.getServerById(job.serverId)
                    val pwd = repository.getServerPassword(job.serverId).orEmpty()
                    _uiState.value = _uiState.value.copy(
                        title = job.title,
                        serverId = job.serverId,
                        remotePath = job.remotePath,
                        localTreeUri = job.localTreeUri,
                        saveToMediaStore = job.saveToMediaStore,
                        mediaStoreSubfolder = job.mediaStoreSubfolder,
                        wifiOnly = job.wifiOnly,
                        dailyMaxCount = job.dailyMaxCount.toString(),
                        dailyMaxMobileMb = job.dailyMaxMobileMb.toString(),
                        minFreeStorageMb = job.minFreeStorageMb.toString(),
                        autoDeleteHours = job.autoDeleteHours.toString(),
                        serverName = server?.name.orEmpty(),
                        serverBaseUrl = server?.baseUrl ?: "https://",
                        serverUsername = server?.username.orEmpty(),
                        serverPassword = pwd
                    )
                }
            }
        }
    }

    fun onTitleChange(v: String) { _uiState.value = _uiState.value.copy(title = v) }
    fun onRemotePathChange(v: String) { _uiState.value = _uiState.value.copy(remotePath = v) }
    fun onLocalTreeUriChange(v: String) { _uiState.value = _uiState.value.copy(localTreeUri = v) }
    fun onSaveToMediaStoreChange(v: Boolean) { _uiState.value = _uiState.value.copy(saveToMediaStore = v) }
    fun onMediaStoreSubfolderChange(v: String) { _uiState.value = _uiState.value.copy(mediaStoreSubfolder = v) }
    fun onWifiOnlyChange(v: Boolean) { _uiState.value = _uiState.value.copy(wifiOnly = v) }
    fun onDailyMaxCountChange(v: String) { _uiState.value = _uiState.value.copy(dailyMaxCount = v) }
    fun onDailyMaxMobileMbChange(v: String) { _uiState.value = _uiState.value.copy(dailyMaxMobileMb = v) }
    fun onMinFreeStorageMbChange(v: String) { _uiState.value = _uiState.value.copy(minFreeStorageMb = v) }
    fun onAutoDeleteHoursChange(v: String) { _uiState.value = _uiState.value.copy(autoDeleteHours = v) }

    fun onServerNameChange(v: String) { _uiState.value = _uiState.value.copy(serverName = v) }
    fun onServerBaseUrlChange(v: String) { _uiState.value = _uiState.value.copy(serverBaseUrl = v) }
    fun onServerUsernameChange(v: String) { _uiState.value = _uiState.value.copy(serverUsername = v) }
    fun onServerPasswordChange(v: String) { _uiState.value = _uiState.value.copy(serverPassword = v) }

    fun testConnection() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isTestingConnection = true, connectionTestResult = null)
            val state = _uiState.value
            val res = webDavClient.testConnection(
                baseUrl = state.serverBaseUrl,
                username = state.serverUsername,
                password = state.serverPassword
            )
            _uiState.value = _uiState.value.copy(
                isTestingConnection = false,
                connectionTestResult = if (res.isSuccess) "연결 성공!" else "연결 실패: ${res.exceptionOrNull()?.message}"
            )
        }
    }

    fun saveJob() {
        viewModelScope.launch {
            val state = _uiState.value
            val server = WebDavServerEntity(
                id = state.serverId,
                name = state.serverName.ifBlank { "기본 WebDAV 서버" },
                baseUrl = state.serverBaseUrl,
                username = state.serverUsername
            )
            val serverId = repository.saveServer(server, state.serverPassword)

            val job = DownloadJobEntity(
                id = if (jobId > 0) jobId else 0L,
                serverId = serverId,
                title = state.title.ifBlank { "새 미디어 잡" },
                remotePath = state.remotePath.ifBlank { "/" },
                localTreeUri = state.localTreeUri,
                saveToMediaStore = state.saveToMediaStore,
                mediaStoreSubfolder = state.mediaStoreSubfolder.ifBlank { "y2sync" },
                wifiOnly = state.wifiOnly,
                dailyMaxCount = state.dailyMaxCount.toIntOrNull() ?: 0,
                dailyMaxMobileMb = state.dailyMaxMobileMb.toLongOrNull() ?: 0L,
                minFreeStorageMb = state.minFreeStorageMb.toLongOrNull() ?: 1024L,
                autoDeleteHours = state.autoDeleteHours.toIntOrNull() ?: 0,
                isActive = true
            )

            if (jobId > 0) {
                repository.updateJob(job)
            } else {
                repository.saveJob(job)
            }
            _uiState.value = _uiState.value.copy(isSaved = true)
        }
    }
}
