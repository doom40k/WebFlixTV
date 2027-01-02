package com.tvwebdav.mobile

import android.app.Application
import android.content.ComponentCallbacks2
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import com.tvwebdav.mobile.playback.MobilePlaybackController
import com.tvwebdav.player.AppContainer

class MobileWebDavApp : Application(), SingletonImageLoader.Factory {

    lateinit var container: AppContainer
        private set

    lateinit var playbackController: MobilePlaybackController
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        playbackController = MobilePlaybackController(this, container)
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        return container.imageLoader
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            container.trimImageMemoryCache()
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        container.trimImageMemoryCache()
    }
}
