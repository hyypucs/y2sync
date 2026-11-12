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
