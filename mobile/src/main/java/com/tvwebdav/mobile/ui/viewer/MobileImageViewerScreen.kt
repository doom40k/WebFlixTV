package com.tvwebdav.mobile.ui.viewer

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.SubcomposeAsyncImage
import com.tvwebdav.player.data.image.WebDavImageModel
import com.tvwebdav.player.domain.model.MediaFormatters
import com.tvwebdav.player.domain.model.MediaItem
import com.tvwebdav.player.domain.model.WebDavServer
import kotlinx.coroutines.delay

/**
 * Memory-safe mobile full-screen photo gallery:
 * - beyondViewportPageCount = 0 prevents 20-40MB adjacent photos from competing or causing OOM.
 * - Supports pinch-to-zoom (1x-4x), drag panning while zoomed, double-tap zoom toggle, and slideshow.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MobileImageViewerScreen(
    server: WebDavServer,
    images: List<MediaItem>,
    initialIndex: Int,
    onExit: (lastViewedPath: String) -> Unit
) {
    if (images.isEmpty()) {
        LaunchedEffect(Unit) { onExit("") }
        return
    }

    val safeInitial = initialIndex.coerceIn(0, images.lastIndex)
    val pagerState = rememberPagerState(initialPage = safeInitial, pageCount = { images.size })
    var showChrome by remember { mutableStateOf(true) }
    var isSlideshow by remember { mutableStateOf(false) }
    var currentZoomScale by remember { mutableFloatStateOf(1f) }

    LaunchedEffect(isSlideshow) {
        while (isSlideshow) {
            delay(4_000)
            val next = (pagerState.currentPage + 1) % images.size
            pagerState.animateScrollToPage(next)
        }
    }

    LaunchedEffect(pagerState.currentPage) {
        currentZoomScale = 1f
    }

    BackHandler {
        onExit(images.getOrNull(pagerState.currentPage)?.path.orEmpty())
    }

    val currentItem = images[pagerState.currentPage]

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = 0,
            userScrollEnabled = currentZoomScale <= 1.05f,
            key = { index -> images[index].path },
            modifier = Modifier.fillMaxSize()
        ) { page ->
            val item = images[page]
            var scale by remember(item.path) { mutableFloatStateOf(1f) }
            var offset by remember(item.path) { mutableStateOf(Offset.Zero) }

            val transformState = rememberTransformableState { zoomChange, panChange, _ ->
                val newScale = (scale * zoomChange).coerceIn(1f, 4f)
                scale = newScale
                if (page == pagerState.currentPage) currentZoomScale = newScale
                if (newScale > 1.05f) {
                    val maxShift = (newScale - 1f) * 540f
                    offset = Offset(
                        x = (offset.x + panChange.x).coerceIn(-maxShift, maxShift),
                        y = (offset.y + panChange.y).coerceIn(-maxShift, maxShift)
                    )
                } else {
                    offset = Offset.Zero
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(item.path) {
                        detectTapGestures(
                            onTap = { showChrome = !showChrome },
                            onDoubleTap = {
                                if (scale > 1.1f) {
                                    scale = 1f
                                    offset = Offset.Zero
                                } else {
                                    scale = 2.5f
                                }
                                if (page == pagerState.currentPage) currentZoomScale = scale
                            }
                        )
                    }
                    .then(
                        if (scale > 1.02f) Modifier.transformable(state = transformState)
                        else Modifier.transformable(state = transformState, canPan = { false })
                    ),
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
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                            if (item.sizeBytes > 5L * 1024L * 1024L) {
                                Text(
                                    text = "正在加载原图 (${MediaFormatters.formatFileSize(item.sizeBytes)})...",
                                    color = Color(0xCCFFFFFF),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    },
                    error = {
                        Text(
                            text = "图片加载失败：${item.name}",
                            color = Color(0xFFFF8A80),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offset.x
                            translationY = offset.y
                        }
                )
            }
        }

        // Top translucent bar
        AnimatedVisibility(
            visible = showChrome,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent))
                    )
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 10.dp)
            ) {
                IconButton(onClick = { onExit(currentItem.path) }) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "返回",
                        tint = Color.White
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = currentItem.name,
                        color = Color.White,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${pagerState.currentPage + 1} / ${images.size} · ${MediaFormatters.formatFileSize(currentItem.sizeBytes)}",
                        color = Color(0xCCFFFFFF),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Surface(
                    onClick = { isSlideshow = !isSlideshow },
                    shape = CircleShape,
                    color = if (isSlideshow) MaterialTheme.colorScheme.primary else Color(0x55FFFFFF),
                    modifier = Modifier
                        .padding(end = 8.dp)
                        .size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isSlideshow) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = "幻灯片",
                            tint = Color.White
                        )
                    }
                }
            }
        }

        // Bottom info strip
        AnimatedVisibility(
            visible = showChrome,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000)))
                    )
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 16.dp)
            ) {
                val dateText = MediaFormatters.formatDateTime(currentItem.lastModifiedMillis)
                Text(
                    text = "双指缩放 · 双击放大 · 修改于 $dateText",
                    color = Color(0xCCFFFFFF),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}
