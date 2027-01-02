package com.tvwebdav.player.ui.viewer

import android.app.Activity
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.SubcomposeAsyncImage
import com.tvwebdav.player.data.image.WebDavImageModel
import com.tvwebdav.player.domain.model.MediaFormatters
import com.tvwebdav.player.domain.model.MediaItem
import com.tvwebdav.player.domain.model.WebDavServer
import com.tvwebdav.player.ui.theme.NetflixColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Memory-safe full-screen TV photo viewer:
 * - HorizontalPager with beyondViewportPageCount = 0 loads only the active photo on demand
 *   so 20-40MB adjacent photos never compete for bandwidth or triple RAM usage.
 * - Caps decoded resolution to 1920x1080 regardless of 50MP+ source photos.
 * - Supports D-pad left/right browsing, slideshow mode, and reports the final viewed item
 *   back to the browser so parent folder focus jumps directly to the last photo viewed.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun ImageViewerScreen(
    server: WebDavServer,
    images: List<MediaItem>,
    initialIndex: Int,
    onExit: (lastViewedPath: String) -> Unit
) {
    if (images.isEmpty()) {
        LaunchedEffect(Unit) { onExit("") }
        return
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val safeInitial = initialIndex.coerceIn(0, images.lastIndex)
    val pagerState = rememberPagerState(initialPage = safeInitial, pageCount = { images.size })

    var showOverlay by remember { mutableStateOf(true) }
    var isSlideshowPlaying by remember { mutableStateOf(false) }
    val rootFocusRequester = remember { FocusRequester() }

    // Keep TV screen awake during slideshow
    DisposableEffect(isSlideshowPlaying) {
        val window = (context as? Activity)?.window
        if (isSlideshowPlaying) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    LaunchedEffect(Unit) {
        runCatching { rootFocusRequester.requestFocus() }
    }

    // Auto-hide info bar after 3.5 seconds
    LaunchedEffect(showOverlay, pagerState.currentPage) {
        if (showOverlay && !isSlideshowPlaying) {
            delay(3_500)
            showOverlay = false
        }
    }

    // Slideshow timer (4 seconds per photo)
    LaunchedEffect(isSlideshowPlaying) {
        while (isSlideshowPlaying) {
            delay(4_000)
            val next = (pagerState.currentPage + 1) % images.size
            pagerState.animateScrollToPage(next)
        }
    }

    BackHandler {
        val currentPath = images.getOrNull(pagerState.currentPage)?.path.orEmpty()
        onExit(currentPath)
    }

    val currentImage = images[pagerState.currentPage]

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocusRequester)
            .focusable()
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (keyEvent.nativeKeyEvent.keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        if (pagerState.currentPage > 0) {
                            scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
                        }
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        if (pagerState.currentPage < images.lastIndex) {
                            scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                        }
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                        showOverlay = !showOverlay
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                        if (showOverlay) {
                            isSlideshowPlaying = !isSlideshowPlaying
                            if (isSlideshowPlaying) showOverlay = false
                        } else {
                            showOverlay = true
                        }
                        true
                    }
                    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                        isSlideshowPlaying = !isSlideshowPlaying
                        true
                    }
                    else -> false
                }
            }
    ) {
        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = 0,
            key = { index -> images[index].path },
            modifier = Modifier.fillMaxSize()
        ) { page ->
            val item = images[page]
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                SubcomposeAsyncImage(
                    model = WebDavImageModel(
                        server = server,
                        url = item.fullUrl,
                        lastModifiedMillis = item.lastModifiedMillis,
                        sizeBytes = item.sizeBytes,
                        isThumbnail = false,
                        targetWidthPx = WebDavImageModel.FULL_MAX_WIDTH,
                        targetHeightPx = WebDavImageModel.FULL_MAX_HEIGHT
                    ),
                    contentDescription = item.name,
                    contentScale = ContentScale.Fit,
                    loading = {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(color = NetflixColors.Red)
                            if (item.sizeBytes > 5L * 1024L * 1024L) {
                                Text(
                                    text = "正在加载原图 (${MediaFormatters.formatFileSize(item.sizeBytes)})...",
                                    color = NetflixColors.TextSecondary,
                                    fontSize = 14.sp
                                )
                            }
                        }
                    },
                    error = {
                        Text(
                            text = "图片加载失败: ${item.name}",
                            color = NetflixColors.Red,
                            fontSize = 16.sp
                        )
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        // Slideshow active badge
        AnimatedVisibility(
            visible = isSlideshowPlaying,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(24.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .background(Color(0xBB141414), RoundedCornerShape(20.dp))
                    .padding(horizontal = 14.dp, vertical = 7.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = null,
                    tint = NetflixColors.Red,
                    modifier = Modifier.size(16.dp)
                )
                Text(text = "幻灯片播放中", color = NetflixColors.White, fontSize = 13.sp)
            }
        }

        // Bottom info & control overlay
        AnimatedVisibility(
            visible = showOverlay,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomStart)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color(0xCC000000), Color(0xF0000000))
                        )
                    )
                    .padding(horizontal = 42.dp, vertical = 26.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = currentImage.name,
                        color = NetflixColors.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    val meta = listOf(
                        "${pagerState.currentPage + 1} / ${images.size}",
                        MediaFormatters.formatFileSize(currentImage.sizeBytes),
                        MediaFormatters.formatDateTime(currentImage.lastModifiedMillis),
                        "左右键切换  •  确定键${if (isSlideshowPlaying) "暂停" else "开启"}幻灯片"
                    ).joinToString("  •  ")
                    Text(
                        text = meta,
                        color = NetflixColors.TextSecondary,
                        fontSize = 13.sp
                    )
                }

                Surface(
                    onClick = {
                        isSlideshowPlaying = !isSlideshowPlaying
                        if (isSlideshowPlaying) showOverlay = false
                    },
                    shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(8.dp)),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = if (isSlideshowPlaying) NetflixColors.Red else NetflixColors.SurfaceElevated,
                        contentColor = NetflixColors.White,
                        focusedContainerColor = NetflixColors.White,
                        focusedContentColor = NetflixColors.Background
                    ),
                    border = ClickableSurfaceDefaults.border(
                        focusedBorder = Border(
                            border = BorderStroke(2.dp, NetflixColors.Red),
                            shape = RoundedCornerShape(8.dp)
                        )
                    )
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                    ) {
                        Icon(
                            imageVector = if (isSlideshowPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = if (isSlideshowPlaying) "暂停幻灯片" else "幻灯片播放",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}
