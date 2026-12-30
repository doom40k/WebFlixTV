package com.tvwebdav.player.data.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.key.Keyer
import coil3.request.Options
import com.tvwebdav.player.data.webdav.WebDavClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

class WebDavImageKeyer : Keyer<WebDavImageModel> {
    override fun key(data: WebDavImageModel, options: Options): String = data.cacheKey()
}

/**
 * Memory-safe Coil 3 fetcher for WebDAV images:
 * - Thumbnails: check compact local disk cache first; on miss, stream to temp file,
 *   downsample via inSampleSize directly into RGB_565 (50% less RAM than ARGB_8888),
 *   and persist a compact ~30KB JPEG thumbnail for instant future loads.
 * - Full-screen images: cap decoded dimensions to TV resolution (1920x1080) with
 *   automatic OOM fallback downsampling.
 */
class WebDavImageFetcher(
    private val context: Context,
    private val data: WebDavImageModel,
    private val webDavClient: WebDavClient,
    private val thumbCache: ThumbnailDiskCacheManager
) : Fetcher {

    override suspend fun fetch(): FetchResult = withContext(Dispatchers.IO) {
        val cacheKey = data.cacheKey()

        // 1. Fast path: local compact thumbnail cache hit
        if (data.isThumbnail) {
            val cachedFile = thumbCache.getFile(cacheKey)
            if (cachedFile.exists() && cachedFile.length() > 0L) {
                val bitmap = decodeDownsampledFile(
                    file = cachedFile,
                    reqWidth = data.targetWidthPx,
                    reqHeight = data.targetHeightPx,
                    preferRgb565 = true
                )
                if (bitmap != null) {
                    thumbCache.touch(cachedFile)
                    return@withContext ImageFetchResult(
                        image = bitmap.asImage(),
                        isSampled = true,
                        dataSource = DataSource.DISK
                    )
                } else {
                    cachedFile.delete()
                }
            }
        }

        // 2. Network fetch streamed directly to temporary file to avoid holding huge raw images in RAM
        val tempFile = File.createTempFile("webdav_img_", ".tmp", context.cacheDir)
        try {
            val client = webDavClient.getImageClient(data.server)
            val request = Request.Builder()
                .url(data.url)
                .get()
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("Image HTTP ${response.code}: ${data.url}")
                }
                val body = response.body ?: throw IOException("Empty image body: ${data.url}")
                body.byteStream().use { input ->
                    FileOutputStream(tempFile).use { output ->
                        input.copyTo(output, bufferSize = 16 * 1024)
                    }
                }
            }

            val bitmap = decodeDownsampledFile(
                file = tempFile,
                reqWidth = data.targetWidthPx,
                reqHeight = data.targetHeightPx,
                preferRgb565 = data.isThumbnail
            ) ?: throw IOException("Failed to decode image: ${data.url}")

            // 3. Persist compact thumbnail to local cache atomically
            if (data.isThumbnail) {
                writeCompactThumbnail(bitmap, thumbCache.getFile(cacheKey))
                thumbCache.recordWriteAndMaybeTrim()
            }

            ImageFetchResult(
                image = bitmap.asImage(),
                isSampled = true,
                dataSource = DataSource.NETWORK
            )
        } finally {
            tempFile.delete()
        }
    }

    private fun decodeDownsampledFile(
        file: File,
        reqWidth: Int,
        reqHeight: Int,
        preferRgb565: Boolean
    ): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sampleSize = calculateInSampleSize(
            srcWidth = bounds.outWidth,
            srcHeight = bounds.outHeight,
            reqWidth = reqWidth,
            reqHeight = reqHeight
        )

        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = if (preferRgb565) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888
            inMutable = false
        }

        // Guard against extreme images on low-RAM TV boxes with automatic OOM retry
        repeat(2) {
            try {
                return BitmapFactory.decodeFile(file.absolutePath, decodeOptions)
            } catch (_: OutOfMemoryError) {
                sampleSize *= 2
                decodeOptions.inSampleSize = sampleSize
                decodeOptions.inPreferredConfig = Bitmap.Config.RGB_565
            }
        }
        return null
    }

    private fun writeCompactThumbnail(bitmap: Bitmap, targetFile: File) {
        val tmp = File(targetFile.parentFile, "${targetFile.name}.part")
        runCatching {
            FileOutputStream(tmp).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 82, out)
            }
            if (targetFile.exists()) targetFile.delete()
            tmp.renameTo(targetFile)
        }.onFailure {
            tmp.delete()
        }
    }

    class Factory(
        private val context: Context,
        private val webDavClient: WebDavClient,
        private val thumbCache: ThumbnailDiskCacheManager
    ) : Fetcher.Factory<WebDavImageModel> {
        override fun create(
            data: WebDavImageModel,
            options: Options,
            imageLoader: ImageLoader
        ): Fetcher {
            return WebDavImageFetcher(
                context = context,
                data = data,
                webDavClient = webDavClient,
                thumbCache = thumbCache
            )
        }
    }

    companion object {
        internal fun calculateInSampleSize(
            srcWidth: Int,
            srcHeight: Int,
            reqWidth: Int,
            reqHeight: Int
        ): Int {
            var inSampleSize = 1
            if (srcHeight > reqHeight || srcWidth > reqWidth) {
                val halfHeight = srcHeight / 2
                val halfWidth = srcWidth / 2
                while ((halfHeight / inSampleSize) >= reqHeight &&
                    (halfWidth / inSampleSize) >= reqWidth
                ) {
                    inSampleSize *= 2
                }
            }
            return inSampleSize.coerceAtLeast(1)
        }
    }
}
