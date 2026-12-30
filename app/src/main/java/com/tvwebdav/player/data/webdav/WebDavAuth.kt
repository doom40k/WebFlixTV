package com.tvwebdav.player.data.webdav

import okhttp3.Authenticator
import okhttp3.Credentials
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * Supports both Basic and Digest (MD5 / SHA-256) HTTP authentication for WebDAV servers
 * such as Synology, Alist, Nextcloud, fnOS, Nginx, and Apache.
 */
class WebDavAuthenticator(
    private val username: String,
    private val password: String
) : Authenticator {

    private val nonceCounter = AtomicInteger(0)

    override fun authenticate(route: Route?, response: Response): Request? {
        if (username.isBlank() && password.isBlank()) return null
        // Avoid infinite retry loops on bad credentials
        if (responseCount(response) >= 2) return null

        val challenges = response.headers("WWW-Authenticate")
        val digestHeader = challenges.firstOrNull {
            it.trimStart().startsWith("Digest", ignoreCase = true)
        }
        if (digestHeader != null) {
            val authValue = buildDigestHeader(digestHeader, response.request)
            if (authValue != null) {
                return response.request.newBuilder()
                    .header("Authorization", authValue)
                    .build()
            }
        }

        val basicHeader = challenges.firstOrNull {
            it.trimStart().startsWith("Basic", ignoreCase = true)
        }
        if (basicHeader != null || challenges.isNotEmpty()) {
            val credential = Credentials.basic(username, password, Charsets.UTF_8)
            if (response.request.header("Authorization") == credential) {
                return null
            }
            return response.request.newBuilder()
                .header("Authorization", credential)
                .build()
        }

        return null
    }

    private fun buildDigestHeader(challenge: String, request: Request): String? {
        val params = parseDigestParams(challenge)
        val realm = params["realm"] ?: return null
        val nonce = params["nonce"] ?: return null
        val opaque = params["opaque"]
        val qopRaw = params["qop"]
        val algorithm = params["algorithm"]?.uppercase(Locale.US) ?: "MD5"

        val digestAlgo = when {
            algorithm.startsWith("SHA-256") -> "SHA-256"
            else -> "MD5"
        }

        val uri = request.url.encodedPath + (request.url.encodedQuery?.let { "?$it" } ?: "")
        val method = request.method
        val qop = qopRaw
            ?.split(",")
            ?.map { it.trim() }
            ?.firstOrNull { it == "auth" }

        val cnonce = randomHex(16)
        val nc = String.format(Locale.US, "%08x", nonceCounter.incrementAndGet())

        var ha1 = hashHex(digestAlgo, "$username:$realm:$password")
        if (algorithm.endsWith("-SESS")) {
            ha1 = hashHex(digestAlgo, "$ha1:$nonce:$cnonce")
        }
        val ha2 = hashHex(digestAlgo, "$method:$uri")

        val responseHash = if (qop != null) {
            hashHex(digestAlgo, "$ha1:$nonce:$nc:$cnonce:$qop:$ha2")
        } else {
            hashHex(digestAlgo, "$ha1:$nonce:$ha2")
        }

        val parts = mutableListOf(
            """username="$username"""",
            """realm="$realm"""",
            """nonce="$nonce"""",
            """uri="$uri"""",
            """response="$responseHash""""
        )
        if (qop != null) {
            parts += """qop=$qop"""
            parts += """nc=$nc"""
            parts += """cnonce="$cnonce""""
        }
        if (opaque != null) {
            parts += """opaque="$opaque""""
        }
        if (params.containsKey("algorithm")) {
            parts += """algorithm=$algorithm"""
        }
        return "Digest ${parts.joinToString(", ")}"
    }

    private fun parseDigestParams(header: String): Map<String, String> {
        val body = header.substringAfter(" ", "")
        val result = mutableMapOf<String, String>()
        val regex = Regex("""([a-zA-Z0-9_-]+)=("([^"]*)"|([^,\s]+))""")
        regex.findAll(body).forEach { match ->
            val key = match.groupValues[1].lowercase(Locale.US)
            val value = match.groupValues[3].ifEmpty { match.groupValues[4] }
            result[key] = value
        }
        return result
    }

    private fun hashHex(algorithm: String, input: String): String {
        val bytes = MessageDigest.getInstance(algorithm).digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun randomHex(byteCount: Int): String {
        val bytes = ByteArray(byteCount)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun responseCount(response: Response): Int {
        var count = 1
        var prior = response.priorResponse
        while (prior != null) {
            count++
            prior = prior.priorResponse
        }
        return count
    }
}

/**
 * Adds preemptive Basic Authorization header when credentials are provided so servers
 * that accept Basic auth don't need an extra 401 round-trip per media range/thumbnail request.
 * If the server demands Digest auth, [WebDavAuthenticator] seamlessly handles the 401 challenge.
 */
class PreemptiveBasicAuthInterceptor(
    private val username: String,
    private val password: String
) : Interceptor {
    private val headerValue: String? = if (username.isNotBlank() || password.isNotBlank()) {
        Credentials.basic(username, password, Charsets.UTF_8)
    } else {
        null
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val auth = headerValue
        if (auth == null || original.header("Authorization") != null) {
            return chain.proceed(original)
        }
        val authed = original.newBuilder()
            .header("Authorization", auth)
            .build()
        return chain.proceed(authed)
    }
}

object SelfSignedSslHelper {
    data class UnsafeSslConfig(
        val sslSocketFactory: SSLSocketFactory,
        val trustManager: X509TrustManager,
        val hostnameVerifier: HostnameVerifier
    )

    fun createUnsafeConfig(): UnsafeSslConfig {
        val trustManager = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val sslContext = SSLContext.getInstance("TLS")
        sslContext.init(null, arrayOf<TrustManager>(trustManager), SecureRandom())
        val verifier = HostnameVerifier { _, _ -> true }
        return UnsafeSslConfig(sslContext.socketFactory, trustManager, verifier)
    }
}
