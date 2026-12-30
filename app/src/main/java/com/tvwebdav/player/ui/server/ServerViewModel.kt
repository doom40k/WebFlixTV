package com.tvwebdav.player.ui.server

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.tvwebdav.player.AppContainer
import com.tvwebdav.player.data.local.ServerEntity
import com.tvwebdav.player.domain.model.WebDavServer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ServerFormState(
    val editingId: Long = 0L,
    val name: String = "",
    val baseUrl: String = "http://",
    val username: String = "",
    val password: String = "",
    val trustSelfSignedCert: Boolean = true,
    val isTesting: Boolean = false,
    val testMessage: String? = null,
    val testSuccess: Boolean? = null
)

class ServerViewModel(
    private val container: AppContainer
) : ViewModel() {

    val servers: StateFlow<List<WebDavServer>> = container.serverDao
        .observeAll()
        .map { list -> list.map { it.toDomain() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _formState = MutableStateFlow(ServerFormState())
    val formState: StateFlow<ServerFormState> = _formState.asStateFlow()

    private val _showEditor = MutableStateFlow(false)
    val showEditor: StateFlow<Boolean> = _showEditor.asStateFlow()

    fun openAddServer() {
        _formState.value = ServerFormState()
        _showEditor.value = true
    }

    fun openEditServer(server: WebDavServer) {
        _formState.value = ServerFormState(
            editingId = server.id,
            name = server.name,
            baseUrl = server.baseUrl,
            username = server.username,
            password = server.password,
            trustSelfSignedCert = server.trustSelfSignedCert
        )
        _showEditor.value = true
    }

    fun closeEditor() {
        _showEditor.value = false
    }

    fun updateName(value: String) = _formState.update { it.copy(name = value, testMessage = null) }
    fun updateBaseUrl(value: String) = _formState.update { it.copy(baseUrl = value, testMessage = null) }
    fun updateUsername(value: String) = _formState.update { it.copy(username = value, testMessage = null) }
    fun updatePassword(value: String) = _formState.update { it.copy(password = value, testMessage = null) }
    fun updateTrustSelfSigned(value: Boolean) = _formState.update { it.copy(trustSelfSignedCert = value) }

    fun testConnection() {
        val current = _formState.value
        val candidate = buildCandidate(current)
        if (candidate == null) {
            _formState.update {
                it.copy(testSuccess = false, testMessage = "请输入有效的 http:// 或 https:// WebDAV 地址")
            }
            return
        }

        viewModelScope.launch {
            _formState.update { it.copy(isTesting = true, testMessage = "正在测试连接...", testSuccess = null) }
            val result = container.webDavClient.testConnection(candidate)
            result.fold(
                onSuccess = {
                    _formState.update {
                        it.copy(isTesting = false, testSuccess = true, testMessage = "连接成功！WebDAV 服务可用")
                    }
                },
                onFailure = { error ->
                    _formState.update {
                        it.copy(
                            isTesting = false,
                            testSuccess = false,
                            testMessage = error.message ?: "连接失败"
                        )
                    }
                }
            )
        }
    }

    fun saveServer(onSaved: (WebDavServer) -> Unit) {
        val current = _formState.value
        val candidate = buildCandidate(current)
        if (candidate == null) {
            _formState.update {
                it.copy(testSuccess = false, testMessage = "请输入有效的 WebDAV 地址")
            }
            return
        }

        viewModelScope.launch {
            val savedId = container.serverDao.upsert(ServerEntity.fromDomain(candidate))
            val saved = candidate.copy(id = if (candidate.id != 0L) candidate.id else savedId)
            container.webDavClient.clearCachedClients()
            container.userPreferences.setLastServerId(saved.id)
            _showEditor.value = false
            onSaved(saved)
        }
    }

    fun deleteServer(server: WebDavServer) {
        viewModelScope.launch {
            container.serverDao.deleteById(server.id)
            container.watchHistoryDao.clearForServer(server.id)
            container.webDavClient.clearCachedClients()
        }
    }

    fun selectServer(server: WebDavServer, onSelected: (WebDavServer) -> Unit) {
        viewModelScope.launch {
            container.userPreferences.setLastServerId(server.id)
            onSelected(server)
        }
    }

    private fun buildCandidate(state: ServerFormState): WebDavServer? {
        val url = state.baseUrl.trim()
        if (!url.startsWith("http://", ignoreCase = true) &&
            !url.startsWith("https://", ignoreCase = true)
        ) {
            return null
        }
        val resolvedName = state.name.trim().ifEmpty {
            url.substringAfter("://").substringBefore("/")
        }
        return WebDavServer(
            id = state.editingId,
            name = resolvedName,
            baseUrl = url,
            username = state.username.trim(),
            password = state.password,
            trustSelfSignedCert = state.trustSelfSignedCert
        )
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ServerViewModel(container) as T
        }
    }
}
