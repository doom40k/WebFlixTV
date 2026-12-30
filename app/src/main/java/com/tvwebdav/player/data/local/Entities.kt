package com.tvwebdav.player.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.tvwebdav.player.domain.model.WebDavServer

@Entity(tableName = "webdav_servers")
data class ServerEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val name: String,
    val baseUrl: String,
    val username: String,
    val password: String,
    val trustSelfSignedCert: Boolean
) {
    fun toDomain(): WebDavServer = WebDavServer(
        id = id,
        name = name,
        baseUrl = baseUrl,
        username = username,
        password = password,
        trustSelfSignedCert = trustSelfSignedCert
    )

    companion object {
        fun fromDomain(server: WebDavServer): ServerEntity = ServerEntity(
            id = server.id,
            name = server.name.trim(),
            baseUrl = server.normalizedBaseUrl,
            username = server.username.trim(),
            password = server.password,
            trustSelfSignedCert = server.trustSelfSignedCert
        )
    }
}

@Entity(
    tableName = "watch_history",
    primaryKeys = ["serverId", "itemPath"]
)
data class WatchHistoryEntity(
    val serverId: Long,
    val itemPath: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAtMillis: Long
)
