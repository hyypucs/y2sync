package com.hyypucs.y2sync.ui.jobedit

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.hyypucs.y2sync.ui.components.LocalDirectoryPickerDialog
import com.hyypucs.y2sync.ui.components.RemoteDirectoryPickerDialog

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JobEditScreen(
    viewModel: JobEditViewModel,
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsState()

    LaunchedEffect(state.isSaved) {
        if (state.isSaved) {
            onNavigateBack()
        }
    }

    if (state.showRemotePicker) {
        RemoteDirectoryPickerDialog(
            server = viewModel.getTransientServerEntity(),
            initialPath = state.remotePath,
            password = state.serverPassword,
            remoteStorageManager = viewModel.remoteStorageManager,
            onDismiss = { viewModel.setShowRemotePicker(false) },
            onSelectDirectory = { selectedPath ->
                viewModel.onRemotePathChange(selectedPath)
            }
        )
    }

    if (state.showLocalPicker) {
        LocalDirectoryPickerDialog(
            initialPath = state.localTreeUri,
            onDismiss = { viewModel.setShowLocalPicker(false) },
            onSelectDirectory = { selectedPath ->
                viewModel.onLocalTreeUriChange(selectedPath)
            }
        )
    }

    val directoryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        uri?.let {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            context.contentResolver.takePersistableUriPermission(it, flags)
            viewModel.onLocalTreeUriChange(it.toString())
        }
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("다운로드 잡 설정") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "뒤로가기")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("기본 정보", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = state.title,
                onValueChange = { viewModel.onTitleChange(it) },
                label = { Text("잡 이름 (예: NAS 영상 백업 수집)") },
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(4.dp))
            Text("원격 서버 및 프로토콜 선택", style = MaterialTheme.typography.titleMedium)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("WEBDAV", "SMB", "FTP", "SFTP").forEach { proto ->
                    FilterChip(
                        selected = state.serverProtocol == proto,
                        onClick = { viewModel.onServerProtocolChange(proto) },
                        label = { Text(proto) }
                    )
                }
            }

            Row(modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = state.serverBaseUrl,
                    onValueChange = { viewModel.onServerBaseUrlChange(it) },
                    label = { Text(if (state.serverProtocol == "SMB") "호스트/IP (예: 192.168.1.100)" else "서버 URL/호스트") },
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                OutlinedTextField(
                    value = state.serverPort,
                    onValueChange = { viewModel.onServerPortChange(it) },
                    label = { Text("포트 (0=기본)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.width(110.dp)
                )
            }

            OutlinedTextField(
                value = state.serverRootPath,
                onValueChange = { viewModel.onServerRootPathChange(it) },
                label = {
                    Text(
                        when (state.serverProtocol) {
                            "SMB" -> "공유 폴더명 (Share Name, 예: video 또는 public)"
                            "WEBDAV" -> "루트 경로 (예: /remote.php/webdav 또는 /)"
                            else -> "루트 경로 (예: /)"
                        }
                    )
                },
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = state.serverUsername,
                onValueChange = { viewModel.onServerUsernameChange(it) },
                label = { Text("아이디 / 계정명") },
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = state.serverPassword,
                onValueChange = { viewModel.onServerPasswordChange(it) },
                label = { Text("비밀번호") },
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth()
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = { viewModel.testConnection() },
                    enabled = !state.isTestingConnection
                ) {
                    Text(if (state.isTestingConnection) "연결 확인 중..." else "${state.serverProtocol} 연결 테스트")
                }
                state.connectionTestResult?.let {
                    val isSuccess = it.startsWith("연결 성공")
                    Text(
                        text = it,
                        modifier = Modifier.padding(start = 12.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (isSuccess) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
            Text("원격 및 저장소 설정", style = MaterialTheme.typography.titleMedium)

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = state.remotePath,
                    onValueChange = { viewModel.onRemotePathChange(it) },
                    label = { Text("원격 대상 디렉토리 (예: /videos)") },
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                OutlinedButton(
                    onClick = { viewModel.setShowRemotePicker(true) },
                    modifier = Modifier.height(56.dp)
                ) {
                    Icon(Icons.Default.Folder, contentDescription = null)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("탐색")
                }
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("구글포토 자동 백업 연동 (MediaStore)", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Pictures 폴더에 직접 저장하여 구글포토가 자동 백업하도록 연동합니다.",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Switch(
                            checked = state.saveToMediaStore,
                            onCheckedChange = { viewModel.onSaveToMediaStoreChange(it) }
                        )
                    }

                    if (state.saveToMediaStore) {
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedTextField(
                            value = state.mediaStoreSubfolder,
                            onValueChange = { viewModel.onMediaStoreSubfolderChange(it) },
                            label = { Text("하위 폴더명 (예: y2sync -> Pictures/y2sync)") },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            if (!state.saveToMediaStore) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = { viewModel.setShowLocalPicker(true) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Folder, contentDescription = null)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (state.localTreeUri.isBlank()) "로컬 디렉토리 탐색 선택" else "로컬 폴더 변경")
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    OutlinedButton(onClick = { directoryLauncher.launch(null) }) {
                        Text("SAF 피커")
                    }
                }

                if (state.localTreeUri.isNotBlank()) {
                    Text(
                        text = "선택된 경로/URI: ${state.localTreeUri}",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
            Text("기기 저장공간 안전장치", style = MaterialTheme.typography.titleMedium)
            Text(
                "현재 기기 사용 가능 여유 공간: ${state.currentDeviceFreeMb} MB",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary
            )

            OutlinedTextField(
                value = state.minFreeStorageMb,
                onValueChange = { viewModel.onMinFreeStorageMbChange(it) },
                label = { Text("최소 보장 잔여 용량 (MB 단위, 기본: 1024MB = 1GB)") },
                supportingText = { Text("기기 남은 공간이 이 수치 이하로 떨어지면 다운로드를 자동 차단합니다.") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(4.dp))
            Text("다운로드 제약 및 삭제 정책", style = MaterialTheme.typography.titleMedium)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Wi-Fi 환경에서만 다운로드")
                Switch(
                    checked = state.wifiOnly,
                    onCheckedChange = { viewModel.onWifiOnlyChange(it) }
                )
            }

            OutlinedTextField(
                value = state.dailyMaxCount,
                onValueChange = { viewModel.onDailyMaxCountChange(it) },
                label = { Text("일일 최대 다운로드 개수 (0: 무제한)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = state.dailyMaxMobileMb,
                onValueChange = { viewModel.onDailyMaxMobileMbChange(it) },
                label = { Text("일일 모바일 데이터 한도 (MB, 0: 무제한)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = state.autoDeleteHours,
                onValueChange = { viewModel.onAutoDeleteHoursChange(it) },
                label = { Text("구글포토 백업 후 로컬 자동 삭제 대기 시간 (시간 단위, 0: 삭제 안함)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = state.autoScanIntervalMinutes,
                onValueChange = { viewModel.onAutoScanIntervalMinutesChange(it) },
                label = { Text("원격 서버 신규 파일 자동 모니터링/스캔 주기 (분 단위, 0: 수동)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = { viewModel.saveJob() },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                Text("잡 저장하기")
            }
        }
    }
}
