package com.hyypucs.y2sync.ui.jobedit

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.hyypucs.y2sync.data.model.FileTimeMode
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun FileTimeConditionSection(
    mode: FileTimeMode,
    fromMillis: Long?,
    toMillis: Long?,
    onModeChange: (FileTimeMode) -> Unit,
    onFromChange: (Long) -> Unit,
    onToChange: (Long) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.DateRange,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "파일 시간 조건",
                    style = MaterialTheme.typography.titleMedium
                )
            }

            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = when (mode) {
                    FileTimeMode.ANY -> "파일 수정 시간과 관계없이 모든 파일을 다운로드합니다."
                    FileTimeMode.FROM -> "지정한 날짜·시간 이후에 수정된 파일만 다운로드합니다."
                    FileTimeMode.TO -> "지정한 날짜·시간 이전에 수정된 파일만 다운로드합니다."
                    FileTimeMode.BETWEEN -> "지정한 범위 안에 수정된 파일만 다운로드합니다. 시작과 끝 시각을 모두 포함합니다."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "기준은 서버 파일의 마지막 수정 시각이며, 입력한 날짜·시간은 기기 로컬 시간으로 해석합니다. 서버가 수정 시간을 제공하지 않는 파일은 조건이 있을 때 다운로드하지 않습니다.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // 라벨은 사용자가 지시한 4가지 경우와 1:1로 대응한다.
                val modes = listOf(
                    FileTimeMode.ANY to "상관없음",
                    FileTimeMode.FROM to "이후부터",
                    FileTimeMode.TO to "이전까지",
                    FileTimeMode.BETWEEN to "범위 지정"
                )
                modes.forEach { (m, label) ->
                    FilterChip(
                        selected = mode == m,
                        onClick = { onModeChange(m) },
                        label = { Text(label) }
                    )
                }
            }

            if (mode == FileTimeMode.FROM || mode == FileTimeMode.BETWEEN) {
                Spacer(modifier = Modifier.height(10.dp))
                DateTimeBoundPicker(
                    label = "부터",
                    millis = fromMillis,
                    onChange = onFromChange
                )
            }
            if (mode == FileTimeMode.TO || mode == FileTimeMode.BETWEEN) {
                Spacer(modifier = Modifier.height(10.dp))
                DateTimeBoundPicker(
                    label = "까지",
                    millis = toMillis,
                    onChange = onToChange
                )
            }
        }
    }
}

/**
 * 날짜 버튼 + 시간 버튼으로 경계 시각 하나를 고른다.
 * millis가 null이면 오늘 00:00을 표시만 하고, 날짜나 시간을 고르면 그 값이 저장된다.
 */
@Composable
private fun DateTimeBoundPicker(
    label: String,
    millis: Long?,
    onChange: (Long) -> Unit
) {
    val context = LocalContext.current
    val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
    val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
    val displayMillis = millis ?: Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(end = 8.dp)
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(
                onClick = {
                    val cal = Calendar.getInstance().apply { timeInMillis = displayMillis }
                    DatePickerDialog(
                        context,
                        { _, year, month, day ->
                            val updated = Calendar.getInstance().apply {
                                timeInMillis = displayMillis
                                set(Calendar.YEAR, year)
                                set(Calendar.MONTH, month)
                                set(Calendar.DAY_OF_MONTH, day)
                            }
                            onChange(updated.timeInMillis)
                        },
                        cal.get(Calendar.YEAR),
                        cal.get(Calendar.MONTH),
                        cal.get(Calendar.DAY_OF_MONTH)
                    ).show()
                }
            ) {
                Text(dateFormat.format(Date(displayMillis)))
            }
            Spacer(modifier = Modifier.width(8.dp))
            OutlinedButton(
                onClick = {
                    val cal = Calendar.getInstance().apply { timeInMillis = displayMillis }
                    TimePickerDialog(
                        context,
                        { _, hour, minute ->
                            val updated = Calendar.getInstance().apply {
                                timeInMillis = displayMillis
                                set(Calendar.HOUR_OF_DAY, hour)
                                set(Calendar.MINUTE, minute)
                                set(Calendar.SECOND, 0)
                                set(Calendar.MILLISECOND, 0)
                            }
                            onChange(updated.timeInMillis)
                        },
                        cal.get(Calendar.HOUR_OF_DAY),
                        cal.get(Calendar.MINUTE),
                        true
                    ).show()
                }
            ) {
                Text(timeFormat.format(Date(displayMillis)))
            }
        }
    }
}
