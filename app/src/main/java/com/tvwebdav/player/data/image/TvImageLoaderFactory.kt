package com.tvwebdav.player.data.image

import android.content.Context
import coil3.ImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.request.crossfade
import com.tvwebdav.player.data.webdav.WebDavClient
import okio.Path.Companion.toOkioPath

object TvImageLoaderFactory {

    /**
     * Builds a TV-tuned Coil 3 ImageLoader with strict 18% heap memory ceiling
     * and custom downsampling WebDAV thumbnail pipeline.
     */
    fun create(
        context: Context,
        webDavClient: WebDavClient,
        thumbCache: ThumbnailDiskCacheManager
    ): ImageLoader {
        val appContext = context.applicationContext
        return ImageLoader.Builder(appContext)
            .memoryCache {
                MemoryCache.Builder()
                    // Keep RAM usage strictly bounded on 1GB-2GB Android TV boxes
                    .maxSizePercent(appContext, 0.18)
                    .weakReferencesEnabled(false)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(appContext.cacheDir.resolve("coil_disk_cache").toOkioPath())
                    .maxSizeBytes(128L * 1024L * 1024L)
                    .build()
            }
            .components {
                add(WebDavImageKeyer())
                add(WebDavImageFetcher.Factory(appContext, webDavClient, thumbCache))
            }
            .crossfade(150)
            .build()
    }
}
