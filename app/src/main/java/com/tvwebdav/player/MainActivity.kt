package com.tvwebdav.player

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.ExperimentalTvMaterial3Api
import com.tvwebdav.player.domain.model.MediaItem
import com.tvwebdav.player.domain.model.WebDavServer
import com.tvwebdav.player.ui.browser.BrowserScreen
import com.tvwebdav.player.ui.browser.BrowserViewModel
import com.tvwebdav.player.ui.player.VideoPlayerScreen
import com.tvwebdav.player.ui.server.ServerScreen
import com.tvwebdav.player.ui.server.ServerViewModel
import com.tvwebdav.player.ui.theme.NetflixColors
import com.tvwebdav.player.ui.theme.WebFlixTvTheme
import com.tvwebdav.player.ui.viewer.ImageViewerScreen
import kotlinx.coroutines.flow.first

private sealed interface AppRoute {
    data object Loading : AppRoute
    data object Servers : AppRoute
    data class Browser(val server: WebDavServer) : AppRoute
    data class VideoPlayer(
        val server: WebDavServer,
        val playlist: List<MediaItem>,
        val startIndex: Int
    ) : AppRoute
    data class ImageViewer(
        val server: WebDavServer,
        val images: List<MediaItem>,
        val startIndex: Int
    ) : AppRoute
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val container = (application as TvWebDavApp).container
        setContent {
            WebFlixTvTheme {
                WebFlixTvAppHost(container = container)
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun WebFlixTvAppHost(container: AppContainer) {
    val serverViewModel: ServerViewModel = viewModel(factory = ServerViewModel.Factory(container))
    val browserViewModel: BrowserViewModel = viewModel(factory = BrowserViewModel.Factory(container))

    var route by remember { mutableStateOf<AppRoute>(AppRoute.Loading) }

    // Auto-enter the last connected WebDAV server on launch off the main thread
    LaunchedEffect(Unit) {
        val lastServer = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val prefs = container.userPreferences.preferencesFlow.first()
            prefs.lastServerId?.let { container.serverDao.getById(it)?.toDomain() }
        }
        route = if (lastServer != null) {
            browserViewModel.attachServer(lastServer)
            AppRoute.Browser(lastServer)
        } else {
            AppRoute.Servers
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(NetflixColors.Background)
    ) {
        when (val current = route) {
            AppRoute.Loading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    androidx.compose.foundation.layout.Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(18.dp)
                    ) {
                        androidx.tv.material3.Text(
                            text = "WEBFLIX TV",
                            color = NetflixColors.Red,
                            fontSize = 36.sp,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Black,
                            letterSpacing = 4.sp
                        )
                        CircularProgressIndicator(
                            color = NetflixColors.Red,
                            strokeWidth = 3.dp
                        )
                    }
                }
            }

            AppRoute.Servers -> {
                ServerScreen(
                    viewModel = serverViewModel,
                    onServerConnected = { server ->
                        browserViewModel.attachServer(server)
                        route = AppRoute.Browser(server)
                    }
                )
            }

            is AppRoute.Browser -> {
                BrowserScreen(
                    viewModel = browserViewModel,
                    onOpenVideo = { selected, siblingVideos ->
                        val list = siblingVideos.ifEmpty { listOf(selected) }
                        val idx = list.indexOfFirst { it.path == selected.path }.coerceAtLeast(0)
                        route = AppRoute.VideoPlayer(
                            server = current.server,
                            playlist = list,
                            startIndex = idx
                        )
                    },
                    onOpenImage = { selected, siblingImages ->
                        val list = siblingImages.ifEmpty { listOf(selected) }
                        val idx = list.indexOfFirst { it.path == selected.path }.coerceAtLeast(0)
                        route = AppRoute.ImageViewer(
                            server = current.server,
                            images = list,
                            startIndex = idx
                        )
                    },
                    onSwitchServer = {
                        route = AppRoute.Servers
                    }
                )
            }

            is AppRoute.VideoPlayer -> {
                VideoPlayerScreen(
                    container = container,
                    server = current.server,
                    playlist = current.playlist,
                    initialIndex = current.startIndex,
                    onExit = { lastPlayedPath ->
                        if (lastPlayedPath.isNotBlank()) {
                            browserViewModel.syncFocusToItem(lastPlayedPath)
                        }
                        route = AppRoute.Browser(current.server)
                    }
                )
            }

            is AppRoute.ImageViewer -> {
                ImageViewerScreen(
                    server = current.server,
                    images = current.images,
                    initialIndex = current.startIndex,
                    onExit = { lastViewedPath ->
                        if (lastViewedPath.isNotBlank()) {
                            browserViewModel.syncFocusToItem(lastViewedPath)
                        }
                        route = AppRoute.Browser(current.server)
                    }
                )
            }
        }
    }
}
