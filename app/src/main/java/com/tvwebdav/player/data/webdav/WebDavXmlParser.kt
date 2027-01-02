package com.tvwebdav.player.data.webdav

import com.tvwebdav.player.domain.model.MediaItem
import com.tvwebdav.player.domain.model.MediaType
import com.tvwebdav.player.domain.model.WebDavServer
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.InputStream
import java.io.InputStreamReader
import java.net.URI
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import javax.xml.parsers.SAXParserFactory

/**
 * Streaming SAX parser for WebDAV PROPFIND (207 Multi-Status) XML responses.
 * Uses constant memory regardless of how many thousands of files exist in a directory.
 */
object WebDavXmlParser {

    private val DATE_FORMATS = listOf(
        "EEE, dd MMM yyyy HH:mm:ss zzz",
        "EEE, dd-MMM-yy HH:mm:ss zzz",
        "yyyy-MM-dd'T'HH:mm:ss'Z'",
        "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
        "yyyy-MM-dd'T'HH:mm:ssXXX",
        "yyyy-MM-dd HH:mm:ss"
    )

    fun parsePropfindResponse(
        inputStream: InputStream,
        server: WebDavServer,
        requestedDirectoryPath: String
    ): List<MediaItem> {
        val factory = SAXParserFactory.newInstance().apply {
            isNamespaceAware = true
        }
        val parser = factory.newSAXParser()
        val normalizedRequested = normalizeComparablePath(requestedDirectoryPath)
        val items = mutableListOf<MediaItem>()

        val handler = object : DefaultHandler() {
            private var inResponse = false
            private var inResourceType = false
            private var currentTag: String? = null
            private val textBuffer = StringBuilder()

            private var href: String = ""
            private var displayName: String = ""
            private var isCollection: Boolean = false
            private var contentLength: Long = 0L
            private var lastModified: Long = 0L
            private var contentType: String? = null

            override fun startElement(
                uri: String?,
                localName: String?,
                qName: String?,
                attributes: Attributes?
            ) {
                val tag = cleanTagName(localName, qName)
                when (tag) {
                    "response" -> {
                        inResponse = true
                        href = ""
                        displayName = ""
                        isCollection = false
                        contentLength = 0L
                        lastModified = 0L
                        contentType = null
                    }
                    "resourcetype" -> {
                        if (inResponse) inResourceType = true
                    }
                    "collection" -> {
                        if (inResponse && inResourceType) isCollection = true
                    }
                    "href", "displayname", "getcontentlength", "getlastmodified", "getcontenttype" -> {
                        if (inResponse) {
                            currentTag = tag
                            textBuffer.setLength(0)
                        }
                    }
                }
            }

            override fun characters(ch: CharArray, start: Int, length: Int) {
                if (currentTag != null) {
                    textBuffer.append(ch, start, length)
                }
            }

            override fun endElement(uri: String?, localName: String?, qName: String?) {
                val tag = cleanTagName(localName, qName)
                when (tag) {
                    "href" -> if (currentTag == "href") {
                        href = textBuffer.toString().trim()
                        currentTag = null
                    }
                    "displayname" -> if (currentTag == "displayname") {
                        displayName = textBuffer.toString().trim()
                        currentTag = null
                    }
                    "getcontentlength" -> if (currentTag == "getcontentlength") {
                        contentLength = textBuffer.toString().trim().toLongOrNull() ?: 0L
                        currentTag = null
                    }
                    "getlastmodified" -> if (currentTag == "getlastmodified") {
                        lastModified = parseDateMillis(textBuffer.toString().trim())
                        currentTag = null
                    }
                    "getcontenttype" -> if (currentTag == "getcontenttype") {
                        contentType = textBuffer.toString().trim().ifEmpty { null }
                        currentTag = null
                    }
                    "resourcetype" -> inResourceType = false
                    "response" -> {
                        if (inResponse && href.isNotBlank()) {
                            buildMediaItem(
                                rawHref = href,
                                displayName = displayName,
                                isCollection = isCollection,
                                contentLength = contentLength,
                                lastModified = lastModified,
                                contentType = contentType,
                                server = server,
                                normalizedRequested = normalizedRequested
                            )?.let { items.add(it) }
                        }
                        inResponse = false
                    }
                }
            }
        }

        parser.parse(InputSource(InputStreamReader(inputStream, Charsets.UTF_8)), handler)
        return items
    }

    private fun buildMediaItem(
        rawHref: String,
        displayName: String,
        isCollection: Boolean,
        contentLength: Long,
        lastModified: Long,
        contentType: String?,
        server: WebDavServer,
        normalizedRequested: String
    ): MediaItem? {
        val rawPath = extractRawPath(rawHref)
        val decodedPath = decodePath(rawPath)
        val comparablePath = normalizeComparablePath(decodedPath)

        // Exclude the requested directory entry itself
        if (comparablePath == normalizedRequested) return null

        val effectiveIsCollection = isCollection || rawHref.endsWith("/")
        val canonicalPath = if (effectiveIsCollection) {
            WebDavServer.ensureDirectorySlashes(decodedPath)
        } else {
            "/" + decodedPath.trimStart('/')
        }

        val fallbackName = decodedPath.trimEnd('/').substringAfterLast('/')
        val resolvedName = displayName.ifBlank { fallbackName }
        if (resolvedName.isBlank()) return null

        val mediaType = MediaItem.detectType(resolvedName, effectiveIsCollection, contentType)
        // Only expose folders, videos, audio tracks, and images in our TV media browser
        if (mediaType == MediaType.OTHER) return null

        val fullUrl = buildFullUrl(server, rawHref, canonicalPath)

        return MediaItem(
            path = canonicalPath,
            fullUrl = fullUrl,
            name = resolvedName,
            type = mediaType,
            sizeBytes = if (mediaType == MediaType.FOLDER) 0L else contentLength,
            lastModifiedMillis = lastModified,
            mimeType = contentType
        )
    }

    private fun cleanTagName(localName: String?, qName: String?): String {
        val candidate = if (!localName.isNullOrBlank()) localName else qName.orEmpty()
        return candidate.substringAfterLast(':').lowercase(Locale.US)
    }

    private fun extractRawPath(rawHref: String): String {
        return try {
            if (rawHref.startsWith("http://", ignoreCase = true) ||
                rawHref.startsWith("https://", ignoreCase = true)
            ) {
                URI(rawHref).rawPath ?: rawHref
            } else {
                rawHref
            }
        } catch (_: Exception) {
            val schemeIdx = rawHref.indexOf("://")
            if (schemeIdx >= 0) {
                val slashIdx = rawHref.indexOf('/', schemeIdx + 3)
                if (slashIdx >= 0) rawHref.substring(slashIdx) else "/"
            } else {
                rawHref
            }
        }
    }

    private fun decodePath(rawPath: String): String {
        return try {
            // Preserve literal '+' characters by escaping before URLDecoder
            URLDecoder.decode(rawPath.replace("+", "%2B"), "UTF-8")
        } catch (_: Exception) {
            rawPath
        }
    }

    private fun buildFullUrl(server: WebDavServer, rawHref: String, decodedPath: String): String {
        if (rawHref.startsWith("http://", ignoreCase = true) ||
            rawHref.startsWith("https://", ignoreCase = true)
        ) {
            return rawHref
        }
        val encodedPath = WebDavUrlEncoder.encodePath(decodedPath)
        return server.originUrl.trimEnd('/') + encodedPath
    }

    internal fun normalizeComparablePath(path: String): String {
        val cleaned = path.trim().replace(Regex("/+"), "/")
        return if (cleaned == "/") "/" else cleaned.trimEnd('/')
    }

    internal fun parseDateMillis(raw: String): Long {
        if (raw.isBlank()) return 0L
        for (pattern in DATE_FORMATS) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("GMT")
                }
                val parsed = sdf.parse(raw)
                if (parsed != null) return parsed.time
            } catch (_: Exception) {
                // Try next date format
            }
        }
        return 0L
    }
}

object WebDavUrlEncoder {
    /**
     * Percent-encodes each path segment cleanly for RFC 3986 URIs without encoding slashes.
     */
    fun encodePath(decodedPath: String): String {
        val normalized = if (decodedPath.startsWith("/")) decodedPath else "/$decodedPath"
        val trailingSlash = normalized.endsWith("/") && normalized.length > 1
        val segments = normalized.trim('/').split('/').filter { it.isNotEmpty() }
        if (segments.isEmpty()) return "/"
        val encoded = segments.joinToString("/") { encodeSegment(it) }
        return if (trailingSlash) "/$encoded/" else "/$encoded"
    }

    private fun encodeSegment(segment: String): String {
        val bytes = segment.toByteArray(Charsets.UTF_8)
        val sb = StringBuilder(bytes.size)
        for (b in bytes) {
            val c = b.toInt() and 0xFF
            val isUnreserved = (c in 'a'.code..'z'.code) ||
                (c in 'A'.code..'Z'.code) ||
                (c in '0'.code..'9'.code) ||
                c == '-'.code || c == '.'.code || c == '_'.code || c == '~'.code
            if (isUnreserved) {
                sb.append(c.toChar())
            } else {
                sb.append('%')
                sb.append(HEX_CHARS[c ushr 4])
                sb.append(HEX_CHARS[c and 0x0F])
            }
        }
        return sb.toString()
    }

    private val HEX_CHARS = "0123456789ABCDEF".toCharArray()
}
