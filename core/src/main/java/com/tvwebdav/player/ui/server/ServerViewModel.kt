package com.tvwebdav.player.ui.server

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.tvwebdav.player.AppContainer
import com.tvwebdav.player.data.lan.LanFormPayload
import com.tvwebdav.player.data.lan.LanInputServer
import com.tvwebdav.player.data.local.ServerEntity
import com.tvwebdav.player.domain.model.WebDavServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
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

data class LanInputUiState(
    val isRunning: Boolean = false,
    val qrUrl: String? = null,
    val displayAddress: String? = null,
    val isPhoneConnected: Boolean = false,
    val statusText: String = "用手机扫描二维码即可输入",
    val errorMessage: String? = null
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

    private val _lanInputState = MutableStateFlow(LanInputUiState())
    val lanInputState: StateFlow<LanInputUiState> = _lanInputState.asStateFlow()

    private val _autoConnectedServer = MutableSharedFlow<WebDavServer>(extraBufferCapacity = 1)
    val autoConnectedServer: SharedFlow<WebDavServer> = _autoConnectedServer.asSharedFlow()

    private val lanInputServer = LanInputServer(
        currentFormProvider = {
            val s = _formState.value
            LanFormPayload(
                name = s.name,
                baseUrl = s.baseUrl,
                username = s.username,
                password = s.password,
                trustSelfSignedCert = s.trustSelfSignedCert
            )
        },
        onPhoneConnected = {
            _lanInputState.update {
                it.copy(
                    isPhoneConnected = true,
                    statusText = "手机已连接 · 实时同步中"
                )
            }
        },
        onPayloadReceived = { payload ->
            viewModelScope.launch {
                _formState.update {
                    it.copy(
                        name = payload.name,
                        baseUrl = payload.baseUrl,
                        username = payload.username,
                        password = payload.password,
                        trustSelfSignedCert = payload.trustSelfSignedCert,
                        testMessage = if (payload.action == "sync") null else it.testMessage
                    )
                }
                _lanInputState.update {
                    it.copy(
                        isPhoneConnected = true,
                        statusText = when (payload.action) {
                            "save" -> "已收到手机提交，正在保存连接..."
                            "test" -> "已收到手机输入，正在测试连接..."
                            else -> "已从手机同步输入"
                        }
                    )
                }
                when (payload.action) {
                    "test" -> testConnection()
                    "save" -> saveServer { saved ->
                        _autoConnectedServer.tryEmit(saved)
                    }
                }
            }
        }
    )

    fun openAddServer(enableLanInput: Boolean = true) {
        _formState.value = ServerFormState()
        _showEditor.value = true
        if (enableLanInput) startLanInputServer()
    }

    fun openEditServer(server: WebDavServer, enableLanInput: Boolean = true) {
        _formState.value = ServerFormState(
            editingId = server.id,
            name = server.name,
            baseUrl = server.baseUrl,
            username = server.username,
            password = server.password,
            trustSelfSignedCert = server.trustSelfSignedCert
        )
        _showEditor.value = true
        if (enableLanInput) startLanInputServer()
    }

    fun closeEditor() {
        stopLanInputServer()
        _showEditor.value = false
    }

    fun restartLanInputServer() {
        if (_showEditor.value) {
            startLanInputServer()
        }
    }

    private fun startLanInputServer() {
        viewModelScope.launch(Dispatchers.IO) {
            val result = lanInputServer.start(viewModelScope)
            result.fold(
                onSuccess = { info ->
                    _lanInputState.value = LanInputUiState(
                        isRunning = true,
                        qrUrl = info.url,
                        displayAddress = "http://${info.hostIp}:${info.port}",
                        isPhoneConnected = false,
                        statusText = "等待手机扫码连接...",
                        errorMessage = null
                    )
                },
                onFailure = { err ->
                    _lanInputState.value = LanInputUiState(
                        isRunning = false,
                        qrUrl = null,
                        displayAddress = null,
                        isPhoneConnected = false,
                        statusText = "扫码输入暂不可用",
                        errorMessage = err.message ?: "无法启动局域网输入服务"
                    )
                }
            )
        }
    }

    private fun stopLanInputServer() {
        lanInputServer.stop()
        _lanInputState.value = LanInputUiState()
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
            stopLanInputServer()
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

    override fun onCleared() {
        super.onCleared()
        stopLanInputServer()
    }

    private fun buildCandidate(state: ServerFormState): WebDavServer? {
        var url = state.baseUrl
            .replace("\u200B", "")
            .replace("\uFEFF", "")
            .replace('：', ':')
            .replace('／', '/')
            .trim()
        // Fix accidental paste into pre-filled "http://" field (e.g. "http://http://..." or "http://https://...")
        url = url.replace(Regex("^(?i)https?://(https?://)"), "$1")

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
