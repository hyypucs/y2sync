package com.hyypucs.y2sync.data.model

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "webdav_servers")
data class WebDavServerEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "protocol")
    val protocol: String = "WEBDAV", // WEBDAV, SMB, FTP, SFTP
    @ColumnInfo(name = "base_url")
    val baseUrl: String, // 호스트 또는 URL
    @ColumnInfo(name = "port")
    val port: Int = 0, // 0 = 프로토콜 기본 포트 사용
    @ColumnInfo(name = "root_path")
    val rootPath: String = "/", // WebDAV 루트 또는 SMB 공유명(Share Name)
    @ColumnInfo(name = "username")
    val username: String,
    @ColumnInfo(name = "created_at")
    val createdAt: Long = System.currentTimeMillis()
)
