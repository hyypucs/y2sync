package com.hyypucs.y2sync.data.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.hyypucs.y2sync.data.model.WebDavServerEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface WebDavServerDao {
    @Query("SELECT * FROM webdav_servers ORDER BY id DESC")
    fun getAllServersFlow(): Flow<List<WebDavServerEntity>>

    @Query("SELECT * FROM webdav_servers WHERE id = :id")
    suspend fun getServerById(id: Long): WebDavServerEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertServer(server: WebDavServerEntity): Long

    @Update
    suspend fun updateServer(server: WebDavServerEntity)

    @Delete
    suspend fun deleteServer(server: WebDavServerEntity)
}
