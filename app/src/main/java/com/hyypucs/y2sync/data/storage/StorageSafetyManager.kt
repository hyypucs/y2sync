package com.hyypucs.y2sync.data.storage

import android.content.Context
import android.os.Environment
import android.os.StatFs
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class StorageSafetyManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        // 기본 최소 보장 여유 공간: 1GB (1024 * 1024 * 1024 바이트)
        const val DEFAULT_MIN_FREE_SPACE_MB = 1024L
    }

    /**
     * 기기 내부/외부 저장소의 현재 사용 가능한 여유 바이트(Available Bytes)를 반환합니다.
     */
    fun getAvailableStorageBytes(): Long {
        return try {
            val path = Environment.getDataDirectory()
            val stat = StatFs(path.path)
            stat.availableBlocksLong * stat.blockSizeLong
        } catch (_: Exception) {
            // 실패 시 보수적으로 0 반환
            0L
        }
    }

    /**
     * 여유 공간을 MB 단위로 반환합니다.
     */
    fun getAvailableStorageMb(): Long {
        return getAvailableStorageBytes() / (1024 * 1024)
    }

    /**
     * 추가하려는 파일 크기를 고려했을 때, 최소 안전 여유 공간(기본 1GB 또는 잡 설정치)이
     * 유지되는지 사전 검증합니다.
     *
     * @param incomingBytes 다운로드하려는 파일 크기 (바이트)
     * @param minFreeSpaceMb 유지해야 하는 기기 최소 잔여 용량 (MB 단위)
     * @return 다운로드를 안전하게 진행할 수 있는지 여부
     */
    fun hasSafeStorageMargin(incomingBytes: Long, minFreeSpaceMb: Long = DEFAULT_MIN_FREE_SPACE_MB): Boolean {
        val requiredMarginBytes = (if (minFreeSpaceMb > 0) minFreeSpaceMb else DEFAULT_MIN_FREE_SPACE_MB) * 1024 * 1024
        val availableBytes = getAvailableStorageBytes()

        // (남은 용량 - 다운로드할 파일 크기)가 최소 안전 한도보다 커야 통과
        return (availableBytes - incomingBytes) >= requiredMarginBytes
    }
}
