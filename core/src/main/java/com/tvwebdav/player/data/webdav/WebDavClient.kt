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
            val encodedPath = WebDavUrlEncoder.encodePath(server.rootPath)
            val primaryUrl = server.originUrl.trimEnd('/') + encodedPath
            val trimmedUrl = if (primaryUrl.endsWith("/") && server.rootPath != "/") {
                primaryUrl.trimEnd('/')
            } else {
                null
            }

            // Start with Depth: 1 (identical to listDirectory) so any server that can browse
            // directories passes immediately, then try Depth: 0, non-trailing-slash, and empty-body variants.
            val attempts = buildList {
                add(PropfindAttempt(primaryUrl, "1", sendXmlBody = true))
                add(PropfindAttempt(primaryUrl, "0", sendXmlBody = true))
                if (trimmedUrl != null) {
                    add(PropfindAttempt(trimmedUrl, "1", sendXmlBody = true))
                    add(PropfindAttempt(trimmedUrl, "0", sendXmlBody = true))
                }
                add(PropfindAttempt(primaryUrl, "1", sendXmlBody = false))
                if (trimmedUrl != null) {
                    add(PropfindAttempt(trimmedUrl, "1", sendXmlBody = false))
                }
            }

            var lastCode = 0
            var lastFinalUrl = primaryUrl
            var lastAllowHeader: String? = null
            for (attempt in attempts) {
                val body = if (attempt.sendXmlBody) {
                    PROPFIND_BODY.toRequestBody(XML_MEDIA_TYPE)
                } else {
                    null
                }
                val request = Request.Builder()
                    .url(attempt.url)
                    .method("PROPFIND", body)
                    .header("Depth", attempt.depth)
                    .build()

                client.newCall(request).execute().use { response ->
                    lastCode = response.code
                    lastFinalUrl = response.request.url.toString()
                    lastAllowHeader = response.header("Allow")
                    when (response.code) {
                        in 200..299 -> return@withContext Result.success(Unit)
                        401 -> return@withContext Result.failure(IOException("认证失败 (401)：请检查用户名或密码"))
                        403 -> return@withContext Result.failure(IOException("无权访问该目录 (403)：请检查该账号的 WebDAV 读取权限"))
                        404 -> return@withContext Result.failure(IOException("路径不存在 (404)：$lastFinalUrl"))
                        400, 405, 501 -> { /* Retry next compatible PROPFIND variant */ }
                        else -> return@withContext Result.failure(IOException("服务器返回异常状态码: HTTP ${response.code}"))
                    }
                }
            }

            if (lastCode == 405) {
                val allowSuffix = lastAllowHeader?.takeIf { it.isNotBlank() }?.let { "，允许方法: $it" }.orEmpty()
                Result.failure(
                    IOException("服务器拒绝 PROPFIND 请求 (HTTP 405) · 请求地址: $lastFinalUrl$allowSuffix。请确认路径后缀（如 /dav）正确且服务端已开启 WebDAV")
                )
            } else {
                Result.failure(IOException("服务器返回异常状态码: HTTP $lastCode ($lastFinalUrl)"))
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
            val primaryUrl = server.originUrl.trimEnd('/') + WebDavUrlEncoder.encodePath(normalizedPath)
            val candidateUrls = buildList {
                add(primaryUrl)
                if (primaryUrl.endsWith("/") && normalizedPath != "/") {
                    add(primaryUrl.trimEnd('/'))
                }
            }
            val client = getStreamingClient(server)

            var lastFailure: IOException? = null
            for ((index, targetUrl) in candidateUrls.withIndex()) {
                val request = Request.Builder()
                    .url(targetUrl)
                    .method("PROPFIND", PROPFIND_BODY.toRequestBody(XML_MEDIA_TYPE))
                    .header("Depth", "1")
                    .build()

                client.newCall(request).execute().use { response ->
                    if (response.isSuccessful) {
                        val bodyStream = response.body?.byteStream()
                            ?: return@withContext Result.success(emptyList())

                        val items = WebDavXmlParser.parsePropfindResponse(
                            inputStream = bodyStream,
                            server = server,
                            requestedDirectoryPath = normalizedPath
                        )
                        return@withContext Result.success(items)
                    }
                    if (response.code == 405 && index < candidateUrls.lastIndex) {
                        // Retry without trailing slash
                    } else {
                        val reason = when (response.code) {
                            401 -> "认证失败 (401)，请检查服务器账号密码"
                            403 -> "没有读取该目录的权限 (403)"
                            404 -> "目录不存在 (404)"
                            405 -> "目录不支持 WebDAV (HTTP 405)：${response.request.url}"
                            else -> "目录加载失败 (HTTP ${response.code})"
                        }
                        lastFailure = IOException(reason)
                        return@withContext Result.failure(lastFailure!!)
                    }
                }
            }
            Result.failure(lastFailure ?: IOException("无法读取目录"))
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

    private data class PropfindAttempt(
        val url: String,
        val depth: String,
        val sendXmlBody: Boolean
    )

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
