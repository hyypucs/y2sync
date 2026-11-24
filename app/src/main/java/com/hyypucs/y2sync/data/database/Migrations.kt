package com.hyypucs.y2sync.data.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * v3 → v4: 다운로드 이력(downloaded_files)과 다운로드 태스크(download_tasks)의
 * 고유 기준을 remote_path 전역 고유에서 (job_id, remote_path) 잡 단위 고유로 변경한다.
 *
 * v3에서는 remote_path가 전역 고유였으므로 같은 경로의 중복 행이 존재할 수 없어,
 * 데이터 이동 없이 인덱스만 교체하면 안전하게 전환된다.
 * 인덱스 이름은 Room 기본 명명 규칙(index_<테이블>_<컬럼...>)을 따른다.
 */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("DROP INDEX IF EXISTS `index_downloaded_files_remote_path`")
        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_downloaded_files_job_id_remote_path` " +
                "ON `downloaded_files` (`job_id`, `remote_path`)"
        )
        db.execSQL("DROP INDEX IF EXISTS `index_download_tasks_remote_path`")
        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_download_tasks_job_id_remote_path` " +
                "ON `download_tasks` (`job_id`, `remote_path`)"
        )
    }
}

val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `daily_job_stats` ADD COLUMN `extra_download_count` INTEGER NOT NULL DEFAULT 0")
    }
}

val MIGRATION_7_8 = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `download_jobs` ADD COLUMN `duplicate_strategy` TEXT NOT NULL DEFAULT 'SKIP'")
    }
}

val MIGRATION_8_9 = object : Migration(8, 9) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `downloaded_files` ADD COLUMN `is_skipped` INTEGER NOT NULL DEFAULT 0")
    }
}

/**
 * v9 → v10: 기존 DB에 깨진 인코딩(Mojibake)으로 저장되어 있던
 * sync_logs, download_tasks, downloaded_files 테이블의 파일명을 한글로 일괄 정제 복원한다.
 */
val MIGRATION_9_10 = object : Migration(9, 10) {
    override fun migrate(db: SupportSQLiteDatabase) {
        // 1. sync_logs 마이그레이션
        val logCursor = db.query("SELECT id, file_name FROM sync_logs WHERE file_name IS NOT NULL AND file_name != ''")
        logCursor.use { cursor ->
            val idCol = cursor.getColumnIndex("id")
            val nameCol = cursor.getColumnIndex("file_name")
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val rawName = cursor.getString(nameCol)
                val cleanName = com.hyypucs.y2sync.data.network.EncodingUtils.sanitizeFileName(rawName)
                if (cleanName != rawName) {
                    db.execSQL("UPDATE sync_logs SET file_name = ? WHERE id = ?", arrayOf(cleanName, id))
                }
            }
        }

        // 2. download_tasks 마이그레이션
        val taskCursor = db.query("SELECT id, file_name FROM download_tasks WHERE file_name IS NOT NULL AND file_name != ''")
        taskCursor.use { cursor ->
            val idCol = cursor.getColumnIndex("id")
            val nameCol = cursor.getColumnIndex("file_name")
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val rawName = cursor.getString(nameCol)
                val cleanName = com.hyypucs.y2sync.data.network.EncodingUtils.sanitizeFileName(rawName)
                if (cleanName != rawName) {
                    db.execSQL("UPDATE download_tasks SET file_name = ? WHERE id = ?", arrayOf(cleanName, id))
                }
            }
        }

        // 3. downloaded_files 마이그레이션
        val fileCursor = db.query("SELECT id, file_name FROM downloaded_files WHERE file_name IS NOT NULL AND file_name != ''")
        fileCursor.use { cursor ->
            val idCol = cursor.getColumnIndex("id")
            val nameCol = cursor.getColumnIndex("file_name")
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val rawName = cursor.getString(nameCol)
                val cleanName = com.hyypucs.y2sync.data.network.EncodingUtils.sanitizeFileName(rawName)
                if (cleanName != rawName) {
                    db.execSQL("UPDATE downloaded_files SET file_name = ? WHERE id = ?", arrayOf(cleanName, id))
                }
            }
        }
    }
}

val MIGRATION_10_11 = object : Migration(10, 11) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `download_jobs` ADD COLUMN `execution_time_windows` TEXT NOT NULL DEFAULT ''")
    }
}

/**
 * v11 → v12: 다운로드 잡에 파일 수정시간 조건(file_time_condition) 컬럼을 추가한다.
 * 빈 문자열 = 시간 상관없음(ANY)이므로 기존 행은 마이그레이션 후에도 예전과 똑같이 동작한다.
 */
val MIGRATION_11_12 = object : Migration(11, 12) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `download_jobs` ADD COLUMN `file_time_condition` TEXT NOT NULL DEFAULT ''")
    }
}
