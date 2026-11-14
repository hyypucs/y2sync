package com.hyypucs.y2sync.ui.jobedit

import android.app.TimePickerDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.hyypucs.y2sync.data.model.TimeWindow

@Composable
fun ExecutionTimeWindowSection(
    timeWindows: List<String>,
    onAddWindow: (String) -> Unit,
    onUpdateWindow: (Int, String) -> Unit,
    onRemoveWindow: (Int) -> Unit
) {
    val context = LocalContext.current

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Schedule,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "수행 허용 시간대 설정",
                        style = MaterialTheme.typography.titleMedium
                    )
                }
                OutlinedButton(
                    onClick = { onAddWindow("00:00-06:00") },
                    contentPadding = ButtonDefaults.ContentPadding
                ) {
                    Icon(Icons.Default.Add, contentDescription = "추가", modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("시간대 +")
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = if (timeWindows.isEmpty()) {
                    "설정된 시간대가 없으면 24시간 언제든 동기화가 수행됩니다. 시간대를 추가하면 지정된 시간 범위 내에서만 다운로드가 진행됩니다."
                } else {
                    "아래 지정된 시간 범위 내에서만 백그라운드 동기화가 작동합니다. (야간 시간대 예: 23:00~06:00 지원)"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (timeWindows.isNotEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                timeWindows.forEachIndexed { index, windowStr ->
                    val parsed = TimeWindow.parse(windowStr) ?: TimeWindow(0, 0, 6, 0)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    TimePickerDialog(
                                        context,
                                        { _, hour, minute ->
                                            val updated = TimeWindow(hour, minute, parsed.endHour, parsed.endMinute)
                                            onUpdateWindow(index, updated.format())
                                        },
                                        parsed.startHour,
                                        parsed.startMinute,
                                        true
                                    ).show()
                                }
                            ) {
                                Text(String.format("%02d:%02d", parsed.startHour, parsed.startMinute))
                            }

                            Text(
                                text = " ~ ",
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.padding(horizontal = 6.dp)
                            )

                            OutlinedButton(
                                onClick = {
                                    TimePickerDialog(
                                        context,
                                        { _, hour, minute ->
                                            val updated = TimeWindow(parsed.startHour, parsed.startMinute, hour, minute)
                                            onUpdateWindow(index, updated.format())
                                        },
                                        parsed.endHour,
                                        parsed.endMinute,
                                        true
                                    ).show()
                                }
                            ) {
                                Text(String.format("%02d:%02d", parsed.endHour, parsed.endMinute))
                            }
                        }

                        IconButton(
                            onClick = { onRemoveWindow(index) }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "삭제",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }
    }
}
