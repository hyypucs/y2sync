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
        try {
            val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).parse(raw)
            if (iso != null) return iso.time
        } catch (_: Exception) {}
        return null
    }
}
