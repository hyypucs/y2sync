package com.hyypucs.y2sync.data.network

import java.nio.charset.Charset
import java.nio.charset.StandardCharsets

object EncodingUtils {
    /**
     * ISO-8859-1(Latin-1) 또는 잘못된 제어 인코딩으로 인해
     * UTF-8 또는 EUC-KR/CP949 바이트가 글자 깨짐(Mojibake)으로 저장된 파일명을 온전한 한글로 복원합니다.
     */
    fun sanitizeFileName(raw: String): String {
        if (raw.isBlank()) return raw
        return try {
            val bytes = raw.toByteArray(StandardCharsets.ISO_8859_1)
            val restoredUtf8 = String(bytes, StandardCharsets.UTF_8)
            if (!restoredUtf8.contains('\uFFFD') && restoredUtf8 != raw) {
                return restoredUtf8
            }
            try {
                val restoredEuc = String(bytes, Charset.forName("EUC-KR"))
                if (!restoredEuc.contains('\uFFFD') && restoredEuc != raw) {
                    return restoredEuc
                }
            } catch (_: Exception) {}
            raw
        } catch (_: Exception) {
            raw
        }
    }
}
