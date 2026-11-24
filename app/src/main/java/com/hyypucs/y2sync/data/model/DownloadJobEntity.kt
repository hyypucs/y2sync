package com.hyypucs.y2sync.data.model

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "download_jobs",
    foreignKeys = [
        ForeignKey(
            entity = WebDavServerEntity::class,
            parentColumns = ["id"],
            childColumns = ["server_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["server_id"])]
)
data class DownloadJobEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    @ColumnInfo(name = "server_id")
    val serverId: Long,
    @ColumnInfo(name = "title")
    val title: String,
    @ColumnInfo(name = "remote_path")
    val remotePath: String,
    @ColumnInfo(name = "local_tree_uri")
    val localTreeUri: String,
    @ColumnInfo(name = "save_to_mediastore")
    val saveToMediaStore: Boolean = false, // 구글포토 백업 연동용 MediaStore 저장 모드
    @ColumnInfo(name = "mediastore_subfolder")
    val mediaStoreSubfolder: String = "y2sync", // Pictures 하위 디렉토리명
    @ColumnInfo(name = "preserve_timestamp")
    val preserveTimestamp: Boolean = true, // 원본 파일 생성/수정 시간 유지 (기본 true: 갤러리/구글포토 타임라인 보존)
    @ColumnInfo(name = "wifi_daily_max_count")
    val wifiDailyMaxCount: Int = 1000, // Wi-Fi 일일 최대 다운로드 개수 (기본 1000개, 0 = 무제한)
    @ColumnInfo(name = "allow_cellular")
    val allowCellular: Boolean = false, // 4G/5G 모바일 데이터 다운로드 허용 여부 (기본 false: Wi-Fi 전용)
    @ColumnInfo(name = "cellular_daily_max_mb")
    val cellularDailyMaxMb: Long = 500L, // 모바일 일일 최대 트래픽 한도 (MB 단위, 기본 500MB, 0 = 무제한)
    @ColumnInfo(name = "cellular_daily_max_count")
    val cellularDailyMaxCount: Int = 100, // 모바일 일일 최대 다운로드 개수 (기본 100개, 0 = 무제한)
    @ColumnInfo(name = "min_free_storage_mb")
    val minFreeStorageMb: Long = 1024L, // 기기 최소 보장 잔여 용량 (기본 1024MB = 1GB)
    @ColumnInfo(name = "duplicate_strategy", defaultValue = "SKIP")
    val duplicateStrategy: String = "SKIP", // "SKIP" (로컬 존재 시 스킵 및 완료 처리) 또는 "OVERWRITE" (기존 파일 삭제 후 덮어쓰기)
    @ColumnInfo(name = "auto_delete_hours")
    val autoDeleteHours: Int = 48, // 0 = 삭제 안함 (기본 48시간 유예)
    @ColumnInfo(name = "auto_scan_interval_minutes")
    val autoScanIntervalMinutes: Int = 60, // 신규 파일 자동 모니터링/스캔 주기 (분 단위, 0 = 수동)
    @ColumnInfo(name = "execution_time_windows", defaultValue = "")
    val executionTimeWindows: String = "", // 허용 수행 시간대 목록 (쉼표 구분: "09:00-12:00,22:00-06:00", 비어있으면 상시 수행)
    @ColumnInfo(name = "file_time_condition", defaultValue = "")
    val fileTimeCondition: String = "", // 파일 수정시간 조건 ("", "FROM:<ms>", "TO:<ms>", "BETWEEN:<from>:<to>", 비어있으면 시간 상관없음)
    @ColumnInfo(name = "is_active")
    val isActive: Boolean = true,
    @ColumnInfo(name = "created_at")
    val createdAt: Long = System.currentTimeMillis()
)
