package com.hyypucs.y2sync.data.network

import java.nio.charset.StandardCharsets

object EncodingUtils {
    /**
     * ISO-8859-1(Latin-1) 또는 잘못된 제어 인코딩으로 인해
     * UTF-8 바이트가 글자 깨짐(Mojibake)으로 저장된 파일명을 복원합니다.
     */
    fun sanitizeFileName(raw: String): String {
        if (raw.isBlank()) return raw
        return try {
            // ISO-8859-1로 역인코딩하여 원본 바이트 배열 획득 시도
            val bytes = raw.toByteArray(StandardCharsets.ISO_8859_1)
            val restored = String(bytes, StandardCharsets.UTF_8)
            // UTF-8 디코딩 성공 시 원본 복원 (대체 문자 (0xFFFD)가 생기지 않은 경우)
            if (!restored.contains('\uFFFD') && restored != raw) {
                restored
            } else {
                raw
            }
        } catch (_: Exception) {
            raw
        }
    }
}
