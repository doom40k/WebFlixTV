package com.tvwebdav.player.ui.browser

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.tvwebdav.player.AppContainer
import com.tvwebdav.player.domain.model.DirectoryNavigationStack
import com.tvwebdav.player.domain.model.DirectorySnapshot
import com.tvwebdav.player.domain.model.MediaItem
import com.tvwebdav.player.domain.model.MediaType
import com.tvwebdav.player.domain.model.SortField
import com.tvwebdav.player.domain.model.SortOrder
import com.tvwebdav.player.domain.model.ViewMode
import com.tvwebdav.player.domain.model.WatchProgress
import com.tvwebdav.player.domain.model.WebDavServer
import com.tvwebdav.player.domain.util.MediaItemSorter
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

data class PendingRestoreTarget(
    val token: Long,
    val targetItemPath: String?,
    val fallbackIndex: Int = 0,
    val fallbackOffset: Int = 0
)

data class BrowserUiState(
    val server: WebDavServer? = null,
    val currentPath: String = "/",
    val items: List<MediaItem> = emptyList(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val viewMode: ViewMode = ViewMode.CARD,
    val sortField: SortField = SortField.NAME,
    val sortOrder: SortOrder = SortOrder.ASC,
    val canNavigateBack: Boolean = false,
    val focusedItem: MediaItem? = null,
    val watchProgressMap: Map<String, WatchProgress> = emptyMap(),
    val pendingRestoreTarget: PendingRestoreTarget? = null
)

class BrowserViewModel(
    private val container: AppContainer
) : ViewModel() {

    private val _uiState = MutableStateFlow(BrowserUiState())
    val uiState: StateFlow<BrowserUiState> = _uiState.asStateFlow()

    private val navigationStack = DirectoryNavigationStack()
    private val restoreTokenGenerator = AtomicLong(0L)

    // In-memory LRU directory cache (20 directories) so returning to parent directories
    // renders instantaneously with zero network flicker before restoring focus.
    private val directoryCache = object : LinkedHashMap<String, List<MediaItem>>(24, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<MediaItem>>?): Boolean {
            return size > MAX_CACHED_DIRECTORIES
        }
    }

    private var rawCurrentItems: List<MediaItem> = emptyList()
    private var loadJob: Job? = null
    private var watchHistoryJob: Job? = null

    init {
        observePreferences()
    }

    private fun observePreferences() {
        viewModelScope.launch {
            container.userPreferences.preferencesFlow.collectLatest { prefs ->
                _uiState.update { state ->
                    val needsResort = state.sortField != prefs.sortField || state.sortOrder != prefs.sortOrder
                    val resorted = if (needsResort) {
                        MediaItemSorter.sort(rawCurrentItems, prefs.sortField, prefs.sortOrder)
                    } else {
                        state.items
                    }
                    state.copy(
                        viewMode = prefs.viewMode,
                        sortField = prefs.sortField,
                        sortOrder = prefs.sortOrder,
                        items = resorted
                    )
                }
            }
        }
    }

    fun attachServer(server: WebDavServer) {
        val currentServer = _uiState.value.server
        if (currentServer == server) {
            return
        }
        navigationStack.clear()
        directoryCache.clear()
        rawCurrentItems = emptyList()

        observeWatchHistory(server.id)

        _uiState.update {
            it.copy(
                server = server,
                currentPath = server.rootPath,
                items = emptyList(),
                focusedItem = null,
                canNavigateBack = false,
                errorMessage = null,
                pendingRestoreTarget = null
            )
        }
        loadDirectory(server = server, path = server.rootPath, forceRefresh = false, restoreTarget = null)
    }

    private fun observeWatchHistory(serverId: Long) {
        watchHistoryJob?.cancel()
        watchHistoryJob = viewModelScope.launch {
            container.watchHistoryDao.observeForServer(serverId).collectLatest { rows ->
                val map = rows.associate { entity ->
                    entity.itemPath to WatchProgress(
                        serverId = entity.serverId,
                        itemPath = entity.itemPath,
                        positionMs = entity.positionMs,
                        durationMs = entity.durationMs,
                        updatedAtMillis = entity.updatedAtMillis
                    )
                }
                _uiState.update { it.copy(watchProgressMap = map) }
            }
        }
    }

    fun onItemFocused(item: MediaItem) {
        if (_uiState.value.focusedItem?.path != item.path) {
            _uiState.update { it.copy(focusedItem = item) }
        }
    }

    /**
     * Snapshots the current directory's focused item and scroll offset onto the navigation
     * stack before opening a subfolder, guaranteeing lossless focus recovery on BACK.
     */
    fun openFolder(
        folder: MediaItem,
        firstVisibleIndex: Int,
        firstVisibleOffset: Int
    ) {
        val server = _uiState.value.server ?: return
        navigationStack.push(
            DirectorySnapshot(
                path = _uiState.value.currentPath,
                focusedItemPath = folder.path,
                firstVisibleIndex = firstVisibleIndex,
                firstVisibleOffset = firstVisibleOffset
            )
        )
        loadDirectory(
            server = server,
            path = folder.path,
            forceRefresh = false,
            restoreTarget = PendingRestoreTarget(
                token = restoreTokenGenerator.incrementAndGet(),
                targetItemPath = null,
                fallbackIndex = 0,
                fallbackOffset = 0
            )
        )
    }

    /**
     * Navigates back to the parent directory and schedules exact scroll + focus restoration.
     * Returns true if handled internally, false if already at the server root.
     */
    fun navigateBack(): Boolean {
        val server = _uiState.value.server ?: return false
        val snapshot = navigationStack.pop() ?: return false
        val restore = PendingRestoreTarget(
            token = restoreTokenGenerator.incrementAndGet(),
            targetItemPath = snapshot.focusedItemPath,
            fallbackIndex = snapshot.firstVisibleIndex,
            fallbackOffset = snapshot.firstVisibleOffset
        )
        loadDirectory(
            server = server,
            path = snapshot.path,
            forceRefresh = false,
            restoreTarget = restore
        )
        return true
    }

    fun refreshCurrentDirectory() {
        val state = _uiState.value
        val server = state.server ?: return
        val restore = state.focusedItem?.path?.let {
            PendingRestoreTarget(
                token = restoreTokenGenerator.incrementAndGet(),
                targetItemPath = it
            )
        }
        loadDirectory(
            server = server,
            path = state.currentPath,
            forceRefresh = true,
            restoreTarget = restore
        )
    }

    fun toggleViewMode() {
        val state = _uiState.value
        val nextMode = if (state.viewMode == ViewMode.CARD) ViewMode.LIST else ViewMode.CARD
        val focusedPath = state.focusedItem?.path
        _uiState.update {
            it.copy(
                viewMode = nextMode,
                pendingRestoreTarget = focusedPath?.let { path ->
                    PendingRestoreTarget(
                        token = restoreTokenGenerator.incrementAndGet(),
                        targetItemPath = path
                    )
                }
            )
        }
        viewModelScope.launch {
            container.userPreferences.setViewMode(nextMode)
        }
    }

    fun selectSortField(field: SortField) {
        val state = _uiState.value
        val nextOrder = if (state.sortField == field) {
            if (state.sortOrder == SortOrder.ASC) SortOrder.DESC else SortOrder.ASC
        } else {
            if (field == SortField.DATE) SortOrder.DESC else SortOrder.ASC
        }
        val focusedPath = state.focusedItem?.path
        val sorted = MediaItemSorter.sort(rawCurrentItems, field, nextOrder)
        _uiState.update {
            it.copy(
                sortField = field,
                sortOrder = nextOrder,
                items = sorted,
                pendingRestoreTarget = focusedPath?.let { path ->
                    PendingRestoreTarget(
                        token = restoreTokenGenerator.incrementAndGet(),
                        targetItemPath = path
                    )
                }
            )
        }
        viewModelScope.launch {
            container.userPreferences.setSort(field, nextOrder)
        }
    }

    /**
     * Called when returning from the full-screen image viewer or video player so the
     * browser grid/list focuses the exact item the user finished viewing.
     */
    fun syncFocusToItem(itemPath: String) {
        val matched = _uiState.value.items.firstOrNull { it.path == itemPath }
        _uiState.update {
            it.copy(
                focusedItem = matched ?: it.focusedItem,
                pendingRestoreTarget = PendingRestoreTarget(
                    token = restoreTokenGenerator.incrementAndGet(),
                    targetItemPath = itemPath
                )
            )
        }
    }

    fun consumePendingRestore(token: Long) {
        _uiState.update { state ->
            if (state.pendingRestoreTarget?.token == token) {
                state.copy(pendingRestoreTarget = null)
            } else {
                state
            }
        }
    }

    fun getSiblingVideos(): List<MediaItem> {
        return _uiState.value.items.filter { it.type == MediaType.VIDEO }
    }

    fun getSiblingAudios(): List<MediaItem> {
        return _uiState.value.items.filter { it.type == MediaType.AUDIO }
    }

    fun getSiblingImages(): List<MediaItem> {
        return _uiState.value.items.filter { it.type == MediaType.IMAGE }
    }

    private fun loadDirectory(
        server: WebDavServer,
        path: String,
        forceRefresh: Boolean,
        restoreTarget: PendingRestoreTarget?
    ) {
        loadJob?.cancel()
        val normalizedPath = WebDavServer.ensureDirectorySlashes(path)
        val cacheKey = "${server.id}:$normalizedPath"

        if (!forceRefresh) {
            val cached = directoryCache[cacheKey]
            if (cached != null) {
                rawCurrentItems = cached
                val state = _uiState.value
                val sorted = MediaItemSorter.sort(cached, state.sortField, state.sortOrder)
                val targetFocus = restoreTarget?.targetItemPath?.let { targetPath ->
                    sorted.firstOrNull { it.path == targetPath }
                } ?: sorted.firstOrNull()

                _uiState.update {
                    it.copy(
                        currentPath = normalizedPath,
                        items = sorted,
                        isLoading = false,
                        errorMessage = null,
                        canNavigateBack = navigationStack.canPop(),
                        focusedItem = targetFocus,
                        pendingRestoreTarget = restoreTarget
                    )
                }
                return
            }
        }

        _uiState.update {
            it.copy(
                currentPath = normalizedPath,
                isLoading = true,
                errorMessage = null,
                canNavigateBack = navigationStack.canPop()
            )
        }

        loadJob = viewModelScope.launch {
            val result = container.webDavClient.listDirectory(server, normalizedPath)
            result.fold(
                onSuccess = { fetched ->
                    directoryCache[cacheKey] = fetched
                    rawCurrentItems = fetched
                    val current = _uiState.value
                    val sorted = MediaItemSorter.sort(fetched, current.sortField, current.sortOrder)
                    val targetFocus = restoreTarget?.targetItemPath?.let { targetPath ->
                        sorted.firstOrNull { it.path == targetPath }
                    } ?: sorted.firstOrNull()

                    _uiState.update {
                        it.copy(
                            items = sorted,
                            isLoading = false,
                            errorMessage = null,
                            focusedItem = targetFocus,
                            pendingRestoreTarget = restoreTarget ?: PendingRestoreTarget(
                                token = restoreTokenGenerator.incrementAndGet(),
                                targetItemPath = targetFocus?.path,
                                fallbackIndex = 0,
                                fallbackOffset = 0
                            )
                        )
                    }
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = error.message ?: "加载目录失败"
                        )
                    }
                }
            )
        }
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return BrowserViewModel(container) as T
        }
    }

    companion object {
        private const val MAX_CACHED_DIRECTORIES = 20
    }
}
