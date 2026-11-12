package com.hyypucs.y2sync.ui.joblist

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.hyypucs.y2sync.data.model.DownloadJobEntity
import com.hyypucs.y2sync.worker.WorkScheduler

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JobListScreen(
    viewModel: JobListViewModel,
    onNavigateToAddJob: () -> Unit,
    onNavigateToEditJob: (Long) -> Unit,
    onNavigateToLogs: () -> Unit
) {
    val context = LocalContext.current
    val jobs by viewModel.jobs.collectAsState()
    val todayStats by viewModel.todayTotalStats.collectAsState()

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("y2sync 다운로드 잡") },
                actions = {
                    IconButton(onClick = onNavigateToLogs) {
                        Icon(Icons.Default.History, contentDescription = "동기화 이력 로그")
                    }
                    IconButton(onClick = { WorkScheduler.triggerImmediateDownload(context) }) {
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
            val totalCount = todayStats?.total_count ?: 0
            val totalMb = (todayStats?.total_bytes ?: 0L) / (1024 * 1024)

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
                        Text("오늘 다운로드 완료", style = MaterialTheme.typography.labelMedium)
                        Text("$totalCount 개", style = MaterialTheme.typography.titleLarge)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("모바일 데이터 소모", style = MaterialTheme.typography.labelMedium)
                        Text("$totalMb MB", style = MaterialTheme.typography.titleLarge)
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
                            imageVector = Icons.Default.Refresh,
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
                            text = "하단의 '+' 버튼을 눌러 WebDAV, SMB, FTP, SFTP 서버를 추가해 보세요.",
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
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp)
                ) {
                    items(jobs, key = { it.id }) { job ->
                        val pendingCount by viewModel.getPendingTaskCountFlow(job.id).collectAsState(initial = 0)
                        JobItemCard(
                            job = job,
                            pendingCount = pendingCount,
                            onToggleActive = { viewModel.toggleJobActive(job) },
                            onClick = { onNavigateToEditJob(job.id) },
                            onDelete = { viewModel.deleteJob(job) }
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
    onToggleActive: () -> Unit,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    var showDeleteConfirm by remember { mutableStateOf(false) }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("잡 삭제") },
            text = { Text("'${job.title}' 잡을 삭제하시겠습니까? 관련 다운로드 작업 큐도 함께 정리됩니다.") },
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
            .clickable { onClick() }
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(job.title, style = MaterialTheme.typography.titleMedium)
                    if (pendingCount > 0) {
                        Text(
                            "대기 큐: ${pendingCount}개 파일 다운로드 대기 중",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                Switch(checked = job.isActive, onCheckedChange = { onToggleActive() })
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text("원격 경로: ${job.remotePath}", style = MaterialTheme.typography.bodySmall)
            Text(
                "저장소: ${if (job.saveToMediaStore) "구글포토(Pictures/${job.mediaStoreSubfolder})" else "SAF 로컬 폴더"}",
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                "조건: ${if (job.wifiOnly) "Wi-Fi 전용" else "모바일 허용"} | 모니터링: ${if (job.autoScanIntervalMinutes > 0) "${job.autoScanIntervalMinutes}분 주기" else "수동"} | 잔여용량보장: ${job.minFreeStorageMb}MB | 자동삭제: ${if (job.autoDeleteHours > 0) "${job.autoDeleteHours}시간 후" else "영구보관"}",
                style = MaterialTheme.typography.bodySmall
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                IconButton(onClick = { showDeleteConfirm = true }) {
                    Icon(Icons.Default.Delete, contentDescription = "삭제")
                }
            }
        }
    }
}
