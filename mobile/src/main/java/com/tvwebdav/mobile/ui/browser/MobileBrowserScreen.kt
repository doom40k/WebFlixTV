package com.tvwebdav.mobile.ui.browser

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.tvwebdav.mobile.playback.MobilePlaybackController
import com.tvwebdav.mobile.playback.MobilePlaybackState
import com.tvwebdav.mobile.playback.PlaybackKind
import com.tvwebdav.mobile.ui.theme.MobileLightPalette
import com.tvwebdav.player.data.image.WebDavImageModel
import com.tvwebdav.player.domain.model.MediaFormatters
import com.tvwebdav.player.domain.model.MediaItem
import com.tvwebdav.player.domain.model.MediaType
import com.tvwebdav.player.domain.model.SortField
import com.tvwebdav.player.domain.model.SortOrder
import com.tvwebdav.player.domain.model.ViewMode
import com.tvwebdav.player.domain.model.WatchProgress
import com.tvwebdav.player.domain.model.WebDavServer
import com.tvwebdav.player.ui.browser.BrowserViewModel
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MobileBrowserScreen(
    viewModel: BrowserViewModel,
    playbackController: MobilePlaybackController,
    onOpenVideo: (MediaItem, List<MediaItem>) -> Unit,
    onOpenAudio: (MediaItem, List<MediaItem>) -> Unit,
    onOpenImage: (MediaItem, List<MediaItem>) -> Unit,
    onOpenActivePlayer: () -> Unit,
    onSwitchServer: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val playbackState by playbackController.state.collectAsStateWithLifecycle()
    val gridState = rememberLazyGridState()
    val listState = rememberLazyListState()
    var showSortSheet by remember { mutableStateOf(false) }

    val configuration = LocalConfiguration.current
    val gridColumns = if (configuration.orientation == Configuration.ORIENTATION_LANDSCAPE ||
        configuration.screenWidthDp >= 600
    ) 4 else 2

    BackHandler(enabled = uiState.canNavigateBack) {
        viewModel.navigateBack()
    }

    // Fast-scroll thumbnail debounce to protect memory/bandwidth on 20-40MB photo folders
    val isScrolling by remember(uiState.viewMode) {
        derivedStateOf {
            if (uiState.viewMode == ViewMode.CARD) gridState.isScrollInProgress
            else listState.isScrollInProgress
        }
    }
    var allowNetworkThumbs by remember { mutableStateOf(true) }
    LaunchedEffect(isScrolling) {
        if (isScrolling) {
            allowNetworkThumbs = false
        } else {
            delay(160)
            allowNetworkThumbs = true
        }
    }

    // Restore exact parent scroll position when popping back from a subfolder or media viewer
    LaunchedEffect(uiState.pendingRestoreTarget, uiState.items, uiState.viewMode) {
        val target = uiState.pendingRestoreTarget ?: return@LaunchedEffect
        val items = uiState.items
        if (items.isEmpty()) {
            viewModel.consumePendingRestore(target.token)
            return@LaunchedEffect
        }
        val resolvedIndex = target.targetItemPath?.let { path ->
            items.indexOfFirst { it.path == path }.takeIf { it >= 0 }
        } ?: target.fallbackIndex.coerceIn(0, items.lastIndex)

        val scrollIndex = if (target.fallbackIndex in items.indices &&
            target.targetItemPath == items.getOrNull(resolvedIndex)?.path &&
            resolvedIndex >= target.fallbackIndex
        ) target.fallbackIndex else resolvedIndex
        val scrollOffset = if (scrollIndex == target.fallbackIndex) target.fallbackOffset else 0

        if (uiState.viewMode == ViewMode.CARD) {
            gridState.scrollToItem(scrollIndex, scrollOffset)
        } else {
            listState.scrollToItem(scrollIndex, scrollOffset)
        }
        viewModel.consumePendingRestore(target.token)
    }

    val openItemAction: (MediaItem) -> Unit = { item ->
        when (item.type) {
            MediaType.FOLDER -> {
                val (idx, offset) = if (uiState.viewMode == ViewMode.CARD) {
                    gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset
                } else {
                    listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
                }
                viewModel.openFolder(item, idx, offset)
            }
            MediaType.VIDEO -> onOpenVideo(item, viewModel.getSiblingVideos())
            MediaType.AUDIO -> onOpenAudio(item, viewModel.getSiblingAudios())
            MediaType.IMAGE -> onOpenImage(item, viewModel.getSiblingImages())
            MediaType.OTHER -> Unit
        }
    }

    val hasMiniPlayer = playbackState.kind != PlaybackKind.NONE && playbackState.currentItem != null
    val bottomContentPadding = if (hasMiniPlayer) 104.dp else 24.dp

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    if (uiState.canNavigateBack) {
                        IconButton(onClick = { viewModel.navigateBack() }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "返回上级"
                            )
                        }
                    }
                },
                title = {
                    val folderTitle = uiState.currentPath.trimEnd('/').substringAfterLast('/').ifBlank {
                        uiState.server?.name ?: "WebFlix"
                    }
                    Column {
                        Text(
                            text = folderTitle,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${uiState.server?.name.orEmpty()} · ${uiState.items.size} 项",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                actions = {
                    IconButton(onClick = viewModel::toggleViewMode) {
                        Icon(
                            imageVector = if (uiState.viewMode == ViewMode.CARD) {
                                Icons.AutoMirrored.Rounded.ViewList
                            } else {
                                Icons.Rounded.GridView
                            },
                            contentDescription = "切换视图"
                        )
                    }
                    IconButton(onClick = { showSortSheet = true }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Sort,
                            contentDescription = "排序"
                        )
                    }
                    IconButton(onClick = onSwitchServer) {
                        Icon(
                            imageVector = Icons.Rounded.CloudQueue,
                            contentDescription = "切换服务器"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow
                )
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Compact current path pill strip
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = uiState.currentPath,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                    )
                }

                PullToRefreshBox(
                    isRefreshing = uiState.isLoading && uiState.items.isNotEmpty(),
                    onRefresh = viewModel::refreshCurrentDirectory,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    val server = uiState.server
                    when {
                        uiState.isLoading && uiState.items.isEmpty() -> {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                                    Spacer(modifier = Modifier.height(12.dp))
                                    Text(
                                        text = "正在加载目录...",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        uiState.errorMessage != null && uiState.items.isEmpty() -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Text(
                                        text = uiState.errorMessage ?: "目录加载失败",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                    Button(
                                        onClick = viewModel::refreshCurrentDirectory,
                                        shape = RoundedCornerShape(16.dp)
                                    ) {
                                        Text("重试")
                                    }
                                }
                            }
                        }
                        uiState.items.isEmpty() -> {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(
                                    text = "当前目录没有可播放的视频、音乐或图片",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        server != null -> {
                            if (uiState.viewMode == ViewMode.CARD) {
                                LazyVerticalGrid(
                                    state = gridState,
                                    columns = GridCells.Fixed(gridColumns),
                                    contentPadding = PaddingValues(
                                        start = 16.dp,
                                        end = 16.dp,
                                        top = 10.dp,
                                        bottom = bottomContentPadding
                                    ),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    items(uiState.items, key = { it.path }) { item ->
                                        MobileMediaCard(
                                            server = server,
                                            item = item,
                                            watchProgress = uiState.watchProgressMap[item.path],
                                            allowNetworkThumbs = allowNetworkThumbs,
                                            onClick = { openItemAction(item) }
                                        )
                                    }
                                }
                            } else {
                                LazyColumn(
                                    state = listState,
                                    contentPadding = PaddingValues(
                                        start = 16.dp,
                                        end = 16.dp,
                                        top = 8.dp,
                                        bottom = bottomContentPadding
                                    ),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    items(uiState.items, key = { it.path }) { item ->
                                        MobileMediaListRow(
                                            server = server,
                                            item = item,
                                            watchProgress = uiState.watchProgressMap[item.path],
                                            allowNetworkThumbs = allowNetworkThumbs,
                                            onClick = { openItemAction(item) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Expressive Floating Mini-Player Bar (for background music OR background video audio)
            AnimatedVisibility(
                visible = hasMiniPlayer,
                enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
                exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                MobileFloatingMiniPlayer(
                    state = playbackState,
                    onClickOpen = onOpenActivePlayer,
                    onTogglePlay = playbackController::togglePlayPause,
                    onClose = playbackController::stopAndRelease
                )
            }
        }
    }

    if (showSortSheet) {
        MobileSortBottomSheet(
            currentField = uiState.sortField,
            currentOrder = uiState.sortOrder,
            onSelectField = { field ->
                viewModel.selectSortField(field)
                showSortSheet = false
            },
            onDismiss = { showSortSheet = false }
        )
    }
}

@Composable
private fun MobileMediaCard(
    server: WebDavServer,
    item: MediaItem,
    watchProgress: WatchProgress?,
    allowNetworkThumbs: Boolean,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 10f)
                    .background(MaterialTheme.colorScheme.surfaceContainerLow),
                contentAlignment = Alignment.Center
            ) {
                when (item.type) {
                    MediaType.IMAGE -> {
                        var loadAllowed by remember(item.path) { mutableStateOf(allowNetworkThumbs) }
                        LaunchedEffect(allowNetworkThumbs) {
                            if (allowNetworkThumbs) loadAllowed = true
                        }
                        Icon(
                            imageVector = Icons.Rounded.Image,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.outlineVariant,
                            modifier = Modifier.size(32.dp)
                        )
                        if (loadAllowed) {
                            AsyncImage(
                                model = WebDavImageModel(
                                    server = server,
                                    url = item.fullUrl,
                                    lastModifiedMillis = item.lastModifiedMillis,
                                    sizeBytes = item.sizeBytes,
                                    isThumbnail = true
                                ),
                                contentDescription = item.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                    MediaType.AUDIO -> {
                        var loadAllowed by remember(item.path) { mutableStateOf(allowNetworkThumbs) }
                        LaunchedEffect(allowNetworkThumbs) {
                            if (allowNetworkThumbs) loadAllowed = true
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    if (item.isLosslessAudio) MobileLightPalette.LosslessBadgeBg
                                    else MobileLightPalette.AudioBadgeBg
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MusicNote,
                                contentDescription = null,
                                tint = if (item.isLosslessAudio) MobileLightPalette.LosslessBadgeFg
                                else MobileLightPalette.AudioBadgeFg,
                                modifier = Modifier.size(36.dp)
                            )
                        }
                        if (loadAllowed) {
                            AsyncImage(
                                model = WebDavImageModel(
                                    server = server,
                                    url = item.fullUrl,
                                    lastModifiedMillis = item.lastModifiedMillis,
                                    sizeBytes = item.sizeBytes,
                                    isThumbnail = true,
                                    isAudioCover = true
                                ),
                                contentDescription = item.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                    MediaType.VIDEO -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(MobileLightPalette.VideoBadgeBg),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayCircleOutline,
                                contentDescription = null,
                                tint = MobileLightPalette.VideoBadgeFg,
                                modifier = Modifier.size(38.dp)
                            )
                        }
                    }
                    MediaType.FOLDER, MediaType.OTHER -> {
                        Icon(
                            imageVector = Icons.Rounded.Folder,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                            modifier = Modifier.size(40.dp)
                        )
                    }
                }

                // Type pill badge
                if (item.type != MediaType.FOLDER) {
                    val (bg, fg, tag) = when {
                        item.type == MediaType.VIDEO -> Triple(
                            Color(0xD9FFFFFF),
                            MobileLightPalette.VideoBadgeFg,
                            item.extension.uppercase().ifEmpty { "VIDEO" }
                        )
                        item.type == MediaType.AUDIO && item.isLosslessAudio -> Triple(
                            Color(0xEBFFF4DE),
                            MobileLightPalette.LosslessBadgeFg,
                            item.extension.uppercase()
                        )
                        item.type == MediaType.AUDIO -> Triple(
                            Color(0xE6FFFFFF),
                            MobileLightPalette.AudioBadgeFg,
                            item.extension.uppercase().ifEmpty { "AUDIO" }
                        )
                        else -> Triple(
                            Color(0xD9FFFFFF),
                            MobileLightPalette.ImageBadgeFg,
                            item.extension.uppercase().ifEmpty { "IMG" }
                        )
                    }
                    Surface(
                        color = bg,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                    ) {
                        Text(
                            text = tag,
                            color = fg,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }

                // Watch progress bar
                if (watchProgress != null && watchProgress.progressFraction > 0.01f) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.5.dp)
                            .align(Alignment.BottomStart)
                            .background(Color(0x33000000))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(watchProgress.progressFraction)
                                .fillMaxHeight()
                                .background(MaterialTheme.colorScheme.primary)
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = if (item.type == MediaType.FOLDER) "文件夹"
                    else MediaFormatters.formatFileSize(item.sizeBytes),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun MobileMediaListRow(
    server: WebDavServer,
    item: MediaItem,
    watchProgress: WatchProgress?,
    allowNetworkThumbs: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(54.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow),
                contentAlignment = Alignment.Center
            ) {
                when (item.type) {
                    MediaType.IMAGE -> {
                        var loadAllowed by remember(item.path) { mutableStateOf(allowNetworkThumbs) }
                        LaunchedEffect(allowNetworkThumbs) {
                            if (allowNetworkThumbs) loadAllowed = true
                        }
                        Icon(
                            imageVector = Icons.Rounded.Image,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.outlineVariant,
                            modifier = Modifier.size(24.dp)
                        )
                        if (loadAllowed) {
                            AsyncImage(
                                model = WebDavImageModel(
                                    server = server,
                                    url = item.fullUrl,
                                    lastModifiedMillis = item.lastModifiedMillis,
                                    sizeBytes = item.sizeBytes,
                                    isThumbnail = true
                                ),
                                contentDescription = item.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                    MediaType.AUDIO -> {
                        var loadAllowed by remember(item.path) { mutableStateOf(allowNetworkThumbs) }
                        LaunchedEffect(allowNetworkThumbs) {
                            if (allowNetworkThumbs) loadAllowed = true
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    if (item.isLosslessAudio) MobileLightPalette.LosslessBadgeBg
                                    else MobileLightPalette.AudioBadgeBg
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MusicNote,
                                contentDescription = null,
                                tint = if (item.isLosslessAudio) MobileLightPalette.LosslessBadgeFg
                                else MobileLightPalette.AudioBadgeFg,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        if (loadAllowed) {
                            AsyncImage(
                                model = WebDavImageModel(
                                    server = server,
                                    url = item.fullUrl,
                                    lastModifiedMillis = item.lastModifiedMillis,
                                    sizeBytes = item.sizeBytes,
                                    isThumbnail = true,
                                    isAudioCover = true
                                ),
                                contentDescription = item.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                    MediaType.VIDEO -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(MobileLightPalette.VideoBadgeBg),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayCircleOutline,
                                contentDescription = null,
                                tint = MobileLightPalette.VideoBadgeFg,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }
                    MediaType.FOLDER, MediaType.OTHER -> {
                        Icon(
                            imageVector = Icons.Rounded.Folder,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(3.dp))
                val meta = buildList {
                    if (item.type == MediaType.FOLDER) {
                        add("文件夹")
                    } else {
                        add(item.extension.uppercase())
                        add(MediaFormatters.formatFileSize(item.sizeBytes))
                    }
                    if (item.lastModifiedMillis > 0L) {
                        add(MediaFormatters.formatDateTime(item.lastModifiedMillis))
                    }
                }.joinToString(" · ")
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (watchProgress != null && watchProgress.progressFraction > 0.01f) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.55f)
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(watchProgress.progressFraction)
                                .fillMaxHeight()
                                .background(MaterialTheme.colorScheme.primary)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MobileFloatingMiniPlayer(
    state: MobilePlaybackState,
    onClickOpen: () -> Unit,
    onTogglePlay: () -> Unit,
    onClose: () -> Unit
) {
    Surface(
        onClick = onClickOpen,
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        tonalElevation = 6.dp,
        shadowElevation = 8.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Surface(
                color = if (state.kind == PlaybackKind.VIDEO) MobileLightPalette.VideoBadgeBg
                else MobileLightPalette.PrimaryContainer,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.size(44.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (state.kind == PlaybackKind.VIDEO) Icons.Rounded.Headphones
                        else Icons.Rounded.MusicNote,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = state.displayTitle.ifBlank { "正在播放" },
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = state.displaySubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (state.sleepTimer.isActive) {
                        Icon(
                            imageVector = Icons.Rounded.Bedtime,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = state.sleepTimer.formatShortLabel(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            Surface(
                onClick = onTogglePlay,
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(38.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (state.isPlaying) "暂停" else "播放",
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            IconButton(onClick = onClose, modifier = Modifier.size(36.dp)) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "停止播放",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MobileSortBottomSheet(
    currentField: SortField,
    currentOrder: SortOrder,
    onSelectField: (SortField) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "排序方式",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            SortOptionRow(
                label = "按名称排序（${if (currentField == SortField.NAME && currentOrder == SortOrder.DESC) "降序" else "升序"}）",
                selected = currentField == SortField.NAME,
                onClick = { onSelectField(SortField.NAME) }
            )
            SortOptionRow(
                label = "按修改日期排序（${if (currentField == SortField.DATE && currentOrder == SortOrder.ASC) "升序" else "降序"}）",
                selected = currentField == SortField.DATE,
                onClick = { onSelectField(SortField.DATE) }
            )
        }
    }
}

@Composable
private fun SortOptionRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer
        else MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                else MaterialTheme.colorScheme.onSurface
            )
            if (selected) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}
