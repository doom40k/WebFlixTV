package com.tvwebdav.player.ui.player

import android.app.Activity
import android.content.Context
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem as ExoMediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.tvwebdav.player.AppContainer
import com.tvwebdav.player.data.local.WatchHistoryEntity
import com.tvwebdav.player.domain.model.MediaFormatters
import com.tvwebdav.player.domain.model.MediaItem
import com.tvwebdav.player.domain.model.WebDavServer
import com.tvwebdav.player.ui.theme.NetflixColors
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

private enum class PlayerSheet {
    NONE,
    AUDIO_TRACKS,
    SUBTITLE_TRACKS,
    SPEED
}

private enum class ResizeOption(val label: String, val mode: Int) {
    FIT("适应屏幕", AspectRatioFrameLayout.RESIZE_MODE_FIT),
    ZOOM("铺满裁剪", AspectRatioFrameLayout.RESIZE_MODE_ZOOM),
    FILL("拉伸填充", AspectRatioFrameLayout.RESIZE_MODE_FILL)
}

private data class EmbeddedTrackOption(
    val id: String,
    val label: String,
    val detail: String,
    val group: Tracks.Group,
    val trackIndex: Int,
    val isSelected: Boolean
)

@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun VideoPlayerScreen(
    container: AppContainer,
    server: WebDavServer,
    playlist: List<MediaItem>,
    initialIndex: Int,
    onExit: (lastPlayedPath: String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var currentIndex by remember { mutableIntStateOf(initialIndex.coerceIn(0, (playlist.size - 1).coerceAtLeast(0))) }
    val currentVideo = playlist.getOrNull(currentIndex)

    var isPlaying by remember { mutableStateOf(true) }
    var isBuffering by remember { mutableStateOf(true) }
    var currentPositionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var bufferedPositionMs by remember { mutableLongStateOf(0L) }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
    var resizeOption by remember { mutableStateOf(ResizeOption.FIT) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    var showControls by remember { mutableStateOf(true) }
    var showSeekBarOnly by remember { mutableStateOf(false) }
    var seekBarHideTrigger by remember { mutableIntStateOf(0) }
    var activeSheet by remember { mutableStateOf(PlayerSheet.NONE) }
    var controlsHideTrigger by remember { mutableIntStateOf(0) }

    // Debounced seek accumulation (+10s / -10s, accelerated on hold) without flooding WebDAV Range requests
    var pendingSeekDeltaMs by remember { mutableLongStateOf(0L) }
    var seekAnchorPositionMs by remember { mutableLongStateOf(0L) }
    var seekCommitJob by remember { mutableStateOf<Job?>(null) }
    var resumeBannerText by remember { mutableStateOf<String?>(null) }

    // Container-embedded audio & subtitle tracks (no external subtitle scanning)
    var audioTracks by remember { mutableStateOf<List<EmbeddedTrackOption>>(emptyList()) }
    var subtitleTracks by remember { mutableStateOf<List<EmbeddedTrackOption>>(emptyList()) }
    var subtitlesDisabled by remember { mutableStateOf(false) }

    val rootFocusRequester = remember { FocusRequester() }
    val playPauseFocusRequester = remember { FocusRequester() }

    // Keep TV screen awake while watching video
    DisposableEffect(Unit) {
        val window = (context as? Activity)?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    val exoPlayer = remember(server.id, server.normalizedBaseUrl) {
        buildTvExoPlayer(context, container, server)
    }

    fun persistCurrentProgress(video: MediaItem?, posMs: Long, durMs: Long) {
        if (video == null || durMs <= 0L || posMs < 3_000L) return
        scope.launch {
            container.watchHistoryDao.upsert(
                WatchHistoryEntity(
                    serverId = server.id,
                    itemPath = video.path,
                    positionMs = posMs.coerceAtMost(durMs),
                    durationMs = durMs,
                    updatedAtMillis = System.currentTimeMillis()
                )
            )
        }
    }

    fun triggerControlsVisible() {
        showSeekBarOnly = false
        showControls = true
        controlsHideTrigger++
    }

    fun commitPendingSeekNow() {
        if (pendingSeekDeltaMs == 0L) return
        seekCommitJob?.cancel()
        val maxDur = exoPlayer.duration.coerceAtLeast(durationMs).coerceAtLeast(1L)
        val target = (seekAnchorPositionMs + pendingSeekDeltaMs).coerceIn(0L, maxDur)
        exoPlayer.seekTo(target)
        currentPositionMs = target
        pendingSeekDeltaMs = 0L
        seekBarHideTrigger++
    }

    fun scheduleSeekBy(
        deltaMs: Long,
        openFullControls: Boolean = false,
        commitDelayMs: Long = 380L
    ) {
        val maxDur = exoPlayer.duration.coerceAtLeast(durationMs).coerceAtLeast(1L)
        if (pendingSeekDeltaMs == 0L) {
            seekAnchorPositionMs = exoPlayer.currentPosition.coerceIn(0L, maxDur)
        }
        val nextTarget = (seekAnchorPositionMs + pendingSeekDeltaMs + deltaMs).coerceIn(0L, maxDur)
        pendingSeekDeltaMs = nextTarget - seekAnchorPositionMs
        currentPositionMs = nextTarget

        if (openFullControls) {
            triggerControlsVisible()
        } else {
            // Keep interactive bottom button bar hidden so long-pressing Left/Right never hijacks focus!
            showSeekBarOnly = true
            seekBarHideTrigger++
        }

        seekCommitJob?.cancel()
        seekCommitJob = scope.launch {
            delay(commitDelayMs)
            commitPendingSeekNow()
        }
    }

    fun switchEpisode(nextIndex: Int) {
        if (nextIndex !in playlist.indices) return
        persistCurrentProgress(currentVideo, exoPlayer.currentPosition, exoPlayer.duration)
        pendingSeekDeltaMs = 0L
        seekCommitJob?.cancel()
        errorMessage = null
        currentIndex = nextIndex
        triggerControlsVisible()
    }

    // Load video & restore saved breakpoint whenever currentIndex changes
    LaunchedEffect(currentIndex) {
        val video = playlist.getOrNull(currentIndex) ?: return@LaunchedEffect
        errorMessage = null
        isBuffering = true
        audioTracks = emptyList()
        subtitleTracks = emptyList()

        val saved = container.watchHistoryDao.getProgress(server.id, video.path)
        val resumeMs = if (saved != null && saved.positionMs > 5_000L &&
            (saved.durationMs <= 0L || (saved.durationMs - saved.positionMs) > 15_000L)
        ) {
            saved.positionMs
        } else {
            0L
        }

        val mediaItem = ExoMediaItem.Builder()
            .setUri(video.fullUrl)
            .build()

        exoPlayer.setMediaItem(mediaItem, resumeMs)
        exoPlayer.playbackParameters = PlaybackParameters(playbackSpeed)
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true

        if (resumeMs > 0L) {
            resumeBannerText = "已从 ${MediaFormatters.formatDuration(resumeMs)} 继续播放"
            delay(3_000)
            resumeBannerText = null
        }
    }

    fun refreshTracksFromPlayer(tracks: Tracks = exoPlayer.currentTracks) {
        audioTracks = extractTracks(tracks, C.TRACK_TYPE_AUDIO)
        subtitleTracks = extractTracks(tracks, C.TRACK_TYPE_TEXT)
        subtitlesDisabled = exoPlayer.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
    }

    // Observe ExoPlayer playback state & embedded tracks
    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (!playing) {
                    showControls = true
                } else {
                    controlsHideTrigger++
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    durationMs = exoPlayer.duration.coerceAtLeast(0L)
                    refreshTracksFromPlayer()
                } else if (playbackState == Player.STATE_ENDED) {
                    persistCurrentProgress(currentVideo, exoPlayer.duration, exoPlayer.duration)
                    if (currentIndex + 1 < playlist.size) {
                        switchEpisode(currentIndex + 1)
                    } else {
                        showControls = true
                    }
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                refreshTracksFromPlayer(tracks)
            }

            override fun onPlayerError(error: PlaybackException) {
                isBuffering = false
                showControls = true
                errorMessage = "播放出错 (${error.errorCodeName})：${error.localizedMessage ?: "无法解码或连接中断"}"
            }
        }

        exoPlayer.addListener(listener)
        onDispose {
            persistCurrentProgress(
                playlist.getOrNull(currentIndex),
                exoPlayer.currentPosition,
                exoPlayer.duration
            )
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    // Periodic progress polling + periodic watch history persistence
    LaunchedEffect(exoPlayer, currentIndex) {
        var tick = 0
        while (true) {
            if (pendingSeekDeltaMs == 0L) {
                currentPositionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                bufferedPositionMs = exoPlayer.bufferedPosition.coerceAtLeast(0L)
                val dur = exoPlayer.duration
                if (dur > 0L) durationMs = dur
            }
            if ((audioTracks.isEmpty() || subtitleTracks.isEmpty()) &&
                exoPlayer.currentTracks.groups.isNotEmpty()
            ) {
                val latestAudio = extractTracks(exoPlayer.currentTracks, C.TRACK_TYPE_AUDIO)
                val latestSubs = extractTracks(exoPlayer.currentTracks, C.TRACK_TYPE_TEXT)
                if (latestAudio.size != audioTracks.size) audioTracks = latestAudio
                if (latestSubs.size != subtitleTracks.size) subtitleTracks = latestSubs
            }
            tick++
            if (tick % 20 == 0 && exoPlayer.isPlaying) {
                persistCurrentProgress(
                    playlist.getOrNull(currentIndex),
                    exoPlayer.currentPosition,
                    exoPlayer.duration
                )
            }
            delay(500)
        }
    }

    // Auto-hide seek-only progress bar 1.4s after seek commits
    LaunchedEffect(seekBarHideTrigger, pendingSeekDeltaMs, showSeekBarOnly) {
        if (showSeekBarOnly && pendingSeekDeltaMs == 0L) {
            delay(1_400)
            showSeekBarOnly = false
        }
    }

    // Auto-hide Netflix OSD after 5 seconds when playing and no sheet is open
    LaunchedEffect(controlsHideTrigger, isPlaying, activeSheet) {
        if (showControls && isPlaying && activeSheet == PlayerSheet.NONE && pendingSeekDeltaMs == 0L) {
            delay(5_000)
            showControls = false
            runCatching { rootFocusRequester.requestFocus() }
        }
    }

    LaunchedEffect(showControls, activeSheet) {
        if (showControls && activeSheet == PlayerSheet.NONE) {
            delay(60)
            runCatching { playPauseFocusRequester.requestFocus() }
        } else if (!showControls) {
            runCatching { rootFocusRequester.requestFocus() }
        }
    }

    BackHandler {
        when {
            activeSheet != PlayerSheet.NONE -> {
                activeSheet = PlayerSheet.NONE
                triggerControlsVisible()
            }
            showControls && isPlaying -> {
                showControls = false
                runCatching { rootFocusRequester.requestFocus() }
            }
            showSeekBarOnly -> {
                commitPendingSeekNow()
                showSeekBarOnly = false
            }
            else -> {
                val exitPath = currentVideo?.path.orEmpty()
                persistCurrentProgress(currentVideo, exoPlayer.currentPosition, exoPlayer.duration)
                onExit(exitPath)
            }
        }
    }

    var isLongPressSeeking by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocusRequester)
            .focusable()
            .onPreviewKeyEvent { keyEvent ->
                val native = keyEvent.nativeKeyEvent
                val code = native.keyCode

                // Commit immediately when releasing a long-held Left/Right seek key
                if (keyEvent.type == KeyEventType.KeyUp) {
                    if (!showControls && activeSheet == PlayerSheet.NONE &&
                        (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT)
                    ) {
                        if (isLongPressSeeking && pendingSeekDeltaMs != 0L) {
                            isLongPressSeeking = false
                            commitPendingSeekNow()
                        }
                        return@onPreviewKeyEvent true
                    }
                    return@onPreviewKeyEvent false
                }

                if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false

                // Smoothly accelerate step when holding down rewind/fast-forward
                val repeat = native.repeatCount
                if (repeat > 0 && (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT)) {
                    isLongPressSeeking = true
                }
                val stepMs = when {
                    repeat >= 16 -> 30_000L
                    repeat >= 6 -> 20_000L
                    else -> 10_000L
                }

                // Global media remote keys always work
                when (code) {
                    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                        if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                        triggerControlsVisible()
                        return@onPreviewKeyEvent true
                    }
                    KeyEvent.KEYCODE_MEDIA_PLAY -> {
                        exoPlayer.play()
                        triggerControlsVisible()
                        return@onPreviewKeyEvent true
                    }
                    KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                        exoPlayer.pause()
                        triggerControlsVisible()
                        return@onPreviewKeyEvent true
                    }
                    KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                        scheduleSeekBy(stepMs, openFullControls = showControls)
                        return@onPreviewKeyEvent true
                    }
                    KeyEvent.KEYCODE_MEDIA_REWIND -> {
                        scheduleSeekBy(-stepMs, openFullControls = showControls)
                        return@onPreviewKeyEvent true
                    }
                    KeyEvent.KEYCODE_MENU -> {
                        activeSheet = if (activeSheet == PlayerSheet.NONE) PlayerSheet.AUDIO_TRACKS else PlayerSheet.NONE
                        showSeekBarOnly = false
                        showControls = true
                        return@onPreviewKeyEvent true
                    }
                }

                // When interactive OSD is hidden, D-pad Left/Right scrubs purely via non-focusable HUD
                // so holding Right/Left NEVER opens the button bar or shifts focus onto buttons.
                if (!showControls && activeSheet == PlayerSheet.NONE) {
                    when (code) {
                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                            scheduleSeekBy(
                                deltaMs = -stepMs,
                                openFullControls = false,
                                commitDelayMs = if (repeat > 0) 260L else 420L
                            )
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                            scheduleSeekBy(
                                deltaMs = stepMs,
                                openFullControls = false,
                                commitDelayMs = if (repeat > 0) 260L else 420L
                            )
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                            if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                            triggerControlsVisible()
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                            triggerControlsVisible()
                            true
                        }
                        else -> false
                    }
                } else {
                    controlsHideTrigger++
                    false
                }
            }
    ) {
        // Hardware-accelerated Media3 Video Surface (with built-in embedded subtitle rendering)
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    player = exoPlayer
                    resizeMode = resizeOption.mode
                    keepScreenOn = true
                }
            },
            update = { playerView ->
                playerView.resizeMode = resizeOption.mode
            },
            modifier = Modifier.fillMaxSize()
        )

        // Buffering spinner
        if (isBuffering && errorMessage == null) {
            CircularProgressIndicator(
                color = NetflixColors.Red,
                strokeWidth = 4.dp,
                modifier = Modifier
                    .size(56.dp)
                    .align(Alignment.Center)
            )
        }

        // Fast-forward / Rewind accumulation pill (e.g., "+30s", "+1m 20s", "-20s")
        AnimatedVisibility(
            visible = pendingSeekDeltaMs != 0L,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center)
        ) {
            val deltaSec = pendingSeekDeltaMs / 1000L
            val absSec = kotlin.math.abs(deltaSec)
            val sign = if (deltaSec >= 0) "+" else "-"
            val label = if (absSec >= 60L) {
                val mins = absSec / 60L
                val secs = absSec % 60L
                if (secs > 0L) "${sign}${mins}m ${secs}s" else "${sign}${mins}m"
            } else {
                "${sign}${absSec}s"
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .background(Color(0xCC141414), RoundedCornerShape(32.dp))
                    .padding(horizontal = 28.dp, vertical = 14.dp)
            ) {
                Icon(
                    imageVector = if (deltaSec >= 0) Icons.Default.FastForward else Icons.Default.FastRewind,
                    contentDescription = null,
                    tint = NetflixColors.Red,
                    modifier = Modifier.size(30.dp)
                )
                Text(
                    text = label,
                    color = NetflixColors.White,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // Non-focusable seek-only bottom progress HUD shown while scrubbing with D-pad Left/Right
        AnimatedVisibility(
            visible = showSeekBarOnly && !showControls && errorMessage == null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomStart)
        ) {
            val progress = if (durationMs > 0L) {
                (currentPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
            } else 0f
            val buffered = if (durationMs > 0L) {
                (bufferedPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
            } else 0f

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color(0xB8000000), Color(0xE6000000))
                        )
                    )
                    .padding(horizontal = 42.dp, vertical = 26.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = MediaFormatters.formatDuration(currentPositionMs),
                        color = NetflixColors.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(Color(0xFF444444))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(buffered)
                                .fillMaxHeight()
                                .background(Color(0xFF777777))
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(progress)
                                .fillMaxHeight()
                                .background(NetflixColors.Red)
                        )
                    }

                    Text(
                        text = MediaFormatters.formatDuration(durationMs),
                        color = NetflixColors.TextSecondary,
                        fontSize = 14.sp
                    )
                }
            }
        }

        // Resume toast banner
        AnimatedVisibility(
            visible = resumeBannerText != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 28.dp, end = 36.dp)
        ) {
            Box(
                modifier = Modifier
                    .background(Color(0xCC141414), RoundedCornerShape(8.dp))
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Text(
                    text = resumeBannerText.orEmpty(),
                    color = NetflixColors.White,
                    fontSize = 14.sp
                )
            }
        }

        // Error overlay
        if (errorMessage != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xCC000000)),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Text(
                        text = errorMessage.orEmpty(),
                        color = NetflixColors.Red,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    NetflixPlayerActionChip(
                        icon = Icons.Default.PlayArrow,
                        label = "重试播放",
                        isPrimary = true,
                        onClick = {
                            errorMessage = null
                            exoPlayer.prepare()
                            exoPlayer.play()
                        }
                    )
                }
            }
        }

        // Netflix-style Top & Bottom OSD Overlay
        AnimatedVisibility(
            visible = showControls && errorMessage == null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // Top gradient title header
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopStart)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color(0xDD000000), Color.Transparent)
                            )
                        )
                        .padding(horizontal = 42.dp, vertical = 28.dp)
                ) {
                    Column {
                        Text(
                            text = currentVideo?.name.orEmpty(),
                            color = NetflixColors.White,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        val subtitleHint = buildList {
                            add("${currentIndex + 1} / ${playlist.size}")
                            add("${playbackSpeed}x")
                            add(resizeOption.label)
                            if (audioTracks.isNotEmpty()) add("音轨 ${audioTracks.size}")
                            if (subtitleTracks.isNotEmpty()) {
                                add(if (subtitlesDisabled) "字幕关" else "内嵌字幕 ${subtitleTracks.size}")
                            }
                        }.joinToString("  •  ")
                        Text(
                            text = subtitleHint,
                            color = NetflixColors.TextSecondary,
                            fontSize = 13.sp
                        )
                    }
                }

                // Bottom Netflix gradient progress bar & transport buttons
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomStart)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Transparent, Color(0xCC000000), Color(0xF2000000))
                            )
                        )
                        .padding(horizontal = 42.dp, vertical = 28.dp)
                ) {
                    // Time labels + Crimson progress bar
                    val progress = if (durationMs > 0L) {
                        (currentPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                    } else 0f
                    val buffered = if (durationMs > 0L) {
                        (bufferedPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                    } else 0f

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = MediaFormatters.formatDuration(currentPositionMs),
                            color = NetflixColors.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium
                        )

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(Color(0xFF444444))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(buffered)
                                    .fillMaxHeight()
                                    .background(Color(0xFF777777))
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(progress)
                                    .fillMaxHeight()
                                    .background(NetflixColors.Red)
                            )
                        }

                        Text(
                            text = MediaFormatters.formatDuration(durationMs),
                            color = NetflixColors.TextSecondary,
                            fontSize = 14.sp
                        )
                    }

                    Spacer(modifier = Modifier.height(18.dp))

                    // Transport & Track Controls Row
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (currentIndex > 0) {
                                NetflixTransportIconButton(
                                    icon = Icons.Default.SkipPrevious,
                                    contentDescription = "上一集",
                                    onClick = { switchEpisode(currentIndex - 1) }
                                )
                            }

                            NetflixTransportIconButton(
                                icon = Icons.Default.FastRewind,
                                contentDescription = "快退 10 秒",
                                onClick = { scheduleSeekBy(-10_000L, openFullControls = true) }
                            )

                            NetflixTransportIconButton(
                                icon = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (isPlaying) "暂停" else "播放",
                                isPrimary = true,
                                modifier = Modifier.focusRequester(playPauseFocusRequester),
                                onClick = {
                                    if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                                    triggerControlsVisible()
                                }
                            )

                            NetflixTransportIconButton(
                                icon = Icons.Default.FastForward,
                                contentDescription = "快进 10 秒",
                                onClick = { scheduleSeekBy(10_000L, openFullControls = true) }
                            )

                            if (currentIndex + 1 < playlist.size) {
                                NetflixTransportIconButton(
                                    icon = Icons.Default.SkipNext,
                                    contentDescription = "下一集",
                                    onClick = { switchEpisode(currentIndex + 1) }
                                )
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            NetflixPlayerActionChip(
                                icon = Icons.Default.Audiotrack,
                                label = "音轨 (${audioTracks.size})",
                                isPrimary = activeSheet == PlayerSheet.AUDIO_TRACKS,
                                onClick = {
                                    refreshTracksFromPlayer()
                                    activeSheet = if (activeSheet == PlayerSheet.AUDIO_TRACKS) {
                                        PlayerSheet.NONE
                                    } else {
                                        PlayerSheet.AUDIO_TRACKS
                                    }
                                    triggerControlsVisible()
                                }
                            )

                            NetflixPlayerActionChip(
                                icon = Icons.Default.Subtitles,
                                label = if (subtitlesDisabled) "字幕 (关)" else "字幕 (${subtitleTracks.size})",
                                isPrimary = activeSheet == PlayerSheet.SUBTITLE_TRACKS,
                                onClick = {
                                    refreshTracksFromPlayer()
                                    activeSheet = if (activeSheet == PlayerSheet.SUBTITLE_TRACKS) {
                                        PlayerSheet.NONE
                                    } else {
                                        PlayerSheet.SUBTITLE_TRACKS
                                    }
                                    triggerControlsVisible()
                                }
                            )

                            NetflixPlayerActionChip(
                                icon = Icons.Default.Speed,
                                label = "${playbackSpeed}x",
                                isPrimary = activeSheet == PlayerSheet.SPEED,
                                onClick = {
                                    activeSheet = if (activeSheet == PlayerSheet.SPEED) {
                                        PlayerSheet.NONE
                                    } else {
                                        PlayerSheet.SPEED
                                    }
                                    triggerControlsVisible()
                                }
                            )

                            NetflixPlayerActionChip(
                                icon = Icons.Default.AspectRatio,
                                label = resizeOption.label,
                                isPrimary = false,
                                onClick = {
                                    val values = ResizeOption.entries
                                    resizeOption = values[(resizeOption.ordinal + 1) % values.size]
                                    triggerControlsVisible()
                                }
                            )
                        }
                    }
                }
            }
        }

        // Native modal Dialog for Embedded Audio Tracks, Embedded Subtitles, and Speed
        // Guarantees D-pad focus is strictly trapped inside the selection menu and never stuck on bottom buttons.
        if (activeSheet != PlayerSheet.NONE) {
            Dialog(
                onDismissRequest = {
                    activeSheet = PlayerSheet.NONE
                    triggerControlsVisible()
                },
                properties = DialogProperties(usePlatformDefaultWidth = false)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(end = 42.dp, top = 28.dp, bottom = 28.dp),
                    contentAlignment = Alignment.CenterEnd
                ) {
                    when (activeSheet) {
                        PlayerSheet.AUDIO_TRACKS -> TrackSelectionSheet(
                            title = "切换内嵌音轨",
                            emptyText = "当前视频未检测到内嵌音轨",
                            options = audioTracks,
                            showDisableOption = false,
                            isDisabledSelected = false,
                            onDisableClick = {},
                            onClose = {
                                activeSheet = PlayerSheet.NONE
                                triggerControlsVisible()
                            },
                            onSelect = { option ->
                                exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                    .buildUpon()
                                    .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                                    .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                                    .setOverrideForType(
                                        TrackSelectionOverride(
                                            option.group.mediaTrackGroup,
                                            listOf(option.trackIndex)
                                        )
                                    )
                                    .build()
                                refreshTracksFromPlayer()
                                activeSheet = PlayerSheet.NONE
                                triggerControlsVisible()
                            }
                        )
                        PlayerSheet.SUBTITLE_TRACKS -> TrackSelectionSheet(
                            title = "切换内嵌字幕",
                            emptyText = "当前视频无内嵌字幕轨道",
                            options = subtitleTracks,
                            showDisableOption = true,
                            isDisabledSelected = subtitlesDisabled,
                            onDisableClick = {
                                exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                    .buildUpon()
                                    .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                                    .build()
                                subtitlesDisabled = true
                                refreshTracksFromPlayer()
                                activeSheet = PlayerSheet.NONE
                                triggerControlsVisible()
                            },
                            onClose = {
                                activeSheet = PlayerSheet.NONE
                                triggerControlsVisible()
                            },
                            onSelect = { option ->
                                exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                    .buildUpon()
                                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                    .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                                    .setOverrideForType(
                                        TrackSelectionOverride(
                                            option.group.mediaTrackGroup,
                                            listOf(option.trackIndex)
                                        )
                                    )
                                    .build()
                                subtitlesDisabled = false
                                refreshTracksFromPlayer()
                                activeSheet = PlayerSheet.NONE
                                triggerControlsVisible()
                            }
                        )
                        PlayerSheet.SPEED -> SpeedSelectionSheet(
                            currentSpeed = playbackSpeed,
                            onSelectSpeed = { speed ->
                                playbackSpeed = speed
                                exoPlayer.playbackParameters = PlaybackParameters(speed)
                                activeSheet = PlayerSheet.NONE
                                triggerControlsVisible()
                            }
                        )
                        PlayerSheet.NONE -> Unit
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun NetflixTransportIconButton(
    icon: ImageVector,
    contentDescription: String,
    isPrimary: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = modifier.size(if (isPrimary) 54.dp else 44.dp),
        shape = ClickableSurfaceDefaults.shape(shape = CircleShape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (isPrimary) NetflixColors.Red else Color(0x66222222),
            contentColor = NetflixColors.White,
            focusedContainerColor = NetflixColors.White,
            focusedContentColor = NetflixColors.Background
        ),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = Border(
                border = BorderStroke(2.5.dp, NetflixColors.Red),
                shape = CircleShape
            )
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.12f)
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                modifier = Modifier.size(if (isPrimary) 30.dp else 22.dp)
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun NetflixPlayerActionChip(
    icon: ImageVector,
    label: String,
    isPrimary: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(8.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (isPrimary) NetflixColors.Red else Color(0x99242424),
            contentColor = NetflixColors.White,
            focusedContainerColor = NetflixColors.White,
            focusedContentColor = NetflixColors.Background
        ),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = Border(
                border = BorderStroke(2.dp, NetflixColors.Red),
                shape = RoundedCornerShape(8.dp)
            )
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
        ) {
            Icon(imageVector = icon, contentDescription = label, modifier = Modifier.size(18.dp))
            Text(text = label, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TrackSelectionSheet(
    title: String,
    emptyText: String,
    options: List<EmbeddedTrackOption>,
    showDisableOption: Boolean,
    isDisabledSelected: Boolean,
    onDisableClick: () -> Unit,
    onClose: () -> Unit,
    onSelect: (EmbeddedTrackOption) -> Unit
) {
    val initialFocusRequester = remember { FocusRequester() }
    LaunchedEffect(title, options.size) {
        delay(60)
        runCatching { initialFocusRequester.requestFocus() }
    }

    val selectedIndex = options.indexOfFirst { it.isSelected && !isDisabledSelected }

    Column(
        modifier = Modifier
            .width(360.dp)
            .background(Color(0xF2181818), RoundedCornerShape(14.dp))
            .padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = title,
            color = NetflixColors.White,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold
        )

        if (options.isEmpty() && !showDisableOption) {
            Text(text = emptyText, color = NetflixColors.TextSecondary, fontSize = 14.sp)
            SheetOptionRow(
                title = "返回",
                subtitle = "",
                selected = false,
                modifier = Modifier.focusRequester(initialFocusRequester),
                onClick = onClose
            )
        } else {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 4.dp)
            ) {
                if (showDisableOption) {
                    val focusDisable = isDisabledSelected || options.isEmpty() || selectedIndex < 0
                    SheetOptionRow(
                        title = "关闭字幕",
                        subtitle = "不显示内嵌字幕",
                        selected = isDisabledSelected,
                        modifier = if (focusDisable) Modifier.focusRequester(initialFocusRequester) else Modifier,
                        onClick = onDisableClick
                    )
                }
                options.forEachIndexed { idx, option ->
                    val shouldFocus = if (selectedIndex >= 0) {
                        idx == selectedIndex
                    } else {
                        !showDisableOption && idx == 0
                    }
                    SheetOptionRow(
                        title = option.label,
                        subtitle = option.detail,
                        selected = option.isSelected && !isDisabledSelected,
                        modifier = if (shouldFocus) Modifier.focusRequester(initialFocusRequester) else Modifier,
                        onClick = { onSelect(option) }
                    )
                }
            }
            if (options.isEmpty()) {
                Text(text = emptyText, color = NetflixColors.TextMuted, fontSize = 13.sp)
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SpeedSelectionSheet(
    currentSpeed: Float,
    onSelectSpeed: (Float) -> Unit
) {
    val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
    val firstFocusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(40)
        runCatching { firstFocusRequester.requestFocus() }
    }

    Column(
        modifier = Modifier
            .width(240.dp)
            .background(Color(0xEE181818), RoundedCornerShape(12.dp))
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "播放倍速",
            color = NetflixColors.White,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold
        )
        speeds.forEachIndexed { idx, speed ->
            SheetOptionRow(
                title = "${speed}x",
                subtitle = if (speed == 1.0f) "正常速度" else "",
                selected = kotlin.math.abs(currentSpeed - speed) < 0.01f,
                modifier = if (idx == 0) Modifier.focusRequester(firstFocusRequester) else Modifier,
                onClick = { onSelectSpeed(speed) }
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SheetOptionRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(8.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) Color(0xFF341416) else NetflixColors.SurfaceElevated,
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
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontSize = 14.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (selected) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = "已选中",
                    tint = NetflixColors.Red,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
private fun buildTvExoPlayer(
    context: Context,
    container: AppContainer,
    server: WebDavServer
): ExoPlayer {
    val renderersFactory = DefaultRenderersFactory(context).apply {
        // media3-ffmpeg-decoder only provides FfmpegAudioRenderer (no video renderer):
        // - 2160p x265 10-bit video stays 100% hardware-decoded via MediaCodec
        // - AC-3 5.1, E-AC-3, DTS, TrueHD, FLAC audio decode cleanly via FFmpeg to PCM
        //   even on Android TVs lacking Dolby hardware licenses or stereo-only AudioTracks.
        setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)
        setEnableDecoderFallback(true)
        forceEnableMediaCodecAsynchronousQueueing()
    }

    // Bounded 64MB memory buffer protects 1GB-2GB TV boxes from OOM on high-bitrate 4K streams
    val loadControl = DefaultLoadControl.Builder()
        .setBufferDurationsMs(
            /* minBufferMs = */ 15_000,
            /* maxBufferMs = */ 50_000,
            /* bufferForPlaybackMs = */ 2_500,
            /* bufferForPlaybackAfterRebufferMs = */ 5_000
        )
        .setTargetBufferBytes(64 * 1024 * 1024)
        .setPrioritizeTimeOverSizeThresholds(false)
        .build()

    val okHttpClient = container.webDavClient.getStreamingClient(server)
    val dataSourceFactory = OkHttpDataSource.Factory(okHttpClient)
    val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)

    val audioAttributes = AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
        .build()

    val trackSelector = DefaultTrackSelector(context).apply {
        parameters = buildUponParameters()
            .setExceedAudioConstraintsIfNecessary(true)
            .setExceedRendererCapabilitiesIfNecessary(true)
            .setSelectUndeterminedTextLanguage(true)
            .build()
    }

    return ExoPlayer.Builder(context, renderersFactory)
        .setTrackSelector(trackSelector)
        .setLoadControl(loadControl)
        .setMediaSourceFactory(mediaSourceFactory)
        .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
        .setHandleAudioBecomingNoisy(true)
        .setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS)
        .build()
}

@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
private fun extractTracks(tracks: Tracks, trackType: Int): List<EmbeddedTrackOption> {
    val result = mutableListOf<EmbeddedTrackOption>()
    var counter = 1
    for ((groupIdx, group) in tracks.groups.withIndex()) {
        for (i in 0 until group.length) {
            val format = group.getTrackFormat(i)
            val mime = format.sampleMimeType
            val matchesType = when {
                group.type == trackType -> true
                group.type == C.TRACK_TYPE_UNKNOWN && trackType == C.TRACK_TYPE_AUDIO -> MimeTypes.isAudio(mime)
                group.type == C.TRACK_TYPE_UNKNOWN && trackType == C.TRACK_TYPE_TEXT -> MimeTypes.isText(mime)
                else -> false
            }
            if (!matchesType) continue

            val supported = group.isTrackSupported(i)
            val langName = resolveLanguageDisplayName(format.language)
            val title = buildString {
                if (!format.label.isNullOrBlank()) {
                    append(format.label)
                    if (!langName.isNullOrBlank() && !format.label!!.contains(langName, ignoreCase = true)) {
                        append(" ($langName)")
                    }
                } else if (!langName.isNullOrBlank()) {
                    append(langName)
                } else {
                    append(if (trackType == C.TRACK_TYPE_AUDIO) "音轨 #$counter" else "内嵌字幕 #$counter")
                }
            }

            val details = buildList {
                if (trackType == C.TRACK_TYPE_AUDIO && format.channelCount > 0) {
                    val ch = when (format.channelCount) {
                        1 -> "单声道"
                        2 -> "2.0"
                        6 -> "5.1"
                        8 -> "7.1"
                        else -> "${format.channelCount}ch"
                    }
                    add(ch)
                }
                val codec = format.sampleMimeType?.substringAfterLast('/')?.uppercase(Locale.US)
                if (!codec.isNullOrBlank()) add(codec)
                if (format.bitrate > 0) add("${format.bitrate / 1000} kbps")
                if (!supported) add("设备不支持")
            }.joinToString(" · ")

            result += EmbeddedTrackOption(
                id = "$trackType-$groupIdx-$i",
                label = title,
                detail = details,
                group = group,
                trackIndex = i,
                isSelected = group.isTrackSelected(i)
            )
            counter++
        }
    }
    return result
}

private fun resolveLanguageDisplayName(rawLang: String?): String? {
    val code = rawLang?.trim()?.lowercase(Locale.US) ?: return null
    if (code.isBlank() || code == C.LANGUAGE_UNDETERMINED || code == "und") return null
    return when (code) {
        "zh", "chi", "zho", "cmn" -> "中文"
        "zh-cn", "zh-hans", "zh-sg", "chs", "sc" -> "简体中文"
        "zh-tw", "zh-hk", "zh-hant", "cht", "tc" -> "繁体中文"
        "yue" -> "粤语"
        "en", "eng" -> "英语"
        "ja", "jpn" -> "日语"
        "ko", "kor" -> "韩语"
        "fr", "fre", "fra" -> "法语"
        "de", "ger", "deu" -> "德语"
        "es", "spa" -> "西班牙语"
        "ru", "rus" -> "俄语"
        else -> Locale.forLanguageTag(code).getDisplayLanguage(Locale.CHINESE).ifBlank { code }
    }
}
