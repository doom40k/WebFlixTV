package com.tvwebdav.player.data.lan

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class LanInputServerTest {

    @Test
    fun simpleJsonRoundTripsChineseAndSpecialCharacters() {
        val original = LanFormPayload(
            name = "家庭 NAS \"主盘\"",
            baseUrl = "https://nas.example.com:5244/dav/电影",
            username = "admin\\user",
            password = "p@ss\"w0rd#123!",
            trustSelfSignedCert = false,
            action = "save"
        )
        val encoded = SimpleJson.encodePayload(original)
        val decoded = SimpleJson.decodePayload(encoded)
        assertNotNull(decoded)
        assertEquals(original.name, decoded?.name)
        assertEquals(original.baseUrl, decoded?.baseUrl)
        assertEquals(original.username, decoded?.username)
        assertEquals(original.password, decoded?.password)
        assertEquals(original.trustSelfSignedCert, decoded?.trustSelfSignedCert)
    }

    @Test
    fun embeddedServerServesMobileHtmlAndReceivesUpdatedPayload() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val received = AtomicReference<LanFormPayload?>()
        val latch = CountDownLatch(1)

        val server = LanInputServer(
            currentFormProvider = {
                LanFormPayload("NAS", "http://192.168.1.2:5244/dav", "u", "p", true)
            },
            onPhoneConnected = {},
            onPayloadReceived = {
                received.set(it)
                latch.countDown()
            }
        )

        try {
            val info = server.start(scope, preferredPort = 0, explicitHostIp = "127.0.0.1").getOrThrow()

            // 1. Verify HTML page loads both with QR URL and direct host:port address
            val pageConn = URL(info.url).openConnection() as HttpURLConnection
            assertEquals(200, pageConn.responseCode)
            val html = pageConn.inputStream.bufferedReader(Charsets.UTF_8).readText()
            assertTrue(html.contains("WEBFLIX"))
            assertTrue(html.contains(info.token))
            pageConn.disconnect()

            val directConn = URL("http://127.0.0.1:${info.port}/").openConnection() as HttpURLConnection
            assertEquals(200, directConn.responseCode)
            directConn.disconnect()

            // 2. Verify invalid token is rejected on API endpoints
            val badConn = URL("http://127.0.0.1:${info.port}/api/state?t=wrong").openConnection() as HttpURLConnection
            assertEquals(403, badConn.responseCode)
            badConn.disconnect()

            // 3. Verify POST /api/update delivers UTF-8 payload
            val postConn = URL("http://127.0.0.1:${info.port}/api/update?t=${info.token}").openConnection() as HttpURLConnection
            postConn.requestMethod = "POST"
            postConn.doOutput = true
            postConn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            val body = """{"name":"客厅影视","baseUrl":"http://192.168.1.99:5244/dav","username":"tv","password":"a\"b","trustSelfSignedCert":true,"action":"save"}"""
            postConn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            assertEquals(200, postConn.responseCode)
            postConn.disconnect()

            assertTrue(latch.await(3, TimeUnit.SECONDS))
            val payload = received.get()
            assertNotNull(payload)
            assertEquals("客厅影视", payload?.name)
            assertEquals("http://192.168.1.99:5244/dav", payload?.baseUrl)
            assertEquals("tv", payload?.username)
            assertEquals("a\"b", payload?.password)
            assertEquals("save", payload?.action)
        } finally {
            server.stop()
            scope.cancel()
        }
    }
}
