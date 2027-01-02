package com.tvwebdav.player.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ServerDao {
    @Query("SELECT * FROM webdav_servers ORDER BY id ASC")
    fun observeAll(): Flow<List<ServerEntity>>

    @Query("SELECT * FROM webdav_servers WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): ServerEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ServerEntity): Long

    @Delete
    suspend fun delete(entity: ServerEntity)

    @Query("DELETE FROM webdav_servers WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface WatchHistoryDao {
    @Query("SELECT * FROM watch_history WHERE serverId = :serverId")
    fun observeForServer(serverId: Long): Flow<List<WatchHistoryEntity>>

    @Query("SELECT * FROM watch_history WHERE serverId = :serverId AND itemPath = :itemPath LIMIT 1")
    suspend fun getProgress(serverId: Long, itemPath: String): WatchHistoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: WatchHistoryEntity)

    @Query("DELETE FROM watch_history WHERE serverId = :serverId AND itemPath = :itemPath")
    suspend fun delete(serverId: Long, itemPath: String)

    @Query("DELETE FROM watch_history WHERE serverId = :serverId")
    suspend fun clearForServer(serverId: Long)
}
