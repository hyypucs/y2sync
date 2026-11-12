package com.hyypucs.y2sync.ui.joblist

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.hyypucs.y2sync.data.model.DownloadJobEntity
import com.hyypucs.y2sync.data.network.EncodingUtils
import com.hyypucs.y2sync.worker.WorkScheduler

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JobListScreen(
    viewModel: JobListViewModel,
    onNavigateToAddJob: () -> Unit,
    onNavigateToDetailJob: (Long) -> Unit,
    onNavigateToEditJob: (Long) -> Unit,
    onNavigateToLogs: () -> Unit
) {
    val context = LocalContext.current
    val jobs by viewModel.jobs.collectAsState()
    val todayStats by viewModel.todayTotalStats.collectAsState()
    val activeDownloadingTasks by viewModel.activeDownloadingTasks.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("y2sync 다운로드 잡") },
                actions = {
                    val powerManager = remember { context.getSystemService(Context.POWER_SERVICE) as? PowerManager }
                    val isIgnoringBatteryOptimizations = remember(context) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && powerManager != null) {
                            powerManager.isIgnoringBatteryOptimizations(context.packageName)
                        } else true
                    }
                    if (!isIgnoringBatteryOptimizations) {
                        IconButton(
                            onClick = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                                    try {
                                        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                            data = Uri.parse("package:${context.packageName}")
                                        }
                                        context.startActivity(intent)
                                    } catch (_: Exception) {
                                        val fallback = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                        context.startActivity(fallback)
                                    }
                                }
                            }
                        ) {
                            Icon(
                                Icons.Default.BatteryAlert,
                                contentDescription = "백그라운드 배터리 최적화 제외 설정",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                    IconButton(onClick = onNavigateToLogs) {
                        Icon(Icons.Default.History, contentDescription = "동기화 이력 로그")
                    }
                    IconButton(onClick = {
                        scope.launch {
                            snackbarHostState.currentSnackbarData?.dismiss()
                            if (jobs.any { it.isActive }) {
                                WorkScheduler.triggerImmediateDownload(context)
                                snackbarHostState.showSnackbar("동기화를 시작했어요")
                            } else {
                                snackbarHostState.showSnackbar("활성화된 잡이 없어요. 잡을 켜거나 추가해 주세요")
                            }
                        }
                    }) {
                        Icon(Icons.Default.Refresh, contentDescription = "지금 동기화")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = onNavigateToAddJob) {
                Icon(Icons.Default.Add, contentDescription = "잡 추가")
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            val wifiCount = todayStats?.total_wifi_count ?: 0
            val cellularCount = todayStats?.total_cellular_count ?: 0
            val totalCount = todayStats?.total_count ?: (wifiCount + cellularCount)
            val totalBytes = todayStats?.total_bytes ?: 0L
            val totalSizeText = when {
                totalBytes >= 1024L * 1024 * 1024 -> "%.2f GB".format(totalBytes / (1024.0 * 1024 * 1024))
                else -> "%.1f MB".format(totalBytes / (1024.0 * 1024))
            }

            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("오늘 다운로드 완료된 파일", style = MaterialTheme.typography.labelMedium)
                        Text("$totalCount 개 파일", style = MaterialTheme.typography.titleLarge)
                        Text(
                            "Wi-Fi $wifiCount · 셀룰러 $cellularCount",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("모바일 데이터 소모", style = MaterialTheme.typography.labelMedium)
                        Text(totalSizeText, style = MaterialTheme.typography.titleLarge)
                    }
                }

                // 전체 다운로드 제어 바 (일시중지 / 지금 동기화)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val isDownloading = activeDownloadingTasks.isNotEmpty()
                    if (isDownloading) {
                        FilledTonalButton(
                            onClick = {
                                viewModel.pauseAllDownloads(context)
                                scope.launch {
                                    snackbarHostState.showSnackbar("다운로드가 일시중지되었습니다. 잡 설정을 변경할 수 있어요.")
                                }
                            },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer
                            )
                        ) {
                            Icon(Icons.Default.Pause, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("전체 일시중지")
                        }
                    } else {
                        FilledTonalButton(
                            onClick = {
                                scope.launch {
                                    snackbarHostState.currentSnackbarData?.dismiss()
                                    if (jobs.any { it.isActive }) {
                                        WorkScheduler.triggerImmediateDownload(context)
                                        snackbarHostState.showSnackbar("동기화를 시작했어요")
                                    } else {
                                        snackbarHostState.showSnackbar("활성화된 잡이 없어요. 잡을 켜거나 추가해 주세요")
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("지금 동기화")
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            viewModel.cancelAllDownloads(context)
                            scope.launch {
                                snackbarHostState.showSnackbar("전체 다운로드 큐가 취소되었습니다.")
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Stop, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("전체 큐 취소")
                    }
                }
            }

            if (jobs.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Folder,
                            contentDescription = null,
                            modifier = Modifier.padding(bottom = 16.dp),
                            tint = MaterialTheme.colorScheme.outline
                        )
                        Text(
                            text = "등록된 다운로드 잡이 없습니다",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "오른쪽 아래 '+' 버튼을 눌러 WebDAV, SMB, FTP, SFTP 서버를 추가해 보세요.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        start = 16.dp, top = 16.dp, end = 16.dp, bottom = 88.dp
                    )
                ) {
                    items(jobs, key = { it.id }) { job ->
                        val pendingFlow = remember(job.id) { viewModel.getPendingTaskCountFlow(job.id) }
                        val pendingCount by pendingFlow.collectAsState(initial = 0)
                        val completedFlow = remember(job.id) { viewModel.getCompletedFileCountFlow(job.id) }
                        val completedCount by completedFlow.collectAsState(initial = 0)
                        val activeTaskFlow = remember(job.id) { viewModel.getActiveDownloadingTaskForJobFlow(job.id) }
                        val activeTask by activeTaskFlow.collectAsState(initial = null)

                        JobItemCard(
                            job = job,
                            pendingCount = pendingCount,
                            completedCount = completedCount,
                            activeTask = activeTask,
                            onToggleActive = { viewModel.toggleJobActive(job) },
                            onClick = { onNavigateToDetailJob(job.id) },
                            onEdit = { onNavigateToEditJob(job.id) },
                            onDelete = { viewModel.deleteJob(job) },
                            onCancelDownloads = {
                                viewModel.cancelJobDownloads(context, job)
                                scope.launch {
                                    snackbarHostState.showSnackbar("'${job.title}' 잡의 다운로드 큐가 취소되었습니다.")
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun JobItemCard(
    job: DownloadJobEntity,
    pendingCount: Int = 0,
    completedCount: Int = 0,
    activeTask: com.hyypucs.y2sync.data.model.DownloadTaskEntity? = null,
    onToggleActive: () -> Unit,
    onClick: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onCancelDownloads: () -> Unit = {}
) {
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showCancelConfirm by remember { mutableStateOf(false) }

    if (showCancelConfirm) {
        AlertDialog(
            onDismissRequest = { showCancelConfirm = false },
            title = { Text("다운로드 취소") },
            text = { Text("'${job.title}' 잡의 현재 대기 중인 모든 다운로드 태스크를 취소하시겠습니까? (이미 다운로드 완료된 파일은 유지됩니다)") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showCancelConfirm = false
                        onCancelDownloads()
                    }
                ) {
                    Text("대기 큐 취소", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCancelConfirm = false }) {
                    Text("닫기")
                }
            }
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("잡 삭제") },
            text = { Text("'${job.title}' 잡을 삭제하시겠습니까? 대기 중인 다운로드 작업은 취소되지만, 이미 다운로드된 파일은 그대로 유지됩니다.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        onDelete()
                    }
                ) {
                    Text("삭제", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("취소")
                }
            }
        )
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() },
        colors = CardDefaults.cardColors(
            containerColor = if (job.isActive) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
            else MaterialTheme.colorScheme.surface
        ),
        border = androidx.compose.foundation.BorderStroke(
            width = 1.dp,
            color = if (job.isActive) MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f)
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            job.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                            color = if (job.isActive) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                        Icon(
                            Icons.Default.ChevronRight,
                            contentDescription = "상세 보기",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.size(18.dp).padding(start = 2.dp)
                        )
                        if (!job.isActive) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                                )
                            ) {
                                Text(
                                    "일시중지",
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    if (pendingCount > 0 || completedCount > 0) {
                        val total = completedCount + pendingCount
                        val percent = if (total > 0) (completedCount * 100 / total) else 0
                        Text(
                            "완료 ${completedCount}개 / 총 ${total}개 (${percent}%)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                Switch(
                    checked = job.isActive,
                    onCheckedChange = { onToggleActive() },
                    modifier = Modifier.semantics {
                        contentDescription = "${job.title} 자동 동기화"
                    }
                )
            }
            activeTask?.let { task ->
                Spacer(modifier = Modifier.height(8.dp))
                val taskProgress = if (task.totalBytes > 0) task.downloadedBytes.toFloat() / task.totalBytes else 0f
                val taskPercent = (taskProgress * 100).toInt()
                val currentMb = "%.1f".format(task.downloadedBytes / (1024.0 * 1024.0))
                val totalMb = "%.1f".format(task.totalBytes / (1024.0 * 1024.0))
                Text(
                    text = "다운로드 중: ${EncodingUtils.sanitizeFileName(task.fileName)} ($currentMb / $totalMb MB, $taskPercent%)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.height(4.dp))
                LinearProgressIndicator(
                    progress = { taskProgress },
                    modifier = Modifier.fillMaxWidth().height(4.dp)
                )
            }

            Spacer(modifier = Modifier.height(8.dp))
            val detailColor = if (job.isActive) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }
            // 태그 칩 형태의 핵심 요약 정보 (Visual Clarity)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f)
                ) {
                    Text(
                        if (job.saveToMediaStore) "구글포토/갤러리" else "로컬 폴더",
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
                Surface(
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(6.dp),
                    color = if (!job.allowCellular) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                    else MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.6f)
                ) {
                    Text(
                        if (!job.allowCellular) "Wi-Fi 전용" else "셀룰러 허용",
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        color = if (!job.allowCellular) MaterialTheme.colorScheme.onPrimaryContainer
                        else MaterialTheme.colorScheme.onTertiaryContainer
                    )
                }
                Surface(
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Text(
                        if (job.autoScanIntervalMinutes > 0) "${job.autoScanIntervalMinutes}분 주기" else "수동",
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Text("경로: ${job.remotePath}", style = MaterialTheme.typography.bodySmall, color = detailColor)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (pendingCount > 0) {
                    TextButton(
                        onClick = { showCancelConfirm = true },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                    ) {
                        Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.padding(end = 4.dp))
                        Text("다운로드 취소")
                    }
                }
                IconButton(onClick = onEdit) {
                    Icon(Icons.Default.Edit, contentDescription = "잡 설정 편집")
                }
                IconButton(onClick = { showDeleteConfirm = true }) {
                    Icon(Icons.Default.Delete, contentDescription = "삭제")
                }
            }
        }
    }
}
