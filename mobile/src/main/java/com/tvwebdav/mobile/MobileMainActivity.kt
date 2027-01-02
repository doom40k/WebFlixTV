package com.tvwebdav.mobile

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tvwebdav.mobile.playback.MobilePlaybackController
import com.tvwebdav.mobile.playback.MobilePlaybackService
import com.tvwebdav.mobile.playback.PlaybackKind
import com.tvwebdav.mobile.ui.browser.MobileBrowserScreen
import com.tvwebdav.mobile.ui.player.MobileAudioPlayerScreen
import com.tvwebdav.mobile.ui.player.MobileVideoPlayerScreen
import com.tvwebdav.mobile.ui.server.MobileServerScreen
import com.tvwebdav.mobile.ui.theme.WebFlixMobileTheme
import com.tvwebdav.mobile.ui.viewer.MobileImageViewerScreen
import com.tvwebdav.player.AppContainer
import com.tvwebdav.player.domain.model.MediaItem
import com.tvwebdav.player.domain.model.WebDavServer
import com.tvwebdav.player.ui.browser.BrowserViewModel
import com.tvwebdav.player.ui.server.ServerViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

private sealed interface MobileRoute {
    data object Loading : MobileRoute
    data object Servers : MobileRoute
    data class Browser(val server: WebDavServer) : MobileRoute
    data class VideoPlayer(val returnServer: WebDavServer) : MobileRoute
    data class AudioPlayer(val returnServer: WebDavServer) : MobileRoute
    data class ImageViewer(
        val server: WebDavServer,
        val images: List<MediaItem>,
        val startIndex: Int
    ) : MobileRoute
}

class MobileMainActivity : ComponentActivity() {

    private var openPlayerSignal = mutableIntStateOf(0)

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* Media playback continues seamlessly regardless of permission decision */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        requestNotificationPermissionIfNeeded()

        if (intent?.getBooleanExtra(MobilePlaybackService.EXTRA_OPEN_ACTIVE_PLAYER, false) == true) {
            openPlayerSignal.intValue++
        }

        val app = application as MobileWebDavApp
        setContent {
            WebFlixMobileTheme {
                WebFlixMobileHost(
                    container = app.container,
                    playbackController = app.playbackController,
                    openActivePlayerTick = openPlayerSignal.intValue
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(MobilePlaybackService.EXTRA_OPEN_ACTIVE_PLAYER, false)) {
            openPlayerSignal.intValue++
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}

@Composable
private fun WebFlixMobileHost(
    container: AppContainer,
    playbackController: MobilePlaybackController,
    openActivePlayerTick: Int
) {
    val context = LocalContext.current
    val serverViewModel: ServerViewModel = viewModel(factory = ServerViewModel.Factory(container))
    val browserViewModel: BrowserViewModel = viewModel(factory = BrowserViewModel.Factory(container))

    var route by remember { mutableStateOf<MobileRoute>(MobileRoute.Loading) }
    var lastServer by remember { mutableStateOf<WebDavServer?>(null) }
    var lastBackPressMs by remember { mutableLongStateOf(0L) }
    var showExitHint by remember { mutableStateOf(false) }

    BackHandler(enabled = route is MobileRoute.Servers || route is MobileRoute.Browser) {
        val now = System.currentTimeMillis()
        if (now - lastBackPressMs <= 2_000L) {
            (context as? Activity)?.finish()
        } else {
            lastBackPressMs = now
            showExitHint = true
        }
    }

    LaunchedEffect(showExitHint, lastBackPressMs) {
        if (showExitHint) {
            delay(2_000)
            showExitHint = false
        }
    }

    // Auto-enter last connected server on cold launch
    LaunchedEffect(Unit) {
        val saved = withContext(Dispatchers.IO) {
            val prefs = container.userPreferences.preferencesFlow.first()
            prefs.lastServerId?.let { container.serverDao.getById(it)?.toDomain() }
        }
        lastServer = saved
        route = if (saved != null) {
            browserViewModel.attachServer(saved)
            MobileRoute.Browser(saved)
        } else {
            MobileRoute.Servers
        }
    }

    // Reopen active player when user taps Android system media notification
    LaunchedEffect(openActivePlayerTick) {
        if (openActivePlayerTick <= 0) return@LaunchedEffect
        val curPlay = playbackController.state.value
        val srv = curPlay.server ?: lastServer ?: return@LaunchedEffect
        when (curPlay.kind) {
            PlaybackKind.AUDIO -> route = MobileRoute.AudioPlayer(srv)
            PlaybackKind.VIDEO -> {
                playbackController.setVideoBackgroundAudioOnly(false)
                route = MobileRoute.VideoPlayer(srv)
            }
            PlaybackKind.NONE -> Unit
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        when (val current = route) {
            MobileRoute.Loading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Text(
                            text = "WebFlix",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Black
                        )
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    }
                }
            }

            MobileRoute.Servers -> {
                MobileServerScreen(
                    viewModel = serverViewModel,
                    onServerConnected = { server ->
                        lastServer = server
                        browserViewModel.attachServer(server)
                        route = MobileRoute.Browser(server)
                    }
                )
            }

            is MobileRoute.Browser -> {
                MobileBrowserScreen(
                    viewModel = browserViewModel,
                    playbackController = playbackController,
                    onOpenVideo = { selected, siblings ->
                        val list = siblings.ifEmpty { listOf(selected) }
                        val idx = list.indexOfFirst { it.path == selected.path }.coerceAtLeast(0)
                        playbackController.startVideoPlaylist(current.server, list, idx)
                        route = MobileRoute.VideoPlayer(current.server)
                    },
                    onOpenAudio = { selected, siblings ->
                        val list = siblings.ifEmpty { listOf(selected) }
                        val idx = list.indexOfFirst { it.path == selected.path }.coerceAtLeast(0)
                        playbackController.startAudioPlaylist(current.server, list, idx)
                        route = MobileRoute.AudioPlayer(current.server)
                    },
                    onOpenImage = { selected, siblings ->
                        val list = siblings.ifEmpty { listOf(selected) }
                        val idx = list.indexOfFirst { it.path == selected.path }.coerceAtLeast(0)
                        route = MobileRoute.ImageViewer(current.server, list, idx)
                    },
                    onOpenActivePlayer = {
                        val curPlay = playbackController.state.value
                        when (curPlay.kind) {
                            PlaybackKind.AUDIO -> route = MobileRoute.AudioPlayer(current.server)
                            PlaybackKind.VIDEO -> {
                                playbackController.setVideoBackgroundAudioOnly(false)
                                route = MobileRoute.VideoPlayer(current.server)
                            }
                            PlaybackKind.NONE -> Unit
                        }
                    },
                    onSwitchServer = {
                        route = MobileRoute.Servers
                    }
                )
            }

            is MobileRoute.VideoPlayer -> {
                MobileVideoPlayerScreen(
                    playbackController = playbackController,
                    onMinimizeToBackgroundAudio = { lastPath ->
                        if (lastPath.isNotBlank()) browserViewModel.syncFocusToItem(lastPath)
                        route = MobileRoute.Browser(current.returnServer)
                    },
                    onExitAndStop = { lastPath ->
                        if (lastPath.isNotBlank()) browserViewModel.syncFocusToItem(lastPath)
                        route = MobileRoute.Browser(current.returnServer)
                    }
                )
            }

            is MobileRoute.AudioPlayer -> {
                MobileAudioPlayerScreen(
                    playbackController = playbackController,
                    onCollapseToBrowser = { lastPath ->
                        if (lastPath.isNotBlank()) browserViewModel.syncFocusToItem(lastPath)
                        route = MobileRoute.Browser(current.returnServer)
                    }
                )
            }

            is MobileRoute.ImageViewer -> {
                MobileImageViewerScreen(
                    server = current.server,
                    images = current.images,
                    initialIndex = current.startIndex,
                    onExit = { lastViewedPath ->
                        if (lastViewedPath.isNotBlank()) browserViewModel.syncFocusToItem(lastViewedPath)
                        route = MobileRoute.Browser(current.server)
                    }
                )
            }
        }

        AnimatedVisibility(
            visible = showExitHint,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 36.dp)
        ) {
            Surface(
                color = MaterialTheme.colorScheme.inverseSurface,
                contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                shape = RoundedCornerShape(24.dp),
                shadowElevation = 6.dp
            ) {
                Text(
                    text = "再按一次返回键退出应用",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                )
            }
        }
    }
}
