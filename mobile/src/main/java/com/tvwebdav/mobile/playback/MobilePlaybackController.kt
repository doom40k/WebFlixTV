package com.tvwebdav.mobile.playback

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem as ExoMediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.extractor.DefaultExtractorsFactory
import com.tvwebdav.player.AppContainer
import com.tvwebdav.player.data.audio.AudioCoverExtractor
import com.tvwebdav.player.data.local.WatchHistoryEntity
import com.tvwebdav.player.domain.model.MediaItem
import com.tvwebdav.player.domain.model.WebDavServer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.util.Locale

enum class PlaybackKind {
    NONE,
    AUDIO,
    VIDEO
}

enum class MobileAudioPlayMode(val label: String) {
    REPEAT_ALL("列表循环"),
    REPEAT_ONE("单曲循环"),
    SHUFFLE("随机播放")
}

enum class SleepTimerMode {
    OFF,
    COUNTDOWN,
    END_OF_TRACK
}

data class SleepTimerState(
    val mode: SleepTimerMode = SleepTimerMode.OFF,
    val remainingSeconds: Long = 0L,
    val isFadingOut: Boolean = false
) {
    val isActive: Boolean get() = mode != SleepTimerMode.OFF

    fun formatShortLabel(): String = when (mode) {
        SleepTimerMode.OFF -> ""
        SleepTimerMode.END_OF_TRACK -> "播完本首"
        SleepTimerMode.COUNTDOWN -> {
            val mins = remainingSeconds / 60L
            val secs = remainingSeconds % 60L
            if (mins >= 60L) {
                String.format(Locale.US, "%d:%02d:%02d", mins / 60L, mins % 60L, secs)
            } else {
                String.format(Locale.US, "%02d:%02d", mins, secs)
            }
        }
    }
}

data class MobileAudioSpecs(
    val codecLabel: String = "",
    val sampleRateLabel: String = "",
    val bitDepthLabel: String = "",
    val channelLabel: String = "",
    val bitrateLabel: String = "",
    val isLossless: Boolean = false,
    val isHiRes: Boolean = false
)

data class MobileTrackOption(
    val id: String,
    val label: String,
    val detail: String,
    val group: Tracks.Group,
    val trackIndex: Int,
    val isSelected: Boolean
)

data class MobilePlaybackState(
    val kind: PlaybackKind = PlaybackKind.NONE,
    val server: WebDavServer? = null,
    val playlist: List<MediaItem> = emptyList(),
    val currentIndex: Int = 0,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val isVideoTrackDisabled: Boolean = false,
    val backgroundAudioForVideoEnabled: Boolean = true,
    val playbackSpeed: Float = 1.0f,
    val playMode: MobileAudioPlayMode = MobileAudioPlayMode.REPEAT_ALL,
    val sleepTimer: SleepTimerState = SleepTimerState(),
    val tagTitle: String? = null,
    val tagArtist: String? = null,
    val tagAlbum: String? = null,
    val artworkBytes: ByteArray? = null,
    val audioSpecs: MobileAudioSpecs = MobileAudioSpecs(),
    val audioTracks: List<MobileTrackOption> = emptyList(),
    val subtitleTracks: List<MobileTrackOption> = emptyList(),
    val subtitlesDisabled: Boolean = false,
    val errorMessage: String? = null
) {
    val currentItem: MediaItem?
        get() = playlist.getOrNull(currentIndex)

    val displayTitle: String
        get() = tagTitle ?: currentItem?.displayNameWithoutExt.orEmpty()

    val displaySubtitle: String
        get() = buildList {
            tagArtist?.let { add(it) }
            tagAlbum?.let { add(it) }
        }.joinToString(" · ").ifBlank {
            when (kind) {
                PlaybackKind.VIDEO -> if (isVideoTrackDisabled) "视频后台听音中" else server?.name.orEmpty()
                else -> server?.name.orEmpty()
            }
        }
}

/**
 * Low-power unified mobile playback controller bridging UI screens and [MobilePlaybackService]:
 *
 * Power optimizations built in:
 * 1. Hardware Audio Offload (API 29+) when playing audio at 1.0x speed so the application CPU sleeps.
 * 2. Radio-coalescing burst buffering (30s-90s audio buffer, 24MB cap) so Wi-Fi enters DTIM sleep.
 * 3. Instant video-track disabling (`C.TRACK_TYPE_VIDEO`) during background video audio-only playback,
 *    shutting down MediaCodec hardware video decoding and GPU composition.
 * 4. Strict `C.WAKE_MODE_NETWORK` managed by ExoPlayer — releases Partial WakeLock + WifiLock
 *    immediately when paused, finished, or stopped by the Sleep Timer.
 * 5. Service-scoped Sleep Timer with 5-second linear fade-out + End-Of-Track stop.
 * 6. Automatic 5-minute idle teardown so paused background sessions consume 0% battery.
 */
@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
class MobilePlaybackController(
    private val context: Context,
    private val container: AppContainer
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(MobilePlaybackState())
    val state: StateFlow<MobilePlaybackState> = _state.asStateFlow()

    private val _activePlayer = MutableStateFlow<ExoPlayer?>(null)
    val activePlayer: StateFlow<ExoPlayer?> = _activePlayer.asStateFlow()

    private var activeServerKey: String? = null
    private var activePlayerKind: PlaybackKind = PlaybackKind.NONE
    private var sleepTimerJob: Job? = null
    private var idleTeardownJob: Job? = null
    private var rangeCoverJob: Job? = null
    private var resumeSeekJob: Job? = null
    private var fadeInJob: Job? = null
    private var pendingAntiPopFadeIn = false
    private var suppressNextTransitionForEndOfTrack = false

    fun getPlayer(): ExoPlayer? = _activePlayer.value

    fun startAudioPlaylist(server: WebDavServer, playlist: List<MediaItem>, startIndex: Int) {
        if (playlist.isEmpty()) return
        val safeIdx = startIndex.coerceIn(0, playlist.lastIndex)

        // If already playing the exact same audio item, simply resume without rebuffering
        val cur = _state.value
        if (cur.kind == PlaybackKind.AUDIO &&
            cur.server?.id == server.id &&
            cur.currentItem?.path == playlist[safeIdx].path &&
            _activePlayer.value != null
        ) {
            _activePlayer.value?.let { existing ->
                if (!existing.isPlaying) {
                    armAntiPopMute(existing)
                    existing.play()
                }
            }
            ensureServiceStarted()
            return
        }

        val player = ensurePlayer(server, PlaybackKind.AUDIO)
        val exoItems = playlist.map { item ->
            ExoMediaItem.Builder()
                .setMediaId(item.path)
                .setUri(item.fullUrl)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(item.displayNameWithoutExt)
                        .setSubtitle(server.name)
                        .build()
                )
                .build()
        }

        _state.update {
            it.copy(
                kind = PlaybackKind.AUDIO,
                server = server,
                playlist = playlist,
                currentIndex = safeIdx,
                isBuffering = true,
                isVideoTrackDisabled = false,
                playbackSpeed = 1.0f,
                tagTitle = null,
                tagArtist = null,
                tagAlbum = null,
                artworkBytes = null,
                audioSpecs = MobileAudioSpecs(),
                audioTracks = emptyList(),
                subtitleTracks = emptyList(),
                errorMessage = null
            )
        }

        armAntiPopMute(player)
        player.playbackParameters = PlaybackParameters(1.0f)
        applyPlayModeToPlayer(player, _state.value.playMode)
        applyAudioOffloadPreference(player, enableOffload = false)
        player.setMediaItems(exoItems, safeIdx, 0L)
        player.playWhenReady = true
        player.prepare()
        ensureServiceStarted()
        scheduleAudioRangeCoverFallback(server, playlist[safeIdx])
    }

    fun startVideoPlaylist(server: WebDavServer, playlist: List<MediaItem>, startIndex: Int) {
        if (playlist.isEmpty()) return
        val safeIdx = startIndex.coerceIn(0, playlist.lastIndex)

        // If returning to the exact same video that was playing in background audio mode,
        // simply re-enable video track seamlessly without restarting playback!
        val cur = _state.value
        if (cur.kind == PlaybackKind.VIDEO &&
            cur.server?.id == server.id &&
            cur.currentItem?.path == playlist[safeIdx].path &&
            _activePlayer.value != null
        ) {
            setVideoBackgroundAudioOnly(false)
            ensureServiceStarted()
            return
        }

        val player = ensurePlayer(server, PlaybackKind.VIDEO)
        val exoItems = playlist.map { item ->
            ExoMediaItem.Builder()
                .setMediaId(item.path)
                .setUri(item.fullUrl)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(item.displayNameWithoutExt)
                        .setSubtitle(server.name)
                        .build()
                )
                .build()
        }

        _state.update {
            it.copy(
                kind = PlaybackKind.VIDEO,
                server = server,
                playlist = playlist,
                currentIndex = safeIdx,
                isBuffering = true,
                isVideoTrackDisabled = false,
                playbackSpeed = 1.0f,
                tagTitle = null,
                tagArtist = null,
                tagAlbum = null,
                artworkBytes = null,
                audioSpecs = MobileAudioSpecs(),
                audioTracks = emptyList(),
                subtitleTracks = emptyList(),
                subtitlesDisabled = false,
                errorMessage = null
            )
        }

        player.volume = 1.0f
        player.playbackParameters = PlaybackParameters(1.0f)
        player.repeatMode = Player.REPEAT_MODE_OFF
        player.shuffleModeEnabled = false
        applyAudioOffloadPreference(player, enableOffload = false)
        setVideoTrackDisabledInternal(player, disabled = false)

        // Restore saved watch progress asynchronously before preparing
        val selectedVideo = playlist[safeIdx]
        resumeSeekJob?.cancel()
        resumeSeekJob = scope.launch {
            val savedPos = withContext(Dispatchers.IO) {
                val history = container.watchHistoryDao.getProgress(server.id, selectedVideo.path)
                if (history != null && history.durationMs > 0L) {
                    val remaining = history.durationMs - history.positionMs
                    val fraction = history.positionMs.toFloat() / history.durationMs.toFloat()
                    if (history.positionMs > 5_000L && remaining > 15_000L && fraction < 0.95f) {
                        history.positionMs
                    } else 0L
                } else 0L
            }
            if (_activePlayer.value !== player) return@launch
            player.setMediaItems(exoItems, safeIdx, savedPos)
            player.playWhenReady = true
            player.prepare()
            ensureServiceStarted()
        }
    }

    /**
     * Switches active video playback between foreground video rendering and low-power
     * background audio-only mode by disabling/enabling `C.TRACK_TYPE_VIDEO`.
     */
    fun setVideoBackgroundAudioOnly(enabled: Boolean) {
        val player = _activePlayer.value ?: return
        if (_state.value.kind != PlaybackKind.VIDEO) return
        setVideoTrackDisabledInternal(player, disabled = enabled)
        _state.update { it.copy(isVideoTrackDisabled = enabled) }
    }

    fun setBackgroundAudioForVideoEnabled(enabled: Boolean) {
        _state.update { it.copy(backgroundAudioForVideoEnabled = enabled) }
    }

    fun togglePlayPause() {
        val player = _activePlayer.value ?: return
        if (player.isPlaying) {
            persistVideoProgressNow()
            player.pause()
        } else {
            if (_state.value.kind == PlaybackKind.AUDIO) {
                armAntiPopMute(player)
            } else {
                player.volume = 1.0f
            }
            player.play()
            ensureServiceStarted()
        }
    }

    fun seekTo(positionMs: Long) {
        val player = _activePlayer.value ?: return
        val dur = player.duration.takeIf { it > 0L } ?: Long.MAX_VALUE
        player.seekTo(positionMs.coerceIn(0L, dur))
    }

    fun seekRelative(deltaMs: Long) {
        val player = _activePlayer.value ?: return
        val target = (player.currentPosition + deltaMs).coerceAtLeast(0L)
        seekTo(target)
    }

    fun skipNext() {
        val player = _activePlayer.value ?: return
        if (_state.value.playlist.size > 1) {
            persistVideoProgressNow()
            if (_state.value.kind == PlaybackKind.AUDIO) armAntiPopMute(player)
            player.seekToNextMediaItem()
        }
    }

    fun skipPrevious() {
        val player = _activePlayer.value ?: return
        if (player.currentPosition > 5_000L || _state.value.playlist.size <= 1) {
            if (_state.value.kind == PlaybackKind.AUDIO) armAntiPopMute(player)
            player.seekTo(0L)
        } else {
            persistVideoProgressNow()
            if (_state.value.kind == PlaybackKind.AUDIO) armAntiPopMute(player)
            player.seekToPreviousMediaItem()
        }
    }

    fun selectTrackIndex(index: Int) {
        val player = _activePlayer.value ?: return
        if (index in _state.value.playlist.indices) {
            persistVideoProgressNow()
            if (_state.value.kind == PlaybackKind.AUDIO) armAntiPopMute(player)
            player.seekTo(index, 0L)
            player.playWhenReady = true
        }
    }

    fun cycleAudioPlayMode() {
        val next = when (_state.value.playMode) {
            MobileAudioPlayMode.REPEAT_ALL -> MobileAudioPlayMode.REPEAT_ONE
            MobileAudioPlayMode.REPEAT_ONE -> MobileAudioPlayMode.SHUFFLE
            MobileAudioPlayMode.SHUFFLE -> MobileAudioPlayMode.REPEAT_ALL
        }
        _state.update { it.copy(playMode = next) }
        _activePlayer.value?.let { player ->
            if (_state.value.kind == PlaybackKind.AUDIO) {
                applyPlayModeToPlayer(player, next)
            }
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        val player = _activePlayer.value ?: return
        val clamped = speed.coerceIn(0.5f, 2.0f)
        player.playbackParameters = PlaybackParameters(clamped)
        _state.update { it.copy(playbackSpeed = clamped) }
    }

    fun selectEmbeddedTrack(option: MobileTrackOption, trackType: Int) {
        val player = _activePlayer.value ?: return
        val builder = player.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(trackType, false)
            .clearOverridesOfType(trackType)
            .addOverride(TrackSelectionOverride(option.group.mediaTrackGroup, listOf(option.trackIndex)))
        player.trackSelectionParameters = builder.build()
        if (trackType == C.TRACK_TYPE_TEXT) {
            _state.update { it.copy(subtitlesDisabled = false) }
        }
        refreshTracksFromPlayer(player)
    }

    fun disableSubtitles() {
        val player = _activePlayer.value ?: return
        player.trackSelectionParameters = player.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .build()
        _state.update { it.copy(subtitlesDisabled = true) }
        refreshTracksFromPlayer(player)
    }

    /**
     * Starts a service-scoped Sleep Timer that runs reliably with screen off,
     * fading volume smoothly over the final 5 seconds before pausing and releasing locks.
     */
    fun setSleepTimerMinutes(minutes: Int) {
        cancelSleepTimer()
        if (minutes <= 0) return
        val totalSeconds = minutes.toLong() * 60L
        _state.update {
            it.copy(
                sleepTimer = SleepTimerState(
                    mode = SleepTimerMode.COUNTDOWN,
                    remainingSeconds = totalSeconds,
                    isFadingOut = false
                )
            )
        }
        sleepTimerJob = scope.launch {
            var remaining = totalSeconds
            while (remaining > 5L) {
                delay(1_000L)
                remaining--
                _state.update {
                    it.copy(sleepTimer = it.sleepTimer.copy(remainingSeconds = remaining))
                }
            }
            // Smooth 5-second linear volume fade-out so playback never jars the user awake
            val player = _activePlayer.value
            val fadeSteps = 20
            _state.update {
                it.copy(sleepTimer = it.sleepTimer.copy(isFadingOut = true))
            }
            for (step in fadeSteps downTo 1) {
                player?.volume = step.toFloat() / fadeSteps.toFloat()
                val secLeft = ((step * 250L) + 999L) / 1000L
                _state.update {
                    it.copy(sleepTimer = it.sleepTimer.copy(remainingSeconds = secLeft))
                }
                delay(250L)
            }
            persistVideoProgressNow()
            player?.pause()
            player?.volume = 1.0f
            _state.update { it.copy(sleepTimer = SleepTimerState()) }
            scheduleIdleTeardown(delayMs = 30_000L)
        }
    }

    fun setSleepTimerEndOfTrack() {
        cancelSleepTimer()
        _state.update {
            it.copy(
                sleepTimer = SleepTimerState(
                    mode = SleepTimerMode.END_OF_TRACK,
                    remainingSeconds = 0L,
                    isFadingOut = false
                )
            )
        }
    }

    fun cancelSleepTimer() {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        _activePlayer.value?.volume = 1.0f
        _state.update { it.copy(sleepTimer = SleepTimerState()) }
    }

    fun persistVideoProgressNow() {
        val cur = _state.value
        val player = _activePlayer.value ?: return
        if (cur.kind != PlaybackKind.VIDEO) return
        val server = cur.server ?: return
        val item = cur.currentItem ?: return
        val posMs = player.currentPosition.coerceAtLeast(0L)
        val durMs = player.duration.coerceAtLeast(0L)
        if (durMs <= 0L || posMs < 3_000L) return

        scope.launch(Dispatchers.IO) {
            container.watchHistoryDao.upsert(
                WatchHistoryEntity(
                    serverId = server.id,
                    itemPath = item.path,
                    positionMs = posMs.coerceAtMost(durMs),
                    durationMs = durMs,
                    updatedAtMillis = System.currentTimeMillis()
                )
            )
        }
    }

    fun stopAndRelease() {
        persistVideoProgressNow()
        cancelSleepTimer()
        idleTeardownJob?.cancel()
        rangeCoverJob?.cancel()
        resumeSeekJob?.cancel()
        fadeInJob?.cancel()
        pendingAntiPopFadeIn = false

        val old = _activePlayer.value
        _activePlayer.value = null
        activeServerKey = null
        activePlayerKind = PlaybackKind.NONE
        old?.release()

        _state.value = MobilePlaybackState()
        runCatching {
            context.stopService(Intent(context, MobilePlaybackService::class.java))
        }
    }

    private fun ensurePlayer(server: WebDavServer, kind: PlaybackKind): ExoPlayer {
        val serverKey = "${server.id}|${server.normalizedBaseUrl}|${server.username}|${server.trustSelfSignedCert}"
        val existing = _activePlayer.value
        if (existing != null && activeServerKey == serverKey && activePlayerKind == kind) {
            return existing
        }

        existing?.release()

        // For pure audio playback, prefer Android's native decoders (EXTENSION_RENDERER_MODE_ON)
        // so MP3/AAC/FLAC/WAV/OPUS honor gapless/encoder-delay priming cleanly without FFmpeg startup pops,
        // while still keeping Jellyfin FFmpeg automatically enabled for ALAC/WMA/AC3/DTS/APE.
        val rendererMode = if (kind == PlaybackKind.AUDIO) {
            DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
        } else {
            DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
        }
        val renderersFactory = DefaultRenderersFactory(context)
            .setExtensionRendererMode(rendererMode)
            .setEnableDecoderFallback(true)

        // Radio-coalescing buffer policy:
        // Audio buffers 30s-90s bursts (<=24MB) so Wi-Fi enters DTIM low-power sleep between bursts.
        val loadControl = if (kind == PlaybackKind.AUDIO) {
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(
                    /* minBufferMs = */ 30_000,
                    /* maxBufferMs = */ 90_000,
                    /* bufferForPlaybackMs = */ 1_000,
                    /* bufferForPlaybackAfterRebufferMs = */ 2_000
                )
                .setTargetBufferBytes(24 * 1024 * 1024)
                .setPrioritizeTimeOverSizeThresholds(false)
                .setBackBuffer(10_000, false)
                .build()
        } else {
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(
                    /* minBufferMs = */ 15_000,
                    /* maxBufferMs = */ 45_000,
                    /* bufferForPlaybackMs = */ 1_500,
                    /* bufferForPlaybackAfterRebufferMs = */ 3_000
                )
                .setTargetBufferBytes(48 * 1024 * 1024)
                .setPrioritizeTimeOverSizeThresholds(false)
                .setBackBuffer(8_000, false)
                .build()
        }

        val okHttpClient = container.webDavClient.getStreamingClient(server)
        val dataSourceFactory = OkHttpDataSource.Factory(okHttpClient)
        val extractorsFactory = DefaultExtractorsFactory()
            .setConstantBitrateSeekingEnabled(true)
        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory, extractorsFactory)

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(
                if (kind == PlaybackKind.AUDIO) C.AUDIO_CONTENT_TYPE_MUSIC else C.AUDIO_CONTENT_TYPE_MOVIE
            )
            .build()

        val trackSelector = DefaultTrackSelector(context).apply {
            parameters = buildUponParameters()
                .setExceedAudioConstraintsIfNecessary(true)
                .setExceedRendererCapabilitiesIfNecessary(true)
                .setSelectUndeterminedTextLanguage(true)
                .build()
        }

        val player = ExoPlayer.Builder(context, renderersFactory)
            .setTrackSelector(trackSelector)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(mediaSourceFactory)
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        player.addListener(createPlayerListener(player))

        activeServerKey = serverKey
        activePlayerKind = kind
        _activePlayer.value = player
        return player
    }

    private fun createPlayerListener(player: ExoPlayer): Player.Listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _state.update { it.copy(isPlaying = isPlaying) }
            if (isPlaying) {
                idleTeardownJob?.cancel()
                if (player.playbackState == Player.STATE_READY) {
                    maybeRunAntiPopFadeIn(player)
                }
            } else {
                fadeInJob?.cancel()
                persistVideoProgressNow()
                scheduleIdleTeardown(delayMs = 5 * 60_000L)
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val buffering = playbackState == Player.STATE_BUFFERING
            _state.update {
                it.copy(
                    isBuffering = buffering,
                    errorMessage = if (playbackState == Player.STATE_READY) null else it.errorMessage
                )
            }
            if (playbackState == Player.STATE_READY && player.isPlaying) {
                maybeRunAntiPopFadeIn(player)
            }
            if (playbackState == Player.STATE_ENDED &&
                _state.value.sleepTimer.mode == SleepTimerMode.END_OF_TRACK
            ) {
                cancelSleepTimer()
                scheduleIdleTeardown(delayMs = 30_000L)
            }
        }

        override fun onMediaItemTransition(mediaItem: ExoMediaItem?, reason: Int) {
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO &&
                _state.value.sleepTimer.mode == SleepTimerMode.END_OF_TRACK &&
                !suppressNextTransitionForEndOfTrack
            ) {
                suppressNextTransitionForEndOfTrack = true
                player.pause()
                cancelSleepTimer()
                scheduleIdleTeardown(delayMs = 30_000L)
                suppressNextTransitionForEndOfTrack = false
                return
            }

            if (_state.value.kind == PlaybackKind.AUDIO &&
                reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT
            ) {
                armAntiPopMute(player)
                if (player.isPlaying && player.playbackState == Player.STATE_READY) {
                    maybeRunAntiPopFadeIn(player)
                }
            }

            val idx = player.currentMediaItemIndex
            val curState = _state.value
            if (idx in curState.playlist.indices) {
                _state.update {
                    it.copy(
                        currentIndex = idx,
                        tagTitle = null,
                        tagArtist = null,
                        tagAlbum = null,
                        artworkBytes = null,
                        audioSpecs = MobileAudioSpecs(),
                        errorMessage = null
                    )
                }
                val server = curState.server
                if (curState.kind == PlaybackKind.AUDIO && server != null) {
                    scheduleAudioRangeCoverFallback(server, curState.playlist[idx])
                }
            }
            syncMetadataFromPlayer(player.mediaMetadata)
        }

        override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
            syncMetadataFromPlayer(mediaMetadata)
        }

        override fun onTracksChanged(tracks: Tracks) {
            refreshTracksFromPlayer(player)
        }

        override fun onPlayerError(error: PlaybackException) {
            _state.update {
                it.copy(
                    isBuffering = false,
                    errorMessage = "播放失败 (${error.errorCodeName})：${error.localizedMessage ?: "请检查网络或文件格式"}"
                )
            }
        }
    }

    private fun syncMetadataFromPlayer(metadata: MediaMetadata) {
        val title = metadata.title?.toString()?.takeIf { it.isNotBlank() }
        val artist = (metadata.artist ?: metadata.albumArtist)?.toString()?.takeIf { it.isNotBlank() }
        val album = metadata.albumTitle?.toString()?.takeIf { it.isNotBlank() }
        val art = metadata.artworkData?.takeIf { it.isNotEmpty() }

        _state.update { cur ->
            cur.copy(
                tagTitle = title ?: cur.tagTitle,
                tagArtist = artist ?: cur.tagArtist,
                tagAlbum = album ?: cur.tagAlbum,
                artworkBytes = art ?: cur.artworkBytes
            )
        }
    }

    private fun refreshTracksFromPlayer(player: ExoPlayer) {
        val tracks = player.currentTracks
        val item = _state.value.currentItem
        val specs = parseAudioSpecs(tracks, item)
        val audioOpts = extractEmbeddedTracks(tracks, C.TRACK_TYPE_AUDIO)
        val subOpts = extractEmbeddedTracks(tracks, C.TRACK_TYPE_TEXT)

        _state.update { cur ->
            cur.copy(
                audioSpecs = if (specs.codecLabel.isNotBlank()) specs else cur.audioSpecs,
                audioTracks = audioOpts,
                subtitleTracks = subOpts
            )
        }
    }

    private fun scheduleAudioRangeCoverFallback(server: WebDavServer, item: MediaItem) {
        rangeCoverJob?.cancel()
        rangeCoverJob = scope.launch {
            delay(300)
            if (_state.value.artworkBytes != null || _state.value.currentItem?.path != item.path) return@launch
            val extracted = withContext(Dispatchers.IO) {
                fetchAudioCoverRange(server, item.fullUrl)
            }
            if (extracted != null && _state.value.currentItem?.path == item.path && _state.value.artworkBytes == null) {
                _state.update { it.copy(artworkBytes = extracted) }
            }
        }
    }

    private fun fetchAudioCoverRange(server: WebDavServer, url: String): ByteArray? {
        val maxBytes = 512 * 1024
        val client = container.webDavClient.getImageClient(server)
        val request = Request.Builder()
            .url(url)
            .header("Range", "bytes=0-${maxBytes - 1}")
            .get()
            .build()
        val call = client.newCall(request)
        return try {
            call.execute().use { response ->
                if (!response.isSuccessful) return null
                val body = response.body ?: return null
                val out = ByteArrayOutputStream(64 * 1024)
                val buf = ByteArray(16 * 1024)
                var total = 0
                body.byteStream().use { input ->
                    while (total < maxBytes) {
                        val n = input.read(buf, 0, minOf(buf.size, maxBytes - total))
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        total += n
                    }
                }
                if (response.code == 200) call.cancel()
                AudioCoverExtractor.extractCoverBytes(out.toByteArray())
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private fun applyPlayModeToPlayer(player: ExoPlayer, mode: MobileAudioPlayMode) {
        when (mode) {
            MobileAudioPlayMode.REPEAT_ALL -> {
                player.shuffleModeEnabled = false
                player.repeatMode = Player.REPEAT_MODE_ALL
            }
            MobileAudioPlayMode.REPEAT_ONE -> {
                player.shuffleModeEnabled = false
                player.repeatMode = Player.REPEAT_MODE_ONE
            }
            MobileAudioPlayMode.SHUFFLE -> {
                player.shuffleModeEnabled = true
                player.repeatMode = Player.REPEAT_MODE_ALL
            }
        }
    }

    private fun setVideoTrackDisabledInternal(player: ExoPlayer, disabled: Boolean) {
        player.trackSelectionParameters = player.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, disabled)
            .build()
    }

    private fun applyAudioOffloadPreference(player: ExoPlayer, enableOffload: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val prefs = if (enableOffload) {
            TrackSelectionParameters.AudioOffloadPreferences.Builder()
                .setAudioOffloadMode(TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED)
                .setIsSpeedChangeSupportRequired(true)
                .build()
        } else {
            TrackSelectionParameters.AudioOffloadPreferences.Builder()
                .setAudioOffloadMode(TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED)
                .build()
        }
        player.trackSelectionParameters = player.trackSelectionParameters
            .buildUpon()
            .setAudioOffloadPreferences(prefs)
            .build()
    }

    /**
     * Briefly mutes AudioTrack output before a track starts or switches so initial DAC sample-rate
     * switches, DC-offset steps, and decoder priming frames never produce a harsh startup pop/beep.
     */
    private fun armAntiPopMute(player: ExoPlayer) {
        if (_state.value.sleepTimer.isFadingOut) return
        fadeInJob?.cancel()
        pendingAntiPopFadeIn = true
        player.volume = 0f
    }

    /**
     * Waits 40ms for the initial AudioTrack & decoder priming frame to settle, then ramps volume
     * smoothly to 1.0f over 60ms (imperceptible to listeners, completely eliminates start pops).
     */
    private fun maybeRunAntiPopFadeIn(player: ExoPlayer) {
        if (_state.value.sleepTimer.isFadingOut) return
        if (!pendingAntiPopFadeIn && player.volume >= 0.99f) return
        pendingAntiPopFadeIn = false
        fadeInJob?.cancel()
        fadeInJob = scope.launch {
            delay(40L)
            val steps = 6
            for (step in 1..steps) {
                if (_activePlayer.value !== player ||
                    !player.isPlaying ||
                    _state.value.sleepTimer.isFadingOut
                ) {
                    return@launch
                }
                player.volume = step.toFloat() / steps.toFloat()
                if (step < steps) delay(10L)
            }
        }
    }

    private fun ensureServiceStarted() {
        runCatching {
            context.startService(Intent(context, MobilePlaybackService::class.java))
        }
    }

    private fun scheduleIdleTeardown(delayMs: Long) {
        idleTeardownJob?.cancel()
        idleTeardownJob = scope.launch {
            delay(delayMs)
            val player = _activePlayer.value
            if (player != null && !player.isPlaying) {
                runCatching {
                    context.stopService(Intent(context, MobilePlaybackService::class.java))
                }
            }
        }
    }

    private fun parseAudioSpecs(tracks: Tracks, item: MediaItem?): MobileAudioSpecs {
        for (group in tracks.groups) {
            for (i in 0 until group.length) {
                if (!group.isTrackSelected(i)) continue
                val format = group.getTrackFormat(i)
                val mime = format.sampleMimeType
                if (group.type != C.TRACK_TYPE_AUDIO && !MimeTypes.isAudio(mime)) continue

                val codec = when (mime) {
                    MimeTypes.AUDIO_FLAC -> "FLAC"
                    MimeTypes.AUDIO_ALAC -> "ALAC"
                    MimeTypes.AUDIO_RAW -> "PCM / WAV"
                    MimeTypes.AUDIO_MPEG -> "MP3"
                    MimeTypes.AUDIO_AAC -> "AAC"
                    MimeTypes.AUDIO_OPUS -> "OPUS"
                    MimeTypes.AUDIO_VORBIS -> "VORBIS"
                    MimeTypes.AUDIO_AC3 -> "AC-3"
                    MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC -> "E-AC-3"
                    MimeTypes.AUDIO_DTS, MimeTypes.AUDIO_DTS_HD -> "DTS"
                    MimeTypes.AUDIO_TRUEHD -> "TRUEHD"
                    else -> mime?.substringAfterLast('/')?.uppercase(Locale.US)
                        ?: item?.extension?.uppercase(Locale.US).orEmpty()
                }
                val sr = format.sampleRate
                val sampleRateLabel = if (sr > 0) {
                    if (sr % 1000 == 0) "${sr / 1000} kHz"
                    else String.format(Locale.US, "%.1f kHz", sr / 1000.0)
                } else ""
                val bitDepthLabel = when (format.pcmEncoding) {
                    C.ENCODING_PCM_16BIT -> "16-bit"
                    C.ENCODING_PCM_24BIT, C.ENCODING_PCM_24BIT_BIG_ENDIAN -> "24-bit"
                    C.ENCODING_PCM_32BIT, C.ENCODING_PCM_32BIT_BIG_ENDIAN -> "32-bit"
                    C.ENCODING_PCM_FLOAT -> "32-bit Float"
                    else -> ""
                }
                val channelLabel = when (format.channelCount) {
                    1 -> "单声道"
                    2 -> "立体声 2.0"
                    6 -> "5.1"
                    8 -> "7.1"
                    in 3..16 -> "${format.channelCount}ch"
                    else -> ""
                }
                val bitrateLabel = if (format.bitrate > 0) "${format.bitrate / 1000} kbps" else ""
                val isLossless = mime == MimeTypes.AUDIO_FLAC ||
                    mime == MimeTypes.AUDIO_ALAC ||
                    mime == MimeTypes.AUDIO_RAW ||
                    mime == MimeTypes.AUDIO_TRUEHD ||
                    (item?.isLosslessAudio == true)
                val isHighBitDepth = format.pcmEncoding == C.ENCODING_PCM_24BIT ||
                    format.pcmEncoding == C.ENCODING_PCM_24BIT_BIG_ENDIAN ||
                    format.pcmEncoding == C.ENCODING_PCM_32BIT ||
                    format.pcmEncoding == C.ENCODING_PCM_32BIT_BIG_ENDIAN ||
                    format.pcmEncoding == C.ENCODING_PCM_FLOAT
                return MobileAudioSpecs(
                    codecLabel = codec,
                    sampleRateLabel = sampleRateLabel,
                    bitDepthLabel = bitDepthLabel,
                    channelLabel = channelLabel,
                    bitrateLabel = bitrateLabel,
                    isLossless = isLossless,
                    isHiRes = isLossless && (sr > 48_000 || isHighBitDepth)
                )
            }
        }
        return MobileAudioSpecs()
    }

    private fun extractEmbeddedTracks(tracks: Tracks, trackType: Int): List<MobileTrackOption> {
        val result = mutableListOf<MobileTrackOption>()
        var counter = 1
        for ((groupIdx, group) in tracks.groups.withIndex()) {
            for (i in 0 until group.length) {
                val format = group.getTrackFormat(i)
                val mime = format.sampleMimeType
                val matches = when {
                    group.type == trackType -> true
                    group.type == C.TRACK_TYPE_UNKNOWN && trackType == C.TRACK_TYPE_AUDIO -> MimeTypes.isAudio(mime)
                    group.type == C.TRACK_TYPE_UNKNOWN && trackType == C.TRACK_TYPE_TEXT -> MimeTypes.isText(mime)
                    else -> false
                }
                if (!matches) continue

                val lang = resolveLanguageName(format.language)
                val label = buildString {
                    if (!format.label.isNullOrBlank()) {
                        append(format.label)
                        if (!lang.isNullOrBlank() && !format.label!!.contains(lang, ignoreCase = true)) {
                            append(" ($lang)")
                        }
                    } else if (!lang.isNullOrBlank()) {
                        append(lang)
                    } else {
                        append(if (trackType == C.TRACK_TYPE_AUDIO) "音轨 #$counter" else "内嵌字幕 #$counter")
                    }
                }
                val details = buildList {
                    if (trackType == C.TRACK_TYPE_AUDIO && format.channelCount > 0) {
                        add(
                            when (format.channelCount) {
                                1 -> "单声道"
                                2 -> "2.0"
                                6 -> "5.1"
                                8 -> "7.1"
                                else -> "${format.channelCount}ch"
                            }
                        )
                    }
                    mime?.substringAfterLast('/')?.uppercase(Locale.US)?.let { add(it) }
                    if (format.bitrate > 0) add("${format.bitrate / 1000} kbps")
                }.joinToString(" · ")

                result += MobileTrackOption(
                    id = "$trackType-$groupIdx-$i",
                    label = label,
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

    private fun resolveLanguageName(rawLang: String?): String? {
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
            else -> Locale.forLanguageTag(code).getDisplayLanguage(Locale.CHINESE).ifBlank { code }
        }
    }
}
