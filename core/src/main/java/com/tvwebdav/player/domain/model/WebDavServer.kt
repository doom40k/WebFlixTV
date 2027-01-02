package com.tvwebdav.player.domain.model

data class WebDavServer(
    val id: Long = 0L,
    val name: String,
    val baseUrl: String,
    val username: String = "",
    val password: String = "",
    val trustSelfSignedCert: Boolean = false
) {
    /**
     * Normalized base URL without trailing slash (e.g. "http://192.168.1.10:5244/dav").
     */
    val normalizedBaseUrl: String
        get() = baseUrl.trim().trimEnd('/')

    /**
     * Origin scheme + authority (e.g. "http://192.168.1.10:5244").
     */
    val originUrl: String
        get() {
            val trimmed = normalizedBaseUrl
            val schemeEnd = trimmed.indexOf("://")
            if (schemeEnd < 0) return trimmed
            val pathStart = trimmed.indexOf('/', schemeEnd + 3)
            return if (pathStart < 0) trimmed else trimmed.substring(0, pathStart)
        }

    /**
     * Root path portion of baseUrl (always starts and ends with "/", e.g. "/dav/" or "/").
     */
    val rootPath: String
        get() {
            val trimmed = normalizedBaseUrl
            val schemeEnd = trimmed.indexOf("://")
            val pathStart = if (schemeEnd >= 0) trimmed.indexOf('/', schemeEnd + 3) else -1
            val rawPath = if (pathStart < 0) "/" else trimmed.substring(pathStart)
            return ensureDirectorySlashes(rawPath)
        }

    companion object {
        fun ensureDirectorySlashes(path: String): String {
            var p = path.trim()
            if (!p.startsWith("/")) p = "/$p"
            if (!p.endsWith("/")) p = "$p/"
            return p.replace(Regex("/+"), "/")
        }
    }
}
