package com.tvwebdav.player

import android.app.Application
import coil3.ImageLoader
import com.tvwebdav.player.data.image.ThumbnailDiskCacheManager
import com.tvwebdav.player.data.image.TvImageLoaderFactory
import com.tvwebdav.player.data.local.AppDatabase
import com.tvwebdav.player.data.local.UserPreferencesRepository
import com.tvwebdav.player.data.webdav.WebDavClient

/**
 * Shared lightweight dependency container owned by the Application process (both TV and Mobile).
 * Heavy I/O components (Room, Coil ImageLoader, thumbnail disk cache) are initialized lazily
 * so Application.onCreate() finishes immediately without delaying the first frame.
 */
class AppContainer(val application: Application) {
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
