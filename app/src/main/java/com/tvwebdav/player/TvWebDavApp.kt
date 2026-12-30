package com.tvwebdav.player

import android.app.Application
import android.content.ComponentCallbacks2
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import com.tvwebdav.player.data.image.ThumbnailDiskCacheManager
import com.tvwebdav.player.data.image.TvImageLoaderFactory
import com.tvwebdav.player.data.local.AppDatabase
import com.tvwebdav.player.data.local.UserPreferencesRepository
import com.tvwebdav.player.data.webdav.WebDavClient

/**
 * Lightweight dependency container owned by the Application process.
 */
class AppContainer(application: Application) {
    val database: AppDatabase = AppDatabase.create(application)
    val serverDao = database.serverDao()
    val watchHistoryDao = database.watchHistoryDao()
    val userPreferences = UserPreferencesRepository(application)
    val webDavClient = WebDavClient()
    val thumbDiskCache = ThumbnailDiskCacheManager(application.cacheDir)
    val imageLoader: ImageLoader = TvImageLoaderFactory.create(
        context = application,
        webDavClient = webDavClient,
        thumbCache = thumbDiskCache
    )
}

class TvWebDavApp : Application(), SingletonImageLoader.Factory {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        return container.imageLoader
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            // Proactively release cached bitmaps under memory pressure on low-RAM TV devices
            container.imageLoader.memoryCache?.clear()
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        container.imageLoader.memoryCache?.clear()
    }
}
