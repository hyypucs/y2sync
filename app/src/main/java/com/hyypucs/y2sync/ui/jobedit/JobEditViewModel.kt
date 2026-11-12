package com.hyypucs.y2sync.ui.jobedit

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hyypucs.y2sync.data.model.DownloadJobEntity
import com.hyypucs.y2sync.data.model.WebDavServerEntity
import com.hyypucs.y2sync.data.network.RemoteStorageManager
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
    val saveToMediaStore: Boolean = true,
    val mediaStoreSubfolder: String = "y2sync",
    val wifiOnly: Boolean = true,
    val dailyMaxCount: String = "0",
    val dailyMaxMobileMb: String = "0",
    val minFreeStorageMb: String = "1024",
    val autoDeleteHours: String = "2",
    val autoScanIntervalMinutes: String = "60",
    val serverName: String = "",
    val serverProtocol: String = "WEBDAV", // WEBDAV, SMB, FTP, SFTP
    val serverBaseUrl: String = "https://",
    val serverPort: String = "0",
    val serverRootPath: String = "/",
    val serverUsername: String = "",
    val serverPassword: String = "",
    val isTestingConnection: Boolean = false,
    val connectionTestResult: String? = null,
    val currentDeviceFreeMb: Long = 0L,
    val isSaved: Boolean = false,
    val showRemotePicker: Boolean = false,
    val showLocalPicker: Boolean = false
)

@HiltViewModel
class JobEditViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: SyncRepository,
    val remoteStorageManager: RemoteStorageManager,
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
                        autoScanIntervalMinutes = job.autoScanIntervalMinutes.toString(),
                        serverName = server?.name.orEmpty(),
                        serverProtocol = server?.protocol ?: "WEBDAV",
                        serverBaseUrl = server?.baseUrl ?: "https://",
                        serverPort = server?.port?.toString() ?: "0",
                        serverRootPath = server?.rootPath ?: "/",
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
    fun onAutoScanIntervalMinutesChange(v: String) { _uiState.value = _uiState.value.copy(autoScanIntervalMinutes = v) }

    fun onServerNameChange(v: String) { _uiState.value = _uiState.value.copy(serverName = v) }
    fun onServerProtocolChange(v: String) {
        val defaultUrl = when (v) {
            "SMB" -> "smb://"
            "FTP" -> "ftp://"
            "SFTP" -> "sftp://"
            else -> "https://"
        }
        val defaultPort = when (v) {
            "SMB" -> "445"
            "FTP" -> "21"
            "SFTP" -> "22"
            else -> "0"
        }
        val defaultRoot = when (v) {
            "SMB" -> "share"
            else -> "/"
        }
        _uiState.value = _uiState.value.copy(
            serverProtocol = v,
            serverBaseUrl = defaultUrl,
            serverPort = defaultPort,
            serverRootPath = defaultRoot
        )
    }
    fun onServerBaseUrlChange(v: String) { _uiState.value = _uiState.value.copy(serverBaseUrl = v) }
    fun onServerPortChange(v: String) { _uiState.value = _uiState.value.copy(serverPort = v) }
    fun onServerRootPathChange(v: String) { _uiState.value = _uiState.value.copy(serverRootPath = v) }
    fun onServerUsernameChange(v: String) { _uiState.value = _uiState.value.copy(serverUsername = v) }
    fun onServerPasswordChange(v: String) { _uiState.value = _uiState.value.copy(serverPassword = v) }

    fun setShowRemotePicker(show: Boolean) { _uiState.value = _uiState.value.copy(showRemotePicker = show) }
    fun setShowLocalPicker(show: Boolean) { _uiState.value = _uiState.value.copy(showLocalPicker = show) }

    fun getTransientServerEntity(): WebDavServerEntity {
        val state = _uiState.value
        return WebDavServerEntity(
            id = state.serverId,
            name = state.serverName.ifBlank { "${state.serverProtocol} 서버" },
            protocol = state.serverProtocol,
            baseUrl = state.serverBaseUrl,
            port = state.serverPort.toIntOrNull() ?: 0,
            rootPath = state.serverRootPath.ifBlank { "/" },
            username = state.serverUsername
        )
    }

    fun testConnection() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isTestingConnection = true, connectionTestResult = null)
            val server = getTransientServerEntity()
            val state = _uiState.value
            val res = remoteStorageManager.testConnection(server, state.serverPassword)
            _uiState.value = _uiState.value.copy(
                isTestingConnection = false,
                connectionTestResult = if (res.isSuccess) "연결 성공!" else "연결 실패: ${res.exceptionOrNull()?.message}"
            )
        }
    }

    fun saveJob() {
        viewModelScope.launch {
            val state = _uiState.value
            val server = getTransientServerEntity()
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
                autoScanIntervalMinutes = state.autoScanIntervalMinutes.toIntOrNull() ?: 60,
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
