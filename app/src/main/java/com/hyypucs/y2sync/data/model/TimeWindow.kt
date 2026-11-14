package com.hyypucs.y2sync.data.model

import java.util.Calendar

data class TimeWindow(
    val startHour: Int,
    val startMinute: Int,
    val endHour: Int,
    val endMinute: Int
) {
    /**
     * HH:mm 포맷 문자열
     */
    fun format(): String =
        String.format("%02d:%02d-%02d:%02d", startHour, startMinute, endHour, endMinute)

    /**
     * 현재 시/분이 이 시간대(start ~ end)에 포함되는지 검사
     * 익일로 넘어가는 야간 시간대(예: 22:00 ~ 06:00)도 정확하게 지원
     */
    fun isInWindow(currentHour: Int, currentMinute: Int): Boolean {
        val curMinutes = currentHour * 60 + currentMinute
        val startMinutes = startHour * 60 + startMinute
        val endMinutes = endHour * 60 + endMinute

        return if (startMinutes <= endMinutes) {
            // 같은 날 구간 (예: 09:00 ~ 18:00)
            curMinutes in startMinutes..endMinutes
        } else {
            // 자정을 넘기는 구간 (예: 22:00 ~ 06:00)
            curMinutes >= startMinutes || curMinutes <= endMinutes
        }
    }

    companion object {
        fun parse(str: String): TimeWindow? {
            val parts = str.trim().split("-")
            if (parts.size != 2) return null
            val startParts = parts[0].trim().split(":")
            val endParts = parts[1].trim().split(":")
            if (startParts.size != 2 || endParts.size != 2) return null

            val sH = startParts[0].toIntOrNull() ?: return null
            val sM = startParts[1].toIntOrNull() ?: return null
            val eH = endParts[0].toIntOrNull() ?: return null
            val eM = endParts[1].toIntOrNull() ?: return null

            if (sH !in 0..23 || sM !in 0..59 || eH !in 0..23 || eM !in 0..59) return null
            return TimeWindow(sH, sM, eH, eM)
        }

        fun parseList(serialized: String?): List<TimeWindow> {
            if (serialized.isNullOrBlank()) return emptyList()
            return serialized.split(",")
                .mapNotNull { parse(it) }
        }

        fun serializeList(windows: List<TimeWindow>): String {
            return windows.joinToString(",") { it.format() }
        }

        fun isCurrentTimeInWindows(windows: List<TimeWindow>, calendar: Calendar = Calendar.getInstance()): Boolean {
            if (windows.isEmpty()) return true // 설정된 시간대가 없으면 항상 허용
            val curHour = calendar.get(Calendar.HOUR_OF_DAY)
            val curMinute = calendar.get(Calendar.MINUTE)
            return windows.any { it.isInWindow(curHour, curMinute) }
        }
    }
}
