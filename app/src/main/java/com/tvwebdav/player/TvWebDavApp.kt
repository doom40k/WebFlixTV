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
 * Heavy I/O components (Room, Coil ImageLoader, thumbnail disk cache) are initialized lazily
 * so Application.onCreate() finishes immediately without delaying the first TV frame.
 */
class AppContainer(private val application: Application) {
    val database: AppDatabase by lazy { AppDatabase.create(application) }
    val serverDao by lazy { database.serverDao() }
    val watchHistoryDao by lazy { database.watchHistoryDao() }
    val userPreferences: UserPreferencesRepository by lazy { UserPreferencesRepository(application) }
    val webDavClient: WebDavClient by lazy { WebDavClient() }
    val thumbDiskCache: ThumbnailDiskCacheManager by lazy { ThumbnailDiskCacheManager(application.cacheDir) }

    private val imageLoaderLazy = lazy {
        TvImageLoaderFactory.create(
            context = application,
            webDavClient = webDavClient,
            thumbCache = thumbDiskCache
        )
    }
    val imageLoader: ImageLoader by imageLoaderLazy

    fun trimImageMemoryCache() {
        if (imageLoaderLazy.isInitialized()) {
            imageLoader.memoryCache?.clear()
        }
    }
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
            container.trimImageMemoryCache()
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        container.trimImageMemoryCache()
    }
}
