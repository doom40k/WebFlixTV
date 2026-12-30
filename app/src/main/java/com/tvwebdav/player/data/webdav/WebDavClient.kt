package com.tvwebdav.player.data.webdav

import com.tvwebdav.player.domain.model.MediaItem
import com.tvwebdav.player.domain.model.WebDavServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Dispatcher
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class WebDavClient {

    private val browseClients = ConcurrentHashMap<String, OkHttpClient>()
    private val imageClients = ConcurrentHashMap<String, OkHttpClient>()

    fun getStreamingClient(server: WebDavServer): OkHttpClient {
        val key = clientCacheKey(server)
        return browseClients.computeIfAbsent(key) {
            buildClient(server = server, isImagePool = false)
        }
    }

    /**
     * Dedicated concurrency-throttled client for TV thumbnail & image loading so browsing
     * large photo folders never saturates low-power TV box CPUs or home NAS I/O.
     */
    fun getImageClient(server: WebDavServer): OkHttpClient {
        val key = clientCacheKey(server)
        return imageClients.computeIfAbsent(key) {
            buildClient(server = server, isImagePool = true)
        }
    }

    fun clearCachedClients() {
        browseClients.clear()
        imageClients.clear()
    }

    suspend fun testConnection(server: WebDavServer): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val client = buildClient(server = server, isImagePool = false)
            val targetUrl = server.originUrl.trimEnd('/') + WebDavUrlEncoder.encodePath(server.rootPath)
            val request = Request.Builder()
                .url(targetUrl)
                .method("PROPFIND", PROPFIND_BODY.toRequestBody(XML_MEDIA_TYPE))
                .header("Depth", "0")
                .build()

            client.newCall(request).execute().use { response ->
                when (response.code) {
                    in 200..299 -> Result.success(Unit)
                    401 -> Result.failure(IOException("认证失败 (401)：请检查用户名或密码"))
                    403 -> Result.failure(IOException("无权访问该目录 (403)"))
                    404 -> Result.failure(IOException("路径不存在 (404)：请检查 WebDAV 地址"))
                    else -> Result.failure(IOException("服务器返回异常状态码: HTTP ${response.code}"))
                }
            }
        } catch (e: Exception) {
            Result.failure(IOException("连接失败: ${e.localizedMessage ?: e.javaClass.simpleName}", e))
        }
    }

    suspend fun listDirectory(
        server: WebDavServer,
        directoryPath: String
    ): Result<List<MediaItem>> = withContext(Dispatchers.IO) {
        try {
            val normalizedPath = WebDavServer.ensureDirectorySlashes(directoryPath)
            val targetUrl = server.originUrl.trimEnd('/') + WebDavUrlEncoder.encodePath(normalizedPath)
            val client = getStreamingClient(server)

            val request = Request.Builder()
                .url(targetUrl)
                .method("PROPFIND", PROPFIND_BODY.toRequestBody(XML_MEDIA_TYPE))
                .header("Depth", "1")
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    val reason = when (response.code) {
                        401 -> "认证失败 (401)，请检查服务器账号密码"
                        403 -> "没有读取该目录的权限 (403)"
                        404 -> "目录不存在 (404)"
                        else -> "目录加载失败 (HTTP ${response.code})"
                    }
                    return@withContext Result.failure(IOException(reason))
                }
                val bodyStream = response.body?.byteStream()
                    ?: return@withContext Result.success(emptyList())

                val items = WebDavXmlParser.parsePropfindResponse(
                    inputStream = bodyStream,
                    server = server,
                    requestedDirectoryPath = normalizedPath
                )
                Result.success(items)
            }
        } catch (e: Exception) {
            Result.failure(IOException("无法读取目录: ${e.localizedMessage ?: "网络异常"}", e))
        }
    }

    private fun buildClient(server: WebDavServer, isImagePool: Boolean): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(if (isImagePool) 25L else 60L, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)

        if (isImagePool) {
            val dispatcher = Dispatcher().apply {
                maxRequests = 8
                maxRequestsPerHost = 4
            }
            builder.dispatcher(dispatcher)
        }

        if (server.username.isNotBlank() || server.password.isNotBlank()) {
            builder.addInterceptor(PreemptiveBasicAuthInterceptor(server.username, server.password))
            builder.authenticator(WebDavAuthenticator(server.username, server.password))
        }

        if (server.trustSelfSignedCert) {
            val unsafe = SelfSignedSslHelper.createUnsafeConfig()
            builder.sslSocketFactory(unsafe.sslSocketFactory, unsafe.trustManager)
            builder.hostnameVerifier(unsafe.hostnameVerifier)
        }

        return builder.build()
    }

    private fun clientCacheKey(server: WebDavServer): String {
        return "${server.id}|${server.normalizedBaseUrl}|${server.username}|${server.password.hashCode()}|${server.trustSelfSignedCert}"
    }

    companion object {
        private val XML_MEDIA_TYPE = "application/xml; charset=utf-8".toMediaType()
        private const val PROPFIND_BODY = """<?xml version="1.0" encoding="utf-8"?>
<D:propfind xmlns:D="DAV:">
  <D:prop>
    <D:resourcetype/>
    <D:displayname/>
    <D:getcontentlength/>
    <D:getlastmodified/>
    <D:getcontenttype/>
  </D:prop>
</D:propfind>"""
    }
}
