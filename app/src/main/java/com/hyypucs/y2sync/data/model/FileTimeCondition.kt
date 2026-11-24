package com.hyypucs.y2sync.data.model

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 다운로드 잡의 파일 수정시간 조건.
 *
 * 기준 시각은 원격 파일 목록 모델([com.hyypucs.y2sync.data.network.WebDavResource.lastModified])이
 * 프로토콜 공통으로 제공하는 마지막 수정 시각이며, [com.hyypucs.y2sync.worker.RemoteTimeParser]가
 * UTC epoch millis로 정규화한 값과 비교한다. WebDAV getlastmodified에만 의존하지 않는다.
 * 프로토콜별 원천과 정밀도는 다음과 같다.
 * - WebDAV: PROPFIND getlastmodified (RFC 1123, GMT, 초 단위). 항목이 없으면 null.
 * - FTP: LIST 타임스탬프 (분 단위, 타임존 정보 없음 — 기기 로컬 시간대로 해석될 수 있음). 없으면 null.
 * - SFTP: attrs.mTime (epoch 초, 초 단위, 타임존 없음).
 * - SMB: lastWriteTime (FILETIME → epoch ms, 밀리초 단위, 타임존 없음).
 *
 * 비교는 양쪽 끝 포함(>= from, <= to)이며, UI 입력은 기기 로컬 시간으로 받아 UTC instant로 변환해 저장한다.
 * 직렬화는 [DownloadJobEntity.fileTimeCondition] 한 컬럼에 저장한다. 빈 문자열 = ANY(기존 동작 유지).
 */
enum class FileTimeMode {
    ANY, FROM, TO, BETWEEN
}

data class FileTimeCondition(
    val mode: FileTimeMode = FileTimeMode.ANY,
    /** 포함 하한 (UTC epoch ms). FROM/BETWEEN에서 사용. null이면 하한 없음. */
    val fromMillis: Long? = null,
    /** 포함 상한 (UTC epoch ms). TO/BETWEEN에서 사용. null이면 상한 없음. */
    val toMillis: Long? = null
) {
    /**
     * 원격 파일 수정 시각(epoch ms)이 조건에 맞는지 검사한다.
     * - ANY: 시간 정보가 없어도 항상 true.
     * - 조건이 걸린 모드(FROM/TO/BETWEEN)에서 파일 시간이 null(서버가 제공하지 않거나 파싱 실패)이면
     *   false — 시간 조건을 만족하는지 판단할 수 없는 파일은 다운로드 대상에서 제외한다.
     *   이는 preserveTimestamp의 관대한 처리(시간이 없어도 다운로드는 진행)와 다르다. 그쪽은 시간 정보가
     *   꾸밈 속성(로컬 파일 날짜 보존)이지만, 여기는 시간 자체가 필터 기준이라 판단 불가 파일을
     *   포함시키면 사용자가 지정한 범위를 조용히 어기게 된다.
     */
    fun matches(fileTimeMillis: Long?): Boolean {
        if (mode == FileTimeMode.ANY) return true
        if (fileTimeMillis == null) return false
        if (fromMillis != null && fileTimeMillis < fromMillis) return false
        if (toMillis != null && fileTimeMillis > toMillis) return false
        return true
    }

    /**
     * DB 저장용 직렬화. ANY는 빈 문자열(기존 행·기본값과 동일)이다.
     * 필수 경계가 없는 모순된 상태는 ANY로 저장해 기존 동작으로 되돌린다.
     */
    fun serialize(): String = when (mode) {
        FileTimeMode.ANY -> ""
        FileTimeMode.FROM -> fromMillis?.let { "FROM:$it" } ?: ""
        FileTimeMode.TO -> toMillis?.let { "TO:$it" } ?: ""
        FileTimeMode.BETWEEN -> if (fromMillis != null && toMillis != null) {
            "BETWEEN:$fromMillis:$toMillis"
        } else {
            ""
        }
    }

    /** 로그·UI 요약용 표시 문자열 (날짜·시간은 기기 로컬 시간). */
    fun describe(): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
        fun f(ms: Long) = fmt.format(Date(ms))
        return when (mode) {
            FileTimeMode.ANY -> "파일 시간: 상관없음"
            FileTimeMode.FROM -> "파일 시간: ${fromMillis?.let { f(it) } ?: "?"} 이후"
            FileTimeMode.TO -> "파일 시간: ${toMillis?.let { f(it) } ?: "?"} 이전"
            FileTimeMode.BETWEEN -> "파일 시간: ${fromMillis?.let { f(it) } ?: "?"} ~ ${toMillis?.let { f(it) } ?: "?"}"
        }
    }

    companion object {
        /**
         * 직렬화된 조건을 파싱한다. 빈 문자열·null·알 수 없는 형식·숫자 파싱 실패는
         * ANY로 되돌려 기존 잡이 예전과 똑같이 동작하게 한다.
         * BETWEEN에서 from > to로 저장된 경우(편집기에서는 저장 시 차단되므로 기존/손상 데이터에서만
         * 발생)에는 두 경계를 교환해 사용자가 고른 날짜 범위를 유지한다.
         */
        fun parse(raw: String?): FileTimeCondition {
            if (raw.isNullOrBlank()) return FileTimeCondition()
            val parts = raw.trim().split(":")
            return when (parts[0].uppercase()) {
                "FROM" -> {
                    val from = parts.getOrNull(1)?.toLongOrNull() ?: return FileTimeCondition()
                    FileTimeCondition(FileTimeMode.FROM, fromMillis = from)
                }
                "TO" -> {
                    val to = parts.getOrNull(1)?.toLongOrNull() ?: return FileTimeCondition()
                    FileTimeCondition(FileTimeMode.TO, toMillis = to)
                }
                "BETWEEN" -> {
                    val from = parts.getOrNull(1)?.toLongOrNull() ?: return FileTimeCondition()
                    val to = parts.getOrNull(2)?.toLongOrNull() ?: return FileTimeCondition()
                    if (from <= to) {
                        FileTimeCondition(FileTimeMode.BETWEEN, from, to)
                    } else {
                        FileTimeCondition(FileTimeMode.BETWEEN, to, from)
                    }
                }
                else -> FileTimeCondition()
            }
        }
    }
}
