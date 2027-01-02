package com.tvwebdav.player.ui.browser

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayCircleOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SortByAlpha
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.tvwebdav.player.data.image.WebDavImageModel
import com.tvwebdav.player.domain.model.MediaFormatters
import com.tvwebdav.player.domain.model.MediaItem
import com.tvwebdav.player.domain.model.MediaType
import com.tvwebdav.player.domain.model.SortField
import com.tvwebdav.player.domain.model.SortOrder
import com.tvwebdav.player.domain.model.ViewMode
import com.tvwebdav.player.domain.model.WatchProgress
import com.tvwebdav.player.domain.model.WebDavServer
import com.tvwebdav.player.ui.theme.NetflixColors
import kotlinx.coroutines.delay

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun BrowserScreen(
    viewModel: BrowserViewModel,
    onOpenVideo: (MediaItem, List<MediaItem>) -> Unit,
    onOpenAudio: (MediaItem, List<MediaItem>) -> Unit,
    onOpenImage: (MediaItem, List<MediaItem>) -> Unit,
    onSwitchServer: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val gridState = rememberLazyGridState()
    val listState = rememberLazyListState()
    val focusRequesters = remember { mutableMapOf<String, FocusRequester>() }

    // Intercept Android TV BACK key to pop parent directory and restore exact focus
    BackHandler(enabled = uiState.canNavigateBack) {
        viewModel.navigateBack()
    }

    // Track fast scrolling to defer brand-new uncached thumbnail requests while flying through 500+ photos
    val isScrolling by remember(uiState.viewMode) {
        derivedStateOf {
            if (uiState.viewMode == ViewMode.CARD) {
                gridState.isScrollInProgress
            } else {
                listState.isScrollInProgress
            }
        }
    }
    var allowNetworkThumbs by remember { mutableStateOf(true) }
    LaunchedEffect(isScrolling) {
        if (isScrolling) {
            allowNetworkThumbs = false
        } else {
            delay(180)
            allowNetworkThumbs = true
        }
    }

    // Debounce hero backdrop updates while rapidly moving D-pad focus
    var debouncedHeroItem by remember { mutableStateOf<MediaItem?>(null) }
    LaunchedEffect(uiState.focusedItem?.path) {
        delay(220)
        debouncedHeroItem = uiState.focusedItem
    }

    // Lossless focus & scroll position restoration after popping parent directory,
    // toggling card/list view, changing sort order, or returning from the image viewer.
    LaunchedEffect(uiState.pendingRestoreTarget, uiState.items, uiState.viewMode) {
        val target = uiState.pendingRestoreTarget ?: return@LaunchedEffect
        val items = uiState.items
        if (items.isEmpty()) {
            viewModel.consumePendingRestore(target.token)
            return@LaunchedEffect
        }

        val resolvedIndex = target.targetItemPath?.let { targetPath ->
            items.indexOfFirst { it.path == targetPath }.takeIf { it >= 0 }
        } ?: target.fallbackIndex.coerceIn(0, items.lastIndex)

        val scrollIndex = if (target.fallbackIndex in items.indices &&
            target.targetItemPath == items.getOrNull(resolvedIndex)?.path &&
            resolvedIndex >= target.fallbackIndex
        ) {
            target.fallbackIndex
        } else {
            resolvedIndex
        }
        val scrollOffset = if (scrollIndex == target.fallbackIndex) target.fallbackOffset else 0

        if (uiState.viewMode == ViewMode.CARD) {
            gridState.scrollToItem(scrollIndex, scrollOffset)
        } else {
            listState.scrollToItem(scrollIndex, scrollOffset)
        }

        // Wait for composition pass so the target item's FocusRequester is attached.
        // If view mode changed (e.g. Card -> List), fallbackIndex might leave resolvedIndex off-screen;
        // fall back to scrolling directly to resolvedIndex so focus is always restored.
        val targetKey = items[resolvedIndex].path
        repeat(5) { attempt ->
            withFrameNanos { }
            val requester = focusRequesters[targetKey]
            if (requester != null) {
                val focused = runCatching { requester.requestFocus() }.isSuccess
                if (focused) {
                    viewModel.consumePendingRestore(target.token)
                    return@LaunchedEffect
                }
            } else if (attempt == 1 && scrollIndex != resolvedIndex) {
                if (uiState.viewMode == ViewMode.CARD) {
                    gridState.scrollToItem(resolvedIndex, 0)
                } else {
                    listState.scrollToItem(resolvedIndex, 0)
                }
            }
            delay(24)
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
            MediaType.VIDEO -> {
                onOpenVideo(item, viewModel.getSiblingVideos())
            }
            MediaType.AUDIO -> {
                onOpenAudio(item, viewModel.getSiblingAudios())
            }
            MediaType.IMAGE -> {
                onOpenImage(item, viewModel.getSiblingImages())
            }
            MediaType.OTHER -> Unit
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(NetflixColors.Background)
    ) {
        // 1. Netflix-style Top Control Bar (server, breadcrumb, view & sort toggles)
        NetflixTopBar(
            uiState = uiState,
            onNavigateUp = { viewModel.navigateBack() },
            onToggleViewMode = viewModel::toggleViewMode,
            onSortByName = { viewModel.selectSortField(SortField.NAME) },
            onSortByDate = { viewModel.selectSortField(SortField.DATE) },
            onRefresh = viewModel::refreshCurrentDirectory,
            onSwitchServer = onSwitchServer
        )

        // 2. Immersive Hero Preview Section (details + atmospheric backdrop)
        val server = uiState.server
        if (server != null) {
            HeroPreviewBanner(
                server = server,
                focusedItem = uiState.focusedItem,
                backdropItem = debouncedHeroItem,
                watchProgress = uiState.focusedItem?.let { uiState.watchProgressMap[it.path] },
                totalCount = uiState.items.size
            )
        }

        // 3. Main Media Content Area (Card Grid or Detail List)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 20.dp)
        ) {
            when {
                uiState.isLoading && uiState.items.isEmpty() -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = NetflixColors.Red)
                            Spacer(modifier = Modifier.height(14.dp))
                            Text(text = "正在加载目录...", color = NetflixColors.TextSecondary, fontSize = 15.sp)
                        }
                    }
                }
                uiState.errorMessage != null && uiState.items.isEmpty() -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Text(
                                text = uiState.errorMessage ?: "目录加载失败",
                                color = NetflixColors.Red,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Button(
                                onClick = viewModel::refreshCurrentDirectory,
                                colors = ButtonDefaults.colors(
                                    containerColor = NetflixColors.Red,
                                    contentColor = NetflixColors.White,
                                    focusedContainerColor = NetflixColors.White,
                                    focusedContentColor = NetflixColors.Background
                                )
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
                            color = NetflixColors.TextSecondary,
                            fontSize = 17.sp
                        )
                    }
                }
                server != null -> {
                    if (uiState.viewMode == ViewMode.CARD) {
                        MediaCardGrid(
                            server = server,
                            items = uiState.items,
                            watchProgressMap = uiState.watchProgressMap,
                            gridState = gridState,
                            allowNetworkThumbs = allowNetworkThumbs,
                            focusRequesters = focusRequesters,
                            onFocused = viewModel::onItemFocused,
                            onClick = openItemAction
                        )
                    } else {
                        MediaDetailList(
                            server = server,
                            items = uiState.items,
                            watchProgressMap = uiState.watchProgressMap,
                            listState = listState,
                            allowNetworkThumbs = allowNetworkThumbs,
                            focusRequesters = focusRequesters,
                            onFocused = viewModel::onItemFocused,
                            onClick = openItemAction
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun NetflixTopBar(
    uiState: BrowserUiState,
    onNavigateUp: () -> Unit,
    onToggleViewMode: () -> Unit,
    onSortByName: () -> Unit,
    onSortByDate: () -> Unit,
    onRefresh: () -> Unit,
    onSwitchServer: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF0E0E0E))
            .padding(horizontal = 28.dp, vertical = 6.dp)
    ) {
        Text(
            text = "WEBFLIX",
            color = NetflixColors.Red,
            fontSize = 16.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 1.5.sp
        )

        Spacer(modifier = Modifier.width(2.dp))

        if (uiState.canNavigateBack) {
            ToolbarChip(
                icon = Icons.AutoMirrored.Filled.ArrowBack,
                label = "返回",
                isActive = false,
                onClick = onNavigateUp
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 4.dp)
        ) {
            Text(
                text = uiState.server?.name.orEmpty(),
                color = NetflixColors.TextSecondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "•",
                color = NetflixColors.TextMuted,
                fontSize = 11.sp
            )
            Text(
                text = uiState.currentPath,
                color = NetflixColors.TextMuted,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
        }

        // View mode switch (Card / List)
        ToolbarChip(
            icon = if (uiState.viewMode == ViewMode.CARD) Icons.Default.GridView else Icons.AutoMirrored.Filled.ViewList,
            label = if (uiState.viewMode == ViewMode.CARD) "卡片" else "列表",
            isActive = true,
            onClick = onToggleViewMode
        )

        // Sort by Name
        ToolbarChip(
            icon = Icons.Default.SortByAlpha,
            label = "名称",
            trailingIcon = if (uiState.sortField == SortField.NAME) {
                if (uiState.sortOrder == SortOrder.ASC) Icons.Default.ArrowUpward else Icons.Default.ArrowDownward
            } else null,
            isActive = uiState.sortField == SortField.NAME,
            onClick = onSortByName
        )

        // Sort by Date
        ToolbarChip(
            icon = Icons.Default.Schedule,
            label = "日期",
            trailingIcon = if (uiState.sortField == SortField.DATE) {
                if (uiState.sortOrder == SortOrder.ASC) Icons.Default.ArrowUpward else Icons.Default.ArrowDownward
            } else null,
            isActive = uiState.sortField == SortField.DATE,
            onClick = onSortByDate
        )

        ToolbarChip(
            icon = Icons.Default.Refresh,
            label = "刷新",
            isActive = false,
            onClick = onRefresh
        )

        ToolbarChip(
            icon = Icons.Default.Dns,
            label = "服务器",
            isActive = false,
            onClick = onSwitchServer
        )
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun ToolbarChip(
    icon: ImageVector,
    label: String,
    isActive: Boolean,
    trailingIcon: ImageVector? = null,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(6.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (isActive) Color(0xFF2D1517) else NetflixColors.Surface,
            contentColor = if (isActive) NetflixColors.White else NetflixColors.TextSecondary,
            focusedContainerColor = NetflixColors.White,
            focusedContentColor = NetflixColors.Background
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(
                border = BorderStroke(1.dp, if (isActive) NetflixColors.Red else NetflixColors.BorderSubtle),
                shape = RoundedCornerShape(6.dp)
            ),
            focusedBorder = Border(
                border = BorderStroke(2.dp, NetflixColors.Red),
                shape = RoundedCornerShape(6.dp)
            )
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
        ) {
            Icon(imageVector = icon, contentDescription = label, modifier = Modifier.size(13.dp))
            Text(text = label, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            if (trailingIcon != null) {
                Icon(imageVector = trailingIcon, contentDescription = null, modifier = Modifier.size(12.dp))
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun HeroPreviewBanner(
    server: WebDavServer,
    focusedItem: MediaItem?,
    backdropItem: MediaItem?,
    watchProgress: WatchProgress?,
    totalCount: Int
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(66.dp)
            .background(NetflixColors.Background)
    ) {
        // Subtle atmospheric backdrop on right edge (image thumbnail or embedded audio cover art)
        if (backdropItem != null && (backdropItem.type == MediaType.IMAGE || backdropItem.type == MediaType.AUDIO)) {
            AsyncImage(
                model = WebDavImageModel(
                    server = server,
                    url = backdropItem.fullUrl,
                    lastModifiedMillis = backdropItem.lastModifiedMillis,
                    sizeBytes = backdropItem.sizeBytes,
                    isThumbnail = true,
                    isAudioCover = backdropItem.type == MediaType.AUDIO
                ),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth(0.36f)
                    .fillMaxHeight()
                    .align(Alignment.CenterEnd)
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.4f)
                    .fillMaxHeight()
                    .align(Alignment.CenterEnd)
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(Color.Transparent, Color(0xFF240B0D), Color(0xFF19090B))
                        )
                    )
            )
        }

        // Horizontal blend scrim
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0.0f to NetflixColors.Background,
                        0.64f to NetflixColors.Background,
                        0.86f to Color(0x88141414),
                        1.0f to Color(0x33141414)
                    )
                )
        )
        // Bottom blend scrim into content grid
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Transparent,
                        0.72f to Color.Transparent,
                        1.0f to NetflixColors.Background
                    )
                )
        )

        // Sleek compact focused-item info strip so the main grid/list dominates the screen
        Column(
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .fillMaxWidth(0.78f)
                .fillMaxHeight()
                .padding(horizontal = 32.dp, vertical = 4.dp)
        ) {
            if (focusedItem != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val (badgeText, badgeColor) = when (focusedItem.type) {
                        MediaType.FOLDER -> "文件夹" to Color(0xFF3A3A3A)
                        MediaType.VIDEO -> "视频 · ${focusedItem.extension.uppercase()}" to NetflixColors.Red
                        MediaType.AUDIO -> if (focusedItem.isLosslessAudio) {
                            "无损音乐 · ${focusedItem.extension.uppercase()}" to Color(0xFFB36B12)
                        } else {
                            "音乐 · ${focusedItem.extension.uppercase()}" to Color(0xFF7A2863)
                        }
                        MediaType.IMAGE -> "图片 · ${focusedItem.extension.uppercase()}" to Color(0xFF1E5E3A)
                        MediaType.OTHER -> "文件" to Color(0xFF3A3A3A)
                    }
                    Box(
                        modifier = Modifier
                            .background(badgeColor, RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = badgeText,
                            color = NetflixColors.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        text = focusedItem.name,
                        color = NetflixColors.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val metaParts = buildList {
                        add("共 $totalCount 项")
                        if (focusedItem.type != MediaType.FOLDER) {
                            add("大小 ${MediaFormatters.formatFileSize(focusedItem.sizeBytes)}")
                        }
                        if (focusedItem.lastModifiedMillis > 0L) {
                            add("修改于 ${MediaFormatters.formatDateTime(focusedItem.lastModifiedMillis)}")
                        }
                        if (watchProgress != null && watchProgress.durationMs > 0L && !watchProgress.isNearlyFinished) {
                            add("已看 ${MediaFormatters.formatDuration(watchProgress.positionMs)} / ${MediaFormatters.formatDuration(watchProgress.durationMs)}")
                        }
                    }
                    Text(
                        text = metaParts.joinToString("  •  "),
                        color = NetflixColors.TextSecondary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )

                    if (watchProgress != null && watchProgress.progressFraction > 0.01f) {
                        Box(
                            modifier = Modifier
                                .width(110.dp)
                                .height(3.5.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(Color(0xFF3E3E3E))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(watchProgress.progressFraction)
                                    .fillMaxHeight()
                                    .background(NetflixColors.Red)
                            )
                        }
                    }
                }
            } else {
                Text(
                    text = "使用遥控器方向键浏览媒体库",
                    color = NetflixColors.TextSecondary,
                    fontSize = 13.sp
                )
            }
        }
    }
}

@Composable
private fun MediaCardGrid(
    server: WebDavServer,
    items: List<MediaItem>,
    watchProgressMap: Map<String, WatchProgress>,
    gridState: LazyGridState,
    allowNetworkThumbs: Boolean,
    focusRequesters: MutableMap<String, FocusRequester>,
    onFocused: (MediaItem) -> Unit,
    onClick: (MediaItem) -> Unit
) {
    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Fixed(4),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 28.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        items(items, key = { it.path }) { item ->
            val requester = remember(item.path) {
                focusRequesters.getOrPut(item.path) { FocusRequester() }
            }
            MediaPosterCard(
                server = server,
                item = item,
                watchProgress = watchProgressMap[item.path],
                allowNetworkThumbs = allowNetworkThumbs,
                focusRequester = requester,
                onFocused = { onFocused(item) },
                onClick = { onClick(item) }
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun MediaPosterCard(
    server: WebDavServer,
    item: MediaItem,
    watchProgress: WatchProgress?,
    allowNetworkThumbs: Boolean,
    focusRequester: FocusRequester,
    onFocused: () -> Unit,
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }

    Card(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 10f)
            .focusRequester(focusRequester)
            .onFocusChanged { focusState ->
                isFocused = focusState.isFocused
                if (focusState.isFocused) onFocused()
            },
        scale = CardDefaults.scale(focusedScale = 1.07f),
        border = CardDefaults.border(
            border = Border(
                border = BorderStroke(1.dp, Color(0xFF282828)),
                shape = RoundedCornerShape(8.dp)
            ),
            focusedBorder = Border(
                border = BorderStroke(2.5.dp, NetflixColors.White),
                shape = RoundedCornerShape(8.dp)
            )
        ),
        colors = CardDefaults.colors(
            containerColor = NetflixColors.Surface,
            focusedContainerColor = NetflixColors.SurfaceElevated
        )
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            when (item.type) {
                MediaType.IMAGE -> {
                    // Latch load permission once settled so fast-scrolled offscreen rows skip network
                    // requests without flickering already-loaded thumbnails during normal D-pad navigation.
                    var thumbLoadAllowed by remember(item.path) { mutableStateOf(allowNetworkThumbs) }
                    LaunchedEffect(allowNetworkThumbs) {
                        if (allowNetworkThumbs) thumbLoadAllowed = true
                    }

                    // Background placeholder so fast scroll stays visually smooth
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color(0xFF1C1C1C)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Image,
                            contentDescription = null,
                            tint = Color(0xFF3A3A3A),
                            modifier = Modifier.size(36.dp)
                        )
                    }
                    if (thumbLoadAllowed) {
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
                MediaType.VIDEO -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(Color(0xFF2A1416), Color(0xFF171717))
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayCircleOutline,
                            contentDescription = null,
                            tint = if (isFocused) NetflixColors.Red else Color(0xFF8C8C8C),
                            modifier = Modifier.size(44.dp)
                        )
                    }
                }
                MediaType.AUDIO -> {
                    var coverLoadAllowed by remember(item.path) { mutableStateOf(allowNetworkThumbs) }
                    LaunchedEffect(allowNetworkThumbs) {
                        if (allowNetworkThumbs) coverLoadAllowed = true
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.linearGradient(
                                    colors = if (item.isLosslessAudio) {
                                        listOf(Color(0xFF2C1F0E), Color(0xFF161414))
                                    } else {
                                        listOf(Color(0xFF261428), Color(0xFF161418))
                                    }
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.MusicNote,
                            contentDescription = null,
                            tint = when {
                                isFocused && item.isLosslessAudio -> Color(0xFFF2B649)
                                isFocused -> Color(0xFFE08AD8)
                                else -> Color(0xFF8A8A8A)
                            },
                            modifier = Modifier.size(42.dp)
                        )
                    }
                    if (coverLoadAllowed) {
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
                MediaType.FOLDER, MediaType.OTHER -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(Color(0xFF242424), Color(0xFF171717))
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Folder,
                            contentDescription = null,
                            tint = if (isFocused) NetflixColors.White else Color(0xFF8A8A8A),
                            modifier = Modifier.size(44.dp)
                        )
                    }
                }
            }

            // Type corner badge
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .background(Color(0xB3000000), RoundedCornerShape(4.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                val tag = when (item.type) {
                    MediaType.FOLDER -> "目录"
                    MediaType.VIDEO -> item.extension.uppercase().ifEmpty { "VIDEO" }
                    MediaType.AUDIO -> item.extension.uppercase().ifEmpty { "AUDIO" }
                    MediaType.IMAGE -> item.extension.uppercase().ifEmpty { "IMG" }
                    MediaType.OTHER -> ""
                }
                val tagColor = when {
                    item.type == MediaType.VIDEO -> NetflixColors.Red
                    item.type == MediaType.AUDIO && item.isLosslessAudio -> Color(0xFFF2B649)
                    item.type == MediaType.AUDIO -> Color(0xFFE08AD8)
                    else -> NetflixColors.TextSecondary
                }
                Text(
                    text = tag,
                    color = tagColor,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            // Bottom gradient title overlay
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomStart)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color(0xCC000000), Color(0xEE000000))
                        )
                    )
                    .padding(start = 10.dp, end = 10.dp, top = 22.dp, bottom = 10.dp)
            ) {
                Text(
                    text = item.name,
                    color = NetflixColors.White,
                    fontSize = 13.sp,
                    fontWeight = if (isFocused) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = if (isFocused) Modifier.basicMarquee() else Modifier
                )
            }

            // Netflix-style crimson watch progress bar at bottom edge
            if (watchProgress != null && watchProgress.progressFraction > 0.01f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.5.dp)
                        .align(Alignment.BottomStart)
                        .background(Color(0xFF3E3E3E))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(watchProgress.progressFraction)
                            .fillMaxHeight()
                            .background(NetflixColors.Red)
                    )
                }
            }
        }
    }
}

@Composable
private fun MediaDetailList(
    server: WebDavServer,
    items: List<MediaItem>,
    watchProgressMap: Map<String, WatchProgress>,
    listState: androidx.compose.foundation.lazy.LazyListState,
    allowNetworkThumbs: Boolean,
    focusRequesters: MutableMap<String, FocusRequester>,
    onFocused: (MediaItem) -> Unit,
    onClick: (MediaItem) -> Unit
) {
    LazyColumn(
        state = listState,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 28.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        items(items, key = { it.path }) { item ->
            val requester = remember(item.path) {
                focusRequesters.getOrPut(item.path) { FocusRequester() }
            }
            MediaListRow(
                server = server,
                item = item,
                watchProgress = watchProgressMap[item.path],
                allowNetworkThumbs = allowNetworkThumbs,
                focusRequester = requester,
                onFocused = { onFocused(item) },
                onClick = { onClick(item) }
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun MediaListRow(
    server: WebDavServer,
    item: MediaItem,
    watchProgress: WatchProgress?,
    allowNetworkThumbs: Boolean,
    focusRequester: FocusRequester,
    onFocused: () -> Unit,
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }

    Surface(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .focusRequester(focusRequester)
            .onFocusChanged { state ->
                isFocused = state.isFocused
                if (state.isFocused) onFocused()
            },
        shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(8.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = NetflixColors.Surface,
            focusedContainerColor = NetflixColors.SurfaceElevated
        ),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = Border(
                border = BorderStroke(2.dp, NetflixColors.White),
                shape = RoundedCornerShape(8.dp)
            )
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.015f)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxSize()
        ) {
            // Left Netflix Red focus accent indicator
            AnimatedVisibility(visible = isFocused, enter = fadeIn(), exit = fadeOut()) {
                Box(
                    modifier = Modifier
                        .width(4.dp)
                        .fillMaxHeight()
                        .background(NetflixColors.Red)
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            // Compact 16:9 thumbnail / icon
            Box(
                modifier = Modifier
                    .width(78.dp)
                    .height(42.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(0xFF171717)),
                contentAlignment = Alignment.Center
            ) {
                when (item.type) {
                    MediaType.IMAGE -> {
                        var thumbLoadAllowed by remember(item.path) { mutableStateOf(allowNetworkThumbs) }
                        LaunchedEffect(allowNetworkThumbs) {
                            if (allowNetworkThumbs) thumbLoadAllowed = true
                        }
                        Icon(
                            imageVector = Icons.Default.Image,
                            contentDescription = null,
                            tint = Color(0xFF454545),
                            modifier = Modifier.size(22.dp)
                        )
                        if (thumbLoadAllowed) {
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
                    MediaType.VIDEO -> {
                        Icon(
                            imageVector = Icons.Default.PlayCircleOutline,
                            contentDescription = null,
                            tint = if (isFocused) NetflixColors.Red else NetflixColors.TextSecondary,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                    MediaType.AUDIO -> {
                        var coverLoadAllowed by remember(item.path) { mutableStateOf(allowNetworkThumbs) }
                        LaunchedEffect(allowNetworkThumbs) {
                            if (allowNetworkThumbs) coverLoadAllowed = true
                        }
                        Icon(
                            imageVector = Icons.Default.MusicNote,
                            contentDescription = null,
                            tint = when {
                                isFocused && item.isLosslessAudio -> Color(0xFFF2B649)
                                isFocused -> Color(0xFFE08AD8)
                                else -> NetflixColors.TextSecondary
                            },
                            modifier = Modifier.size(24.dp)
                        )
                        if (coverLoadAllowed) {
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
                    MediaType.FOLDER, MediaType.OTHER -> {
                        Icon(
                            imageVector = Icons.Default.Folder,
                            contentDescription = null,
                            tint = if (isFocused) NetflixColors.White else NetflixColors.TextSecondary,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(16.dp))

            // Title + inline progress bar
            Column(
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = item.name,
                    color = NetflixColors.White,
                    fontSize = 15.sp,
                    fontWeight = if (isFocused) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = if (isFocused) Modifier.basicMarquee() else Modifier
                )
                if (watchProgress != null && watchProgress.progressFraction > 0.01f) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Box(
                        modifier = Modifier
                            .width(180.dp)
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(Color(0xFF3E3E3E))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(watchProgress.progressFraction)
                                .fillMaxHeight()
                                .background(NetflixColors.Red)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(16.dp))

            // Right metadata (Size + Date)
            Text(
                text = if (item.type == MediaType.FOLDER) "文件夹" else MediaFormatters.formatFileSize(item.sizeBytes),
                color = NetflixColors.TextSecondary,
                fontSize = 13.sp,
                modifier = Modifier.width(96.dp)
            )

            Text(
                text = MediaFormatters.formatDateTime(item.lastModifiedMillis),
                color = NetflixColors.TextMuted,
                fontSize = 13.sp,
                modifier = Modifier.width(142.dp).padding(end = 16.dp)
            )
        }
    }
}
