package com.tvwebdav.mobile.ui.player

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.tvwebdav.mobile.playback.MobileAudioPlayMode
import com.tvwebdav.mobile.playback.MobilePlaybackController
import com.tvwebdav.mobile.ui.components.SleepTimerBottomSheet
import com.tvwebdav.mobile.ui.theme.MobileLightPalette
import com.tvwebdav.player.domain.model.MediaFormatters
import com.tvwebdav.player.domain.model.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale

private data class LightDecodedArtwork(
    val trackPath: String,
    val coverBitmap: ImageBitmap,
    val backdropBitmap: ImageBitmap,
    val accentColor: Color
)

/**
 * Light-Mode Material 3 Expressive Mobile Music Player:
 * - Soft luminous light frosted-glass embedded cover backdrop with extracted pastel accent tint.
 * - Background playback backed by [MobilePlaybackService] (Hardware Audio Offload + 30-90s burst buffer).
 * - Lifecycle-aware progress polling: 0 CPU wakeups when screen is turned off or app is backgrounded.
 * - Built-in Sleep Timer BottomSheet (15/30/45/60m, custom, End-Of-Track, 5s fade-out).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MobileAudioPlayerScreen(
    playbackController: MobilePlaybackController,
    onCollapseToBrowser: (lastPlayedPath: String) -> Unit
) {
    val state by playbackController.state.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current

    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var isDraggingSlider by remember { mutableStateOf(false) }
    var sliderDragFraction by remember { mutableFloatStateOf(0f) }

    var showSleepTimerSheet by remember { mutableStateOf(false) }
    var showPlaylistSheet by remember { mutableStateOf(false) }
    var decodedArtwork by remember { mutableStateOf<LightDecodedArtwork?>(null) }

    val currentItem = state.currentItem

    // Zero-power background discipline: ONLY poll playback timeline while screen is STARTED
    LaunchedEffect(lifecycleOwner, playbackController) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val player = playbackController.getPlayer()
                if (player != null) {
                    if (!isDraggingSlider) {
                        positionMs = player.currentPosition.coerceAtLeast(0L)
                    }
                    val dur = player.duration
                    if (dur > 0L) durationMs = dur
                }
                delay(400)
            }
        }
    }

    // Decode embedded artwork off main thread into crisp cover + airy light frosted-glass backdrop
    LaunchedEffect(currentItem?.path, state.artworkBytes) {
        val path = currentItem?.path ?: return@LaunchedEffect
        val bytes = state.artworkBytes
        if (bytes == null || bytes.isEmpty()) {
            decodedArtwork = null
            return@LaunchedEffect
        }
        val decoded = withContext(Dispatchers.Default) {
            decodeLightCoverAndBackdrop(bytes, path)
        }
        if (decoded != null) {
            decodedArtwork = decoded
        }
    }

    BackHandler {
        onCollapseToBrowser(currentItem?.path.orEmpty())
    }

    val activeArtwork = decodedArtwork?.takeIf { it.trackPath == currentItem?.path }
    val accentColor = activeArtwork?.accentColor ?: MaterialTheme.colorScheme.primary
    val isLossless = state.audioSpecs.isLossless || (currentItem?.isLosslessAudio == true)

    val displayedPositionMs = if (isDraggingSlider && durationMs > 0L) {
        (sliderDragFraction * durationMs).toLong()
    } else positionMs
    val progressFraction = if (isDraggingSlider) {
        sliderDragFraction
    } else if (durationMs > 0L) {
        (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MobileLightPalette.Background)
    ) {
        // Layer 1: Luminous Light Frosted-Glass Embedded Cover Background
        Crossfade(
            targetState = activeArtwork?.backdropBitmap,
            animationSpec = tween(durationMillis = 700),
            label = "mobile_light_cover_backdrop",
            modifier = Modifier.fillMaxSize()
        ) { backdrop ->
            if (backdrop != null) {
                val blurMod = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    Modifier.blur(20.dp)
                } else Modifier
                Image(
                    bitmap = backdrop,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    filterQuality = FilterQuality.High,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(blurMod)
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    accentColor.copy(alpha = 0.16f),
                                    MobileLightPalette.Background,
                                    MobileLightPalette.SurfaceContainerLow
                                )
                            )
                        )
                )
            }
        }

        // Bright porcelain frosted-glass veil keeping dark ink ultra-legible while radiating cover hues
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color(0xB8FAF9FC),
                        0.48f to Color(0xCCFAF9FC),
                        1.0f to Color(0xEBFAF9FC)
                    )
                )
        )

        // Layer 2: Expressive Light Portrait Music Layout
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top Bar: Collapse (keeps background play) + Track index + Sleep Timer pill
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Surface(
                    onClick = { onCollapseToBrowser(currentItem?.path.orEmpty()) },
                    shape = CircleShape,
                    color = Color(0x99FFFFFF),
                    modifier = Modifier.size(42.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = "最小化后台播放",
                            tint = MobileLightPalette.OnSurface
                        )
                    }
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "正在播放",
                        style = MaterialTheme.typography.labelMedium,
                        color = MobileLightPalette.OnSurfaceVariant
                    )
                    Text(
                        text = "${state.currentIndex + 1} / ${state.playlist.size}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MobileLightPalette.Outline
                    )
                }

                // Sleep Timer Pill Button
                Surface(
                    onClick = { showSleepTimerSheet = true },
                    shape = RoundedCornerShape(20.dp),
                    color = if (state.sleepTimer.isActive) MaterialTheme.colorScheme.primaryContainer
                    else Color(0x99FFFFFF)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Bedtime,
                            contentDescription = "睡眠定时",
                            tint = if (state.sleepTimer.isActive) MaterialTheme.colorScheme.primary
                            else MobileLightPalette.OnSurface,
                            modifier = Modifier.size(18.dp)
                        )
                        if (state.sleepTimer.isActive) {
                            Text(
                                text = state.sleepTimer.formatShortLabel(),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // Center Floating Rounded Album Art Card with soft pastel halo
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .drawBehind {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    accentColor.copy(alpha = 0.30f),
                                    Color.Transparent
                                ),
                                center = center,
                                radius = size.minDimension * 0.52f
                            ),
                            radius = size.minDimension * 0.52f,
                            center = center
                        )
                    }
            ) {
                Box(
                    modifier = Modifier
                        .size(276.dp)
                        .shadow(24.dp, RoundedCornerShape(28.dp), ambientColor = accentColor, spotColor = accentColor)
                        .clip(RoundedCornerShape(28.dp))
                        .background(Color.White)
                        .border(1.5.dp, Color(0xCCFFFFFF), RoundedCornerShape(28.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Crossfade(
                        targetState = activeArtwork?.coverBitmap,
                        animationSpec = tween(420),
                        label = "mobile_album_cover"
                    ) { cover ->
                        if (cover != null) {
                            Image(
                                bitmap = cover,
                                contentDescription = state.displayTitle,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        if (isLossless) MobileLightPalette.LosslessBadgeBg
                                        else MobileLightPalette.AudioBadgeBg
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Album,
                                    contentDescription = null,
                                    tint = if (isLossless) MobileLightPalette.LosslessBadgeFg
                                    else MobileLightPalette.AudioBadgeFg,
                                    modifier = Modifier.size(104.dp)
                                )
                            }
                        }
                    }

                    if (state.isBuffering) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color(0x55FFFFFF)),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = accentColor)
                        }
                    }
                }
            }

            // Song Title, Artist/Album, Hi-Res/Lossless Quality Strip
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = state.displayTitle.ifBlank { "未知曲目" },
                    style = MaterialTheme.typography.headlineMedium,
                    fontSize = 23.sp,
                    color = MobileLightPalette.OnSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = state.displaySubtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MobileLightPalette.OnSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(10.dp))

                // Quality / Lossless Spec Pills
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (state.audioSpecs.isHiRes) {
                        MobileAudioPill("HI-RES", MobileLightPalette.LosslessBadgeBg, MobileLightPalette.LosslessBadgeFg)
                    } else if (isLossless) {
                        MobileAudioPill("LOSSLESS", MobileLightPalette.LosslessBadgeBg, MobileLightPalette.LosslessBadgeFg)
                    }
                    val fmt = state.audioSpecs.codecLabel.ifBlank {
                        currentItem?.extension?.uppercase(Locale.US).orEmpty()
                    }
                    if (fmt.isNotBlank()) {
                        MobileAudioPill(fmt, Color(0xCCFFFFFF), MobileLightPalette.OnSurface)
                    }
                    val techDetail = buildList {
                        if (state.audioSpecs.sampleRateLabel.isNotBlank()) add(state.audioSpecs.sampleRateLabel)
                        if (state.audioSpecs.bitDepthLabel.isNotBlank()) add(state.audioSpecs.bitDepthLabel)
                        if (state.audioSpecs.bitrateLabel.isNotBlank()) add(state.audioSpecs.bitrateLabel)
                    }.joinToString(" · ")
                    if (techDetail.isNotBlank()) {
                        Text(
                            text = techDetail,
                            style = MaterialTheme.typography.labelSmall,
                            color = MobileLightPalette.OnSurfaceVariant
                        )
                    }
                }

                if (state.errorMessage != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = state.errorMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Draggable Material 3 Timeline Slider
            Column(modifier = Modifier.fillMaxWidth()) {
                Slider(
                    value = progressFraction,
                    onValueChange = { frac ->
                        isDraggingSlider = true
                        sliderDragFraction = frac
                    },
                    onValueChangeFinished = {
                        if (durationMs > 0L) {
                            playbackController.seekTo((sliderDragFraction * durationMs).toLong())
                        }
                        isDraggingSlider = false
                    },
                    colors = SliderDefaults.colors(
                        thumbColor = accentColor,
                        activeTrackColor = accentColor,
                        inactiveTrackColor = accentColor.copy(alpha = 0.20f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = MediaFormatters.formatDuration(displayedPositionMs),
                        style = MaterialTheme.typography.labelMedium,
                        color = MobileLightPalette.OnSurfaceVariant
                    )
                    Text(
                        text = MediaFormatters.formatDuration(durationMs),
                        style = MaterialTheme.typography.labelMedium,
                        color = MobileLightPalette.OnSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Expressive Touch Control Row
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp)
            ) {
                val modeIcon = when (state.playMode) {
                    MobileAudioPlayMode.REPEAT_ALL -> Icons.Rounded.Repeat
                    MobileAudioPlayMode.REPEAT_ONE -> Icons.Rounded.RepeatOne
                    MobileAudioPlayMode.SHUFFLE -> Icons.Rounded.Shuffle
                }
                IconButton(onClick = playbackController::cycleAudioPlayMode) {
                    Icon(
                        imageVector = modeIcon,
                        contentDescription = state.playMode.label,
                        tint = MobileLightPalette.OnSurfaceVariant,
                        modifier = Modifier.size(26.dp)
                    )
                }

                IconButton(
                    onClick = playbackController::skipPrevious,
                    modifier = Modifier.size(52.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipPrevious,
                        contentDescription = "上一首",
                        tint = MobileLightPalette.OnSurface,
                        modifier = Modifier.size(36.dp)
                    )
                }

                // Large Expressive Play/Pause Squircle
                Surface(
                    onClick = playbackController::togglePlayPause,
                    shape = RoundedCornerShape(26.dp),
                    color = accentColor,
                    contentColor = Color.White,
                    shadowElevation = 8.dp,
                    modifier = Modifier.size(74.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (state.isPlaying) "暂停" else "播放",
                            modifier = Modifier.size(38.dp)
                        )
                    }
                }

                IconButton(
                    onClick = playbackController::skipNext,
                    modifier = Modifier.size(52.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = "下一首",
                        tint = MobileLightPalette.OnSurface,
                        modifier = Modifier.size(36.dp)
                    )
                }

                IconButton(onClick = { showPlaylistSheet = true }) {
                    Icon(
                        imageVector = Icons.Rounded.QueueMusic,
                        contentDescription = "播放列表",
                        tint = MobileLightPalette.OnSurfaceVariant,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
        }
    }

    if (showSleepTimerSheet) {
        SleepTimerBottomSheet(
            sleepTimer = state.sleepTimer,
            onSelectMinutes = playbackController::setSleepTimerMinutes,
            onSelectEndOfTrack = playbackController::setSleepTimerEndOfTrack,
            onCancelTimer = playbackController::cancelSleepTimer,
            onDismiss = { showSleepTimerSheet = false }
        )
    }

    if (showPlaylistSheet) {
        MobileAudioPlaylistSheet(
            playlist = state.playlist,
            currentIndex = state.currentIndex,
            onSelect = { idx ->
                playbackController.selectTrackIndex(idx)
                showPlaylistSheet = false
            },
            onDismiss = { showPlaylistSheet = false }
        )
    }
}

@Composable
private fun MobileAudioPill(text: String, bg: Color, fg: Color) {
    Surface(
        color = bg,
        shape = RoundedCornerShape(8.dp)
    ) {
        Text(
            text = text,
            color = fg,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MobileAudioPlaylistSheet(
    playlist: List<MediaItem>,
    currentIndex: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (currentIndex - 2).coerceAtLeast(0))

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
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp)
        ) {
            Text(
                text = "当前目录歌单 (${playlist.size} 首)",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(bottom = 12.dp)
            )
            LazyColumn(
                state = listState,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 4.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
            ) {
                itemsIndexed(playlist, key = { _, item -> item.path }) { idx, item ->
                    val isCurrent = idx == currentIndex
                    Surface(
                        onClick = { onSelect(idx) },
                        shape = RoundedCornerShape(14.dp),
                        color = if (isCurrent) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp)
                        ) {
                            if (isCurrent) {
                                Icon(
                                    imageVector = Icons.Rounded.MusicNote,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            } else {
                                Text(
                                    text = "${idx + 1}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.outline,
                                    modifier = Modifier.width(22.dp)
                                )
                            }
                            Text(
                                text = item.displayNameWithoutExt,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                color = if (isCurrent) MaterialTheme.colorScheme.onPrimaryContainer
                                else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = item.extension.uppercase(Locale.US),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun decodeLightCoverAndBackdrop(bytes: ByteArray, trackPath: String): LightDecodedArtwork? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

    var sample = 1
    while ((bounds.outWidth / sample) > 800 || (bounds.outHeight / sample) > 800) {
        sample *= 2
    }
    val coverBitmap = runCatching {
        BitmapFactory.decodeByteArray(
            bytes,
            0,
            bytes.size,
            BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inMutable = false
            }
        )
    }.getOrNull() ?: return null

    val w = 128
    val h = 128
    val scaled = Bitmap.createScaledBitmap(coverBitmap, w, h, true)
    val pixels = IntArray(w * h)
    scaled.getPixels(pixels, 0, w, 0, 0, w, h)
    if (scaled !== coverBitmap) scaled.recycle()

    val hsv = FloatArray(3)
    var bestWeight = 0f
    var bestR = 198
    var bestG = 40
    var bestB = 40

    for (i in pixels.indices) {
        val px = pixels[i]
        val r = (px shr 16) and 0xFF
        val g = (px shr 8) and 0xFF
        val b = px and 0xFF
        AndroidColor.RGBToHSV(r, g, b, hsv)

        if (i % 9 == 0 && hsv[1] > 0.25f && hsv[2] in 0.2f..0.92f) {
            val wScore = hsv[1] * hsv[1] * hsv[2]
            if (wScore > bestWeight) {
                bestWeight = wScore
                bestR = r
                bestG = g
                bestB = b
            }
        }
        // Soft pastel boost for Light Frosted Glass
        hsv[1] = (hsv[1] * 1.25f).coerceIn(0f, 1f)
        hsv[2] = (hsv[2] * 0.85f + 0.15f).coerceIn(0.25f, 1f)
        pixels[i] = AndroidColor.HSVToColor(hsv)
    }

    val accentHsv = FloatArray(3)
    AndroidColor.RGBToHSV(bestR, bestG, bestB, accentHsv)
    accentHsv[1] = accentHsv[1].coerceIn(0.45f, 0.85f)
    accentHsv[2] = accentHsv[2].coerceIn(0.40f, 0.68f) // High contrast against light porcelain background
    val accentColor = Color(AndroidColor.HSVToColor(accentHsv))

    val temp = IntArray(w * h)
    repeat(3) {
        blurH(pixels, temp, w, h, radius = 8)
        blurV(temp, pixels, w, h, radius = 8)
    }
    val backdrop = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
        setPixels(pixels, 0, w, 0, 0, w, h)
    }

    return LightDecodedArtwork(
        trackPath = trackPath,
        coverBitmap = coverBitmap.asImageBitmap(),
        backdropBitmap = backdrop.asImageBitmap(),
        accentColor = accentColor
    )
}

private fun blurH(src: IntArray, dst: IntArray, w: Int, h: Int, radius: Int) {
    val div = radius * 2 + 1
    for (y in 0 until h) {
        val row = y * w
        var rSum = 0; var gSum = 0; var bSum = 0
        for (i in -radius..radius) {
            val px = src[row + i.coerceIn(0, w - 1)]
            rSum += (px shr 16) and 0xFF; gSum += (px shr 8) and 0xFF; bSum += px and 0xFF
        }
        for (x in 0 until w) {
            dst[row + x] = (0xFF shl 24) or ((rSum / div) shl 16) or ((gSum / div) shl 8) or (bSum / div)
            val rem = src[row + (x - radius).coerceIn(0, w - 1)]
            val add = src[row + (x + radius + 1).coerceIn(0, w - 1)]
            rSum += ((add shr 16) and 0xFF) - ((rem shr 16) and 0xFF)
            gSum += ((add shr 8) and 0xFF) - ((rem shr 8) and 0xFF)
            bSum += (add and 0xFF) - (rem and 0xFF)
        }
    }
}

private fun blurV(src: IntArray, dst: IntArray, w: Int, h: Int, radius: Int) {
    val div = radius * 2 + 1
    for (x in 0 until w) {
        var rSum = 0; var gSum = 0; var bSum = 0
        for (i in -radius..radius) {
            val px = src[i.coerceIn(0, h - 1) * w + x]
            rSum += (px shr 16) and 0xFF; gSum += (px shr 8) and 0xFF; bSum += px and 0xFF
        }
        for (y in 0 until h) {
            dst[y * w + x] = (0xFF shl 24) or ((rSum / div) shl 16) or ((gSum / div) shl 8) or (bSum / div)
            val rem = src[(y - radius).coerceIn(0, h - 1) * w + x]
            val add = src[(y + radius + 1).coerceIn(0, h - 1) * w + x]
            rSum += ((add shr 16) and 0xFF) - ((rem shr 16) and 0xFF)
            gSum += ((add shr 8) and 0xFF) - ((rem shr 8) and 0xFF)
            bSum += (add and 0xFF) - (rem and 0xFF)
        }
    }
}
