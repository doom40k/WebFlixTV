package com.tvwebdav.mobile.ui.player

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.media.AudioManager
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Subtitles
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.tvwebdav.mobile.playback.MobilePlaybackController
import com.tvwebdav.mobile.playback.MobileTrackOption
import com.tvwebdav.mobile.ui.components.SleepTimerBottomSheet
import com.tvwebdav.player.domain.model.MediaFormatters
import kotlinx.coroutines.delay
import kotlin.math.abs

private enum class MobileVideoSheet {
    NONE,
    MORE_OPTIONS,
    AUDIO_TRACKS,
    SUBTITLES,
    SPEED,
    SLEEP_TIMER
}

private enum class MobileVideoResize(val label: String, val mode: Int) {
    FIT("适应屏幕", AspectRatioFrameLayout.RESIZE_MODE_FIT),
    ZOOM("铺满裁剪", AspectRatioFrameLayout.RESIZE_MODE_ZOOM),
    FILL("拉伸填充", AspectRatioFrameLayout.RESIZE_MODE_FILL)
}

private enum class DragGestureMode {
    NONE,
    SEEK,
    BRIGHTNESS,
    VOLUME
}

/**
 * Mobile touch-first video player backed by [MobilePlaybackController] & [MobilePlaybackService]:
 * - Full gestures: tap controls, double-tap -10s / play-pause / +10s, horizontal scrub seek,
 *   left-vertical brightness, right-vertical media volume.
 * - Low-power background audio-only mode: disables `C.TRACK_TYPE_VIDEO` when minimized or
 *   when tapping "后台听音" so hardware video decoder & GPU shut down immediately!
 * - Embedded audio & subtitle switching (no external subtitle scanning) + Sleep Timer sheet.
 */
@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MobileVideoPlayerScreen(
    playbackController: MobilePlaybackController,
    onMinimizeToBackgroundAudio: (lastPlayedPath: String) -> Unit,
    onExitAndStop: (lastPlayedPath: String) -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val lifecycleOwner = LocalLifecycleOwner.current
    val configuration = LocalConfiguration.current
    val isCompactPortrait = configuration.orientation != Configuration.ORIENTATION_LANDSCAPE &&
        configuration.screenWidthDp < 560
    val state by playbackController.state.collectAsStateWithLifecycle()
    val activePlayer by playbackController.activePlayer.collectAsStateWithLifecycle()

    var showControls by remember { mutableStateOf(true) }
    var controlsTouchTick by remember { mutableIntStateOf(0) }
    var activeSheet by remember { mutableStateOf(MobileVideoSheet.NONE) }
    var resizeOption by remember { mutableStateOf(MobileVideoResize.FIT) }
    var isLandscapeLocked by remember { mutableStateOf(false) }

    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var isDraggingSlider by remember { mutableStateOf(false) }
    var sliderDragFraction by remember { mutableFloatStateOf(0f) }

    // Gesture HUD overlay text (e.g., "亮度 72%", "音量 60%", "+10s", "跳转 01:24 / 12:30")
    var gestureHudText by remember { mutableStateOf<String?>(null) }
    var hudHideTick by remember { mutableIntStateOf(0) }

    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }

    // Keep screen awake ONLY while watching video in foreground
    DisposableEffect(Unit) {
        val window = activity?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    // Automatically disable C.TRACK_TYPE_VIDEO when user switches apps/locks screen (power saving!)
    // and re-enable seamlessly when returning to the video screen.
    DisposableEffect(lifecycleOwner, playbackController) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    playbackController.setVideoBackgroundAudioOnly(false)
                }
                Lifecycle.Event.ON_STOP -> {
                    playbackController.persistVideoProgressNow()
                    val cur = playbackController.state.value
                    if (cur.isPlaying) {
                        if (cur.backgroundAudioForVideoEnabled) {
                            playbackController.setVideoBackgroundAudioOnly(true)
                        } else {
                            playbackController.togglePlayPause()
                        }
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Auto-hide video overlay after 4 seconds while playing
    LaunchedEffect(showControls, state.isPlaying, activeSheet, controlsTouchTick) {
        if (showControls && state.isPlaying && activeSheet == MobileVideoSheet.NONE) {
            delay(4_000)
            showControls = false
        }
    }

    // Auto-hide gesture HUD pill
    LaunchedEffect(hudHideTick) {
        if (gestureHudText != null) {
            delay(1_100)
            gestureHudText = null
        }
    }

    // Lifecycle-aware timeline polling (0 CPU wakeups while backgrounded)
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

    fun showHud(text: String) {
        gestureHudText = text
        hudHideTick++
    }

    fun toggleOrientation() {
        isLandscapeLocked = !isLandscapeLocked
        activity?.requestedOrientation = if (isLandscapeLocked) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    fun minimizeToAudioBackground() {
        playbackController.persistVideoProgressNow()
        playbackController.setVideoBackgroundAudioOnly(true)
        onMinimizeToBackgroundAudio(state.currentItem?.path.orEmpty())
    }

    fun exitVideoCompletely() {
        val lastPath = state.currentItem?.path.orEmpty()
        playbackController.stopAndRelease()
        onExitAndStop(lastPath)
    }

    BackHandler {
        if (activeSheet != MobileVideoSheet.NONE) {
            activeSheet = MobileVideoSheet.NONE
        } else {
            exitVideoCompletely()
        }
    }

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
            .background(Color.Black)
    ) {
        // Hardware-accelerated Media3 PlayerView surface
        if (activePlayer != null) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        keepScreenOn = true
                        resizeMode = resizeOption.mode
                        player = activePlayer
                    }
                },
                update = { view ->
                    if (view.player !== activePlayer) view.player = activePlayer
                    view.resizeMode = resizeOption.mode
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        // Full-screen Gesture Layer (Tap, Double-Tap, Scrub Seek, Brightness, Volume)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = {
                            showControls = !showControls
                            controlsTouchTick++
                        },
                        onDoubleTap = { offset ->
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            when {
                                offset.x < w * 0.35f -> {
                                    playbackController.seekRelative(-10_000L)
                                    showHud("快退 10 秒")
                                }
                                offset.x > w * 0.65f -> {
                                    playbackController.seekRelative(10_000L)
                                    showHud("快进 10 秒")
                                }
                                else -> {
                                    playbackController.togglePlayPause()
                                    showHud(if (playbackController.state.value.isPlaying) "播放" else "暂停")
                                }
                            }
                        }
                    )
                }
                .pointerInput(Unit) {
                    var dragMode = DragGestureMode.NONE
                    var startPosMs = 0L
                    var accumulatedX = 0f
                    var startBrightness = 0.5f
                    var startVolume = 0.5f
                    var dragTargetMs = 0L

                    detectDragGestures(
                        onDragStart = { startOffset ->
                            dragMode = DragGestureMode.NONE
                            accumulatedX = 0f
                            startPosMs = playbackController.getPlayer()?.currentPosition?.coerceAtLeast(0L) ?: 0L
                            dragTargetMs = startPosMs

                            val currentWinBright = activity?.window?.attributes?.screenBrightness ?: -1f
                            startBrightness = if (currentWinBright in 0f..1f) currentWinBright else 0.5f

                            val maxVol = audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC)?.coerceAtLeast(1) ?: 15
                            val curVol = audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: (maxVol / 2)
                            startVolume = curVol.toFloat() / maxVol.toFloat()
                        },
                        onDragEnd = {
                            if (dragMode == DragGestureMode.SEEK && durationMs > 0L) {
                                playbackController.seekTo(dragTargetMs)
                            }
                            dragMode = DragGestureMode.NONE
                        },
                        onDragCancel = {
                            dragMode = DragGestureMode.NONE
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            if (dragMode == DragGestureMode.NONE) {
                                dragMode = if (abs(dragAmount.x) > abs(dragAmount.y) * 1.2f) {
                                    DragGestureMode.SEEK
                                } else if (change.position.x < size.width / 2f) {
                                    DragGestureMode.BRIGHTNESS
                                } else {
                                    DragGestureMode.VOLUME
                                }
                            }

                            when (dragMode) {
                                DragGestureMode.SEEK -> {
                                    if (durationMs > 0L) {
                                        accumulatedX += dragAmount.x
                                        val deltaMs = ((accumulatedX / size.width.coerceAtLeast(1)) * 90_000f).toLong()
                                        dragTargetMs = (startPosMs + deltaMs).coerceIn(0L, durationMs)
                                        positionMs = dragTargetMs
                                        showHud("${MediaFormatters.formatDuration(dragTargetMs)} / ${MediaFormatters.formatDuration(durationMs)}")
                                    }
                                }
                                DragGestureMode.BRIGHTNESS -> {
                                    val delta = -dragAmount.y / (size.height.coerceAtLeast(1) * 0.75f)
                                    startBrightness = (startBrightness + delta).coerceIn(0.05f, 1.0f)
                                    activity?.window?.let { win ->
                                        val lp = win.attributes
                                        lp.screenBrightness = startBrightness
                                        win.attributes = lp
                                    }
                                    showHud("亮度 ${(startBrightness * 100).toInt()}%")
                                }
                                DragGestureMode.VOLUME -> {
                                    val delta = -dragAmount.y / (size.height.coerceAtLeast(1) * 0.75f)
                                    startVolume = (startVolume + delta).coerceIn(0f, 1f)
                                    val maxVol = audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC)?.coerceAtLeast(1) ?: 15
                                    val targetVol = (startVolume * maxVol).toInt().coerceIn(0, maxVol)
                                    audioManager?.setStreamVolume(AudioManager.STREAM_MUSIC, targetVol, 0)
                                    showHud("音量 ${(startVolume * 100).toInt()}%")
                                }
                                DragGestureMode.NONE -> Unit
                            }
                        }
                    )
                }
        )

        // Buffering Spinner
        if (state.isBuffering) {
            CircularProgressIndicator(
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.align(Alignment.Center)
            )
        }

        // Gesture Feedback HUD Pill
        AnimatedVisibility(
            visible = gestureHudText != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Surface(
                color = Color(0xCC121318),
                shape = RoundedCornerShape(18.dp)
            ) {
                Text(
                    text = gestureHudText.orEmpty(),
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                )
            }
        }

        // Interactive Overlay Controls
        AnimatedVisibility(
            visible = showControls,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // Top Bar
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .background(Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent)))
                        .statusBarsPadding()
                        .padding(horizontal = 10.dp, vertical = 10.dp)
                ) {
                    IconButton(onClick = ::exitVideoCompletely) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "退出播放",
                            tint = Color.White
                        )
                    }
                    Text(
                        text = state.displayTitle.ifBlank { "视频播放" },
                        color = Color.White,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )

                    // Low-Power Background Audio-Only Mode button
                    Surface(
                        onClick = ::minimizeToAudioBackground,
                        shape = RoundedCornerShape(18.dp),
                        color = Color(0x44FFFFFF)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Headphones,
                                contentDescription = "后台听音",
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "后台听音",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    // Sleep Timer button
                    IconButton(onClick = { activeSheet = MobileVideoSheet.SLEEP_TIMER }) {
                        Icon(
                            imageVector = Icons.Rounded.Bedtime,
                            contentDescription = "睡眠定时",
                            tint = if (state.sleepTimer.isActive) Color(0xFFFFB74D) else Color.White
                        )
                    }

                    // Rotate Screen button
                    IconButton(onClick = ::toggleOrientation) {
                        Icon(
                            imageVector = Icons.Rounded.ScreenRotation,
                            contentDescription = "旋转横竖屏",
                            tint = Color.White
                        )
                    }
                }

                // Bottom Controls Bar
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xDD000000))))
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    if (state.errorMessage != null) {
                        Text(
                            text = state.errorMessage.orEmpty(),
                            color = Color(0xFFFF8A80),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(bottom = 6.dp)
                        )
                    }

                    // Timeline Row
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = MediaFormatters.formatDuration(displayedPositionMs),
                            color = Color.White,
                            fontSize = 12.sp
                        )
                        Slider(
                            value = progressFraction,
                            onValueChange = { frac ->
                                isDraggingSlider = true
                                sliderDragFraction = frac
                                controlsTouchTick++
                            },
                            onValueChangeFinished = {
                                if (durationMs > 0L) {
                                    playbackController.seekTo((sliderDragFraction * durationMs).toLong())
                                }
                                isDraggingSlider = false
                            },
                            colors = SliderDefaults.colors(
                                thumbColor = MaterialTheme.colorScheme.primary,
                                activeTrackColor = MaterialTheme.colorScheme.primary,
                                inactiveTrackColor = Color(0x55FFFFFF)
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = MediaFormatters.formatDuration(durationMs),
                            color = Color(0xCCFFFFFF),
                            fontSize = 12.sp
                        )
                    }

                    // Play/Pause + Track/Subtitle/Speed/Aspect Row
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            IconButton(
                                onClick = {
                                    playbackController.skipPrevious()
                                    controlsTouchTick++
                                },
                                enabled = state.playlist.size > 1
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SkipPrevious,
                                    contentDescription = "上一个",
                                    tint = if (state.playlist.size > 1) Color.White else Color(0x55FFFFFF)
                                )
                            }
                            Surface(
                                onClick = {
                                    playbackController.togglePlayPause()
                                    controlsTouchTick++
                                },
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(44.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = if (state.isPlaying) "暂停" else "播放",
                                        tint = Color.White,
                                        modifier = Modifier.size(26.dp)
                                    )
                                }
                            }
                            IconButton(
                                onClick = {
                                    playbackController.skipNext()
                                    controlsTouchTick++
                                },
                                enabled = state.playlist.size > 1
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SkipNext,
                                    contentDescription = "下一个",
                                    tint = if (state.playlist.size > 1) Color.White else Color(0x55FFFFFF)
                                )
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (isCompactPortrait) {
                                IconButton(
                                    onClick = {
                                        activeSheet = MobileVideoSheet.MORE_OPTIONS
                                        controlsTouchTick++
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.MoreHoriz,
                                        contentDescription = "更多选项",
                                        tint = Color.White,
                                        modifier = Modifier.size(26.dp)
                                    )
                                }
                            } else {
                                VideoActionChip(
                                    icon = Icons.Rounded.Audiotrack,
                                    label = "音轨(${state.audioTracks.size})",
                                    onClick = { activeSheet = MobileVideoSheet.AUDIO_TRACKS }
                                )
                                VideoActionChip(
                                    icon = Icons.Rounded.Subtitles,
                                    label = "字幕(${state.subtitleTracks.size})",
                                    onClick = { activeSheet = MobileVideoSheet.SUBTITLES }
                                )
                                VideoActionChip(
                                    icon = Icons.Rounded.Speed,
                                    label = "${state.playbackSpeed}x",
                                    onClick = { activeSheet = MobileVideoSheet.SPEED }
                                )
                                IconButton(
                                    onClick = {
                                        val all = MobileVideoResize.entries
                                        resizeOption = all[(resizeOption.ordinal + 1) % all.size]
                                        showHud(resizeOption.label)
                                        controlsTouchTick++
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.AspectRatio,
                                        contentDescription = "画面比例",
                                        tint = Color.White
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Light Material 3 ModalBottomSheets for More Options, Audio Tracks, Embedded Subtitles, Speed, Sleep Timer
    when (activeSheet) {
        MobileVideoSheet.MORE_OPTIONS -> {
            MobileVideoMoreSheet(
                audioTrackCount = state.audioTracks.size,
                subtitleTrackCount = state.subtitleTracks.size,
                subtitlesDisabled = state.subtitlesDisabled,
                playbackSpeed = state.playbackSpeed,
                resizeOption = resizeOption,
                sleepTimerLabel = state.sleepTimer.formatShortLabel().ifBlank { "未开启" },
                onOpenAudioTracks = { activeSheet = MobileVideoSheet.AUDIO_TRACKS },
                onOpenSubtitles = { activeSheet = MobileVideoSheet.SUBTITLES },
                onOpenSpeed = { activeSheet = MobileVideoSheet.SPEED },
                onSelectResize = { mode ->
                    resizeOption = mode
                    showHud(mode.label)
                },
                onOpenSleepTimer = { activeSheet = MobileVideoSheet.SLEEP_TIMER },
                onDismiss = { activeSheet = MobileVideoSheet.NONE }
            )
        }
        MobileVideoSheet.AUDIO_TRACKS -> {
            MobileTrackPickerSheet(
                title = "内嵌音轨",
                tracks = state.audioTracks,
                allowDisable = false,
                isDisabled = false,
                onSelect = { opt ->
                    playbackController.selectEmbeddedTrack(opt, C.TRACK_TYPE_AUDIO)
                    activeSheet = MobileVideoSheet.NONE
                },
                onDisable = {},
                onDismiss = { activeSheet = MobileVideoSheet.NONE }
            )
        }
        MobileVideoSheet.SUBTITLES -> {
            MobileTrackPickerSheet(
                title = "内嵌字幕",
                tracks = state.subtitleTracks,
                allowDisable = true,
                isDisabled = state.subtitlesDisabled,
                onSelect = { opt ->
                    playbackController.selectEmbeddedTrack(opt, C.TRACK_TYPE_TEXT)
                    activeSheet = MobileVideoSheet.NONE
                },
                onDisable = {
                    playbackController.disableSubtitles()
                    activeSheet = MobileVideoSheet.NONE
                },
                onDismiss = { activeSheet = MobileVideoSheet.NONE }
            )
        }
        MobileVideoSheet.SPEED -> {
            MobileSpeedPickerSheet(
                currentSpeed = state.playbackSpeed,
                onSelectSpeed = { spd ->
                    playbackController.setPlaybackSpeed(spd)
                    activeSheet = MobileVideoSheet.NONE
                },
                onDismiss = { activeSheet = MobileVideoSheet.NONE }
            )
        }
        MobileVideoSheet.SLEEP_TIMER -> {
            SleepTimerBottomSheet(
                sleepTimer = state.sleepTimer,
                onSelectMinutes = playbackController::setSleepTimerMinutes,
                onSelectEndOfTrack = playbackController::setSleepTimerEndOfTrack,
                onCancelTimer = playbackController::cancelSleepTimer,
                onDismiss = { activeSheet = MobileVideoSheet.NONE }
            )
        }
        MobileVideoSheet.NONE -> Unit
    }
}

@Composable
private fun VideoActionChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = Color(0x38FFFFFF)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
        ) {
            Icon(imageVector = icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(16.dp))
            Text(
                text = label,
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MobileVideoMoreSheet(
    audioTrackCount: Int,
    subtitleTrackCount: Int,
    subtitlesDisabled: Boolean,
    playbackSpeed: Float,
    resizeOption: MobileVideoResize,
    sleepTimerLabel: String,
    onOpenAudioTracks: () -> Unit,
    onOpenSubtitles: () -> Unit,
    onOpenSpeed: () -> Unit,
    onSelectResize: (MobileVideoResize) -> Unit,
    onOpenSleepTimer: () -> Unit,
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
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(text = "播放选项", style = MaterialTheme.typography.titleLarge)

            MoreMenuActionRow(
                icon = Icons.Rounded.Audiotrack,
                title = "内嵌音轨",
                value = if (audioTrackCount > 0) "$audioTrackCount 条可用" else "无可选轨道",
                onClick = onOpenAudioTracks
            )
            MoreMenuActionRow(
                icon = Icons.Rounded.Subtitles,
                title = "内嵌字幕",
                value = when {
                    subtitleTrackCount == 0 -> "无内嵌字幕"
                    subtitlesDisabled -> "已关闭"
                    else -> "$subtitleTrackCount 条可用"
                },
                onClick = onOpenSubtitles
            )
            MoreMenuActionRow(
                icon = Icons.Rounded.Speed,
                title = "播放倍速",
                value = "${playbackSpeed}x",
                onClick = onOpenSpeed
            )
            MoreMenuActionRow(
                icon = Icons.Rounded.Bedtime,
                title = "睡眠定时",
                value = sleepTimerLabel,
                onClick = onOpenSleepTimer
            )

            // Inline aspect-ratio selector for 1-tap switching inside the More menu
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AspectRatio,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(text = "画面比例", style = MaterialTheme.typography.titleSmall)
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        MobileVideoResize.entries.forEach { option ->
                            val selected = option == resizeOption
                            Surface(
                                onClick = { onSelectResize(option) },
                                shape = RoundedCornerShape(12.dp),
                                color = if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.surfaceContainerLowest,
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(vertical = 9.dp)
                                ) {
                                    Text(
                                        text = option.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (selected) MaterialTheme.colorScheme.onPrimary
                                        else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MoreMenuActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    value: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false
            )
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MobileTrackPickerSheet(
    title: String,
    tracks: List<MobileTrackOption>,
    allowDisable: Boolean,
    isDisabled: Boolean,
    onSelect: (MobileTrackOption) -> Unit,
    onDisable: () -> Unit,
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
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(text = title, style = MaterialTheme.typography.titleLarge)

            if (allowDisable) {
                Surface(
                    onClick = onDisable,
                    shape = RoundedCornerShape(16.dp),
                    color = if (isDisabled) MaterialTheme.colorScheme.primaryContainer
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
                        Text("关闭字幕", style = MaterialTheme.typography.titleSmall)
                        if (isDisabled) {
                            Icon(Icons.Rounded.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }

            if (tracks.isEmpty()) {
                Text(
                    text = "当前视频未检测到可选轨道",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            } else {
                tracks.forEach { track ->
                    val selected = track.isSelected && !isDisabled
                    Surface(
                        onClick = { onSelect(track) },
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
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(track.label, style = MaterialTheme.typography.titleSmall)
                                if (track.detail.isNotBlank()) {
                                    Text(
                                        text = track.detail,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (selected) {
                                Icon(Icons.Rounded.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MobileSpeedPickerSheet(
    currentSpeed: Float,
    onSelectSpeed: (Float) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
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
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(text = "播放倍速", style = MaterialTheme.typography.titleLarge)
            speeds.forEach { spd ->
                val selected = abs(spd - currentSpeed) < 0.01f
                Surface(
                    onClick = { onSelectSpeed(spd) },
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
                        Text("${spd}x", style = MaterialTheme.typography.titleSmall)
                        if (selected) {
                            Icon(Icons.Rounded.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
    }
}
