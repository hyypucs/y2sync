package com.hyypucs.y2sync.worker

import java.text.SimpleDateFormat
import java.util.Locale

object RemoteTimeParser {
    fun parseRemoteLastModified(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        val numeric = raw.toLongOrNull()
        if (numeric != null) {
            return if (numeric < 100_000_000_000L) numeric * 1000L else numeric
        }
        try {
            val rfc = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss z", Locale.US).parse(raw)
            if (rfc != null) return rfc.time
        } catch (_: Exception) {}
        // ISO-8601: 오프셋/Z가 있으면 그 기준으로 해석한다. 이전에는 오프셋을 버리고
        // 기기 로컬 시각으로 읽어 KST 기기에서 9시간 어긋났다.
        try {
            return java.time.OffsetDateTime.parse(raw).toInstant().toEpochMilli()
        } catch (_: Exception) {}
        try {
            return java.time.Instant.parse(raw).toEpochMilli()
        } catch (_: Exception) {}
        try {
            val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).parse(raw)
            if (iso != null) return iso.time
        } catch (_: Exception) {}
        return null
    }
}
