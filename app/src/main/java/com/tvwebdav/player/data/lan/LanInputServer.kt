package com.tvwebdav.player.data.lan

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.Locale

data class LanFormPayload(
    val name: String,
    val baseUrl: String,
    val username: String,
    val password: String,
    val trustSelfSignedCert: Boolean,
    val action: String = "sync" // "sync" | "test" | "save"
)

data class LanServerInfo(
    val url: String,
    val hostIp: String,
    val port: Int,
    val token: String
)

/**
 * Lightweight embedded HTTP server running solely while the TV Add/Edit Server modal is open.
 * Lets users scan a QR code on the TV with any phone browser (WeChat / Camera / Safari / Chrome)
 * to type or paste WebDAV URLs & credentials effortlessly over LAN.
 */
class LanInputServer(
    private val currentFormProvider: () -> LanFormPayload,
    private val onPhoneConnected: () -> Unit,
    private val onPayloadReceived: (LanFormPayload) -> Unit
) {
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private var sessionToken: String = ""

    fun start(
        scope: CoroutineScope,
        preferredPort: Int = 18888,
        explicitHostIp: String? = null
    ): Result<LanServerInfo> {
        stop()
        val hostIp = explicitHostIp ?: findLanIpv4Address()
            ?: return Result.failure(IllegalStateException("未检测到局域网 IP，请确认电视已连接 Wi-Fi 或网线"))

        val socket = try {
            ServerSocket(preferredPort).apply { reuseAddress = true }
        } catch (_: Exception) {
            try {
                ServerSocket(0).apply { reuseAddress = true }
            } catch (e: Exception) {
                return Result.failure(e)
            }
        }

        val token = generateToken()
        serverSocket = socket
        sessionToken = token

        val port = socket.localPort
        val url = "http://$hostIp:$port/?t=$token"

        acceptJob = scope.launch(Dispatchers.IO) {
            while (isActive && !socket.isClosed) {
                try {
                    val client = socket.accept()
                    launch(Dispatchers.IO) {
                        handleClient(client)
                    }
                } catch (_: Exception) {
                    if (socket.isClosed) break
                }
            }
        }

        return Result.success(
            LanServerInfo(
                url = url,
                hostIp = hostIp,
                port = port,
                token = token
            )
        )
    }

    fun stop() {
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        sessionToken = ""
    }

    private fun handleClient(socket: Socket) {
        socket.use { client ->
            client.soTimeout = 10_000
            val input = BufferedInputStream(client.getInputStream())
            val output = client.getOutputStream()

            val requestLine = readAsciiLine(input) ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase(Locale.US)
            val rawTarget = parts[1]

            val headers = mutableMapOf<String, String>()
            while (true) {
                val line = readAsciiLine(input) ?: break
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon > 0) {
                    val key = line.substring(0, colon).trim().lowercase(Locale.US)
                    val value = line.substring(colon + 1).trim()
                    headers[key] = value
                }
            }

            val path = rawTarget.substringBefore('?')
            val query = rawTarget.substringAfter('?', "")
            val token = parseQueryParam(query, "t")

            if (method == "OPTIONS") {
                writeResponse(output, 204, "No Content", "text/plain; charset=utf-8", ByteArray(0))
                return
            }

            if (method == "GET" && (path == "/" || path.isEmpty())) {
                onPhoneConnected()
                val html = buildMobilePageHtml(sessionToken)
                writeResponse(
                    output,
                    200,
                    "OK",
                    "text/html; charset=utf-8",
                    html.toByteArray(Charsets.UTF_8)
                )
                return
            }

            if (token != sessionToken) {
                writeResponse(
                    output,
                    403,
                    "Forbidden",
                    "text/plain; charset=utf-8",
                    "会话已过期，请重新扫描电视上的二维码。".toByteArray(Charsets.UTF_8)
                )
                return
            }

            when {
                method == "GET" && path == "/api/state" -> {
                    onPhoneConnected()
                    val state = currentFormProvider()
                    val json = SimpleJson.encodePayload(state)
                    writeResponse(
                        output,
                        200,
                        "OK",
                        "application/json; charset=utf-8",
                        json.toByteArray(Charsets.UTF_8)
                    )
                }

                method == "POST" && path == "/api/update" -> {
                    val contentLength = headers["content-length"]?.toIntOrNull()?.coerceIn(0, 64 * 1024) ?: 0
                    val bodyBytes = readExactBytes(input, contentLength)
                    val bodyText = bodyBytes.toString(Charsets.UTF_8)

                    val parsed = SimpleJson.decodePayload(bodyText)
                    if (parsed == null) {
                        writeResponse(
                            output,
                            400,
                            "Bad Request",
                            "application/json; charset=utf-8",
                            """{"ok":false,"message":"无效的数据格式"}""".toByteArray(Charsets.UTF_8)
                        )
                        return
                    }

                    onPhoneConnected()
                    onPayloadReceived(parsed)

                    val replyMsg = when (parsed.action) {
                        "save" -> "已发送至电视并触发保存连接！"
                        "test" -> "已发送至电视，正在电视端测试连接..."
                        else -> "已实时同步到电视输入框"
                    }
                    val respJson = """{"ok":true,"message":${SimpleJson.quote(replyMsg)}}"""

                    writeResponse(
                        output,
                        200,
                        "OK",
                        "application/json; charset=utf-8",
                        respJson.toByteArray(Charsets.UTF_8)
                    )
                }

                else -> {
                    writeResponse(
                        output,
                        404,
                        "Not Found",
                        "text/plain; charset=utf-8",
                        "Not Found".toByteArray(Charsets.UTF_8)
                    )
                }
            }
        }
    }

    private fun readAsciiLine(input: BufferedInputStream): String? {
        val out = ByteArrayOutputStream()
        var prev = -1
        while (true) {
            val b = input.read()
            if (b == -1) {
                return if (out.size() == 0) null else out.toString("UTF-8")
            }
            if (b == '\n'.code) {
                val bytes = out.toByteArray()
                val len = if (prev == '\r'.code && bytes.isNotEmpty()) bytes.size - 1 else bytes.size
                return String(bytes, 0, len, Charsets.UTF_8)
            }
            out.write(b)
            prev = b
        }
    }

    private fun readExactBytes(input: BufferedInputStream, length: Int): ByteArray {
        if (length <= 0) return ByteArray(0)
        val buffer = ByteArray(length)
        var readTotal = 0
        while (readTotal < length) {
            val n = input.read(buffer, readTotal, length - readTotal)
            if (n <= 0) break
            readTotal += n
        }
        return if (readTotal == length) buffer else buffer.copyOf(readTotal)
    }

    private fun writeResponse(
        output: OutputStream,
        statusCode: Int,
        statusText: String,
        contentType: String,
        body: ByteArray
    ) {
        val header = buildString {
            append("HTTP/1.1 $statusCode $statusText\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${body.size}\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n")
            append("\r\n")
        }
        output.write(header.toByteArray(Charsets.US_ASCII))
        if (body.isNotEmpty()) {
            output.write(body)
        }
        output.flush()
    }

    private fun parseQueryParam(query: String, name: String): String? {
        if (query.isBlank()) return null
        return query.split('&')
            .map { it.split('=', limit = 2) }
            .firstOrNull { it[0] == name }
            ?.getOrNull(1)
    }

    private fun generateToken(): String {
        val bytes = ByteArray(4)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    companion object {
        /**
         * Finds the TV's primary private LAN IPv4 address (preferring 192.168.x.x / 10.x.x.x / 172.16-31.x.x).
         */
        fun findLanIpv4Address(): String? {
            val candidates = mutableListOf<Pair<Int, String>>()
            runCatching {
                val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
                for (iface in interfaces.toList()) {
                    if (!iface.isUp || iface.isLoopback || iface.isVirtual) continue
                    val name = iface.name.lowercase(Locale.US)
                    if (name.startsWith("docker") || name.startsWith("tun") || name.startsWith("rmnet")) continue
                    for (addr in iface.inetAddresses.toList()) {
                        if (addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress) {
                            val ip = addr.hostAddress ?: continue
                            val priority = when {
                                ip.startsWith("192.168.") -> 0
                                ip.startsWith("10.") -> 1
                                addr.isSiteLocalAddress -> 2
                                else -> 3
                            }
                            candidates += priority to ip
                        }
                    }
                }
            }
            return candidates.minByOrNull { it.first }?.second
        }

        private fun buildMobilePageHtml(token: String): String = """
<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="UTF-8" />
<meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no" />
<title>WebFlix TV · 手机扫码输入</title>
<style>
  * { box-sizing: border-box; margin: 0; padding: 0; }
  body {
    font-family: -apple-system, BlinkMacSystemFont, "PingFang SC", "Microsoft YaHei", sans-serif;
    background: #141414;
    color: #fff;
    min-height: 100vh;
    padding: 20px 16px 40px;
  }
  .container { max-width: 480px; margin: 0 auto; }
  .brand {
    display: flex; align-items: baseline; gap: 8px; margin-bottom: 6px;
  }
  .brand h1 { color: #E50914; font-size: 26px; font-weight: 900; letter-spacing: 2px; }
  .brand span { color: #B3B3B3; font-size: 14px; font-weight: 700; }
  .subtitle { color: #9E9E9E; font-size: 13px; margin-bottom: 20px; }
  .card {
    background: #1F1F1F; border: 1px solid #303030; border-radius: 14px; padding: 18px;
  }
  .field { margin-bottom: 14px; }
  label { display: block; font-size: 13px; color: #CCCCCC; margin-bottom: 6px; }
  input[type="text"], input[type="url"], input[type="password"] {
    width: 100%; padding: 12px 14px; font-size: 15px;
    background: #141414; color: #fff; border: 1.5px solid #3A3A3A;
    border-radius: 8px; outline: none; -webkit-appearance: none;
  }
  input:focus { border-color: #E50914; background: #1B1B1B; }
  .quick-row { display: flex; gap: 8px; margin-top: 8px; flex-wrap: wrap; }
  .chip {
    background: #2A2A2A; color: #DDD; border: 1px solid #3E3E3E;
    border-radius: 6px; padding: 5px 10px; font-size: 12px; cursor: pointer;
  }
  .toggle-row {
    display: flex; align-items: center; justify-content: space-between;
    background: #171717; border: 1px solid #2E2E2E; border-radius: 8px;
    padding: 12px 14px; margin: 14px 0;
  }
  .toggle-row span { font-size: 14px; color: #E0E0E0; }
  .toggle-row input { width: 20px; height: 20px; accent-color: #E50914; }
  .btn-group { display: flex; flex-direction: column; gap: 10px; margin-top: 16px; }
  button.primary {
    width: 100%; padding: 14px; border: none; border-radius: 8px;
    background: #E50914; color: #fff; font-size: 16px; font-weight: 700; cursor: pointer;
  }
  button.secondary {
    width: 100%; padding: 12px; border: 1.5px solid #444; border-radius: 8px;
    background: #262626; color: #fff; font-size: 15px; font-weight: 600; cursor: pointer;
  }
  button:active { opacity: 0.85; }
  .status {
    margin-top: 14px; padding: 10px 12px; border-radius: 8px;
    font-size: 13px; text-align: center; display: none;
  }
  .status.ok { display: block; background: rgba(70, 211, 105, 0.14); color: #46D369; border: 1px solid rgba(70, 211, 105, 0.35); }
  .status.err { display: block; background: rgba(229, 9, 20, 0.15); color: #FF6B6B; border: 1px solid rgba(229, 9, 20, 0.4); }
</style>
</head>
<body>
<div class="container">
  <div class="brand"><h1>WEBFLIX</h1><span>TV 手机输入助手</span></div>
  <p class="subtitle">输入内容将实时同步到电视端，填好后可直接保存连接</p>

  <div class="card">
    <div class="field">
      <label for="name">服务器名称</label>
      <input id="name" type="text" placeholder="如：家庭 NAS / Alist" autocomplete="off" />
    </div>

    <div class="field">
      <label for="baseUrl">WebDAV 地址</label>
      <input id="baseUrl" type="url" placeholder="http://192.168.1.10:5244/dav" autocomplete="off" />
      <div class="quick-row">
        <span class="chip" onclick="setPrefix('http://')">http://</span>
        <span class="chip" onclick="setPrefix('https://')">https://</span>
        <span class="chip" onclick="appendSuffix('/dav')">+/dav</span>
        <span class="chip" onclick="appendSuffix(':5244/dav')">+:5244/dav</span>
      </div>
    </div>

    <div class="field">
      <label for="username">用户名（可选）</label>
      <input id="username" type="text" placeholder="留空则匿名访问" autocomplete="off" />
    </div>

    <div class="field">
      <label for="password">密码（可选）</label>
      <input id="password" type="password" placeholder="请输入密码" autocomplete="off" />
    </div>

    <label class="toggle-row">
      <span>允许内网自签名 HTTPS 证书</span>
      <input id="trust" type="checkbox" checked />
    </label>

    <div class="btn-group">
      <button class="primary" onclick="sendToTv('save')">发送到电视并保存连接</button>
      <button class="secondary" onclick="sendToTv('test')">发送到电视并测试连接</button>
      <button class="secondary" onclick="sendToTv('sync')">仅同步到电视输入框</button>
    </div>

    <div id="status" class="status"></div>
  </div>
</div>

<script>
const TOKEN = "$token";
let syncTimer = null;

function setStatus(text, isError) {
  const el = document.getElementById("status");
  el.textContent = text;
  el.className = "status " + (isError ? "err" : "ok");
}

function getPayload(action) {
  return {
    name: document.getElementById("name").value,
    baseUrl: document.getElementById("baseUrl").value,
    username: document.getElementById("username").value,
    password: document.getElementById("password").value,
    trustSelfSignedCert: document.getElementById("trust").checked,
    action: action
  };
}

function setPrefix(prefix) {
  const input = document.getElementById("baseUrl");
  const v = input.value.trim().replace(/^https?:\/\//i, "");
  input.value = prefix + v;
  scheduleAutoSync();
}

function appendSuffix(suffix) {
  const input = document.getElementById("baseUrl");
  if (!input.value.endsWith(suffix)) {
    input.value = input.value.replace(/\/+$/, "") + suffix;
  }
  scheduleAutoSync();
}

async function sendToTv(action) {
  try {
    const res = await fetch("/api/update?t=" + encodeURIComponent(TOKEN), {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(getPayload(action))
    });
    const data = await res.json();
    if (data.ok) {
      setStatus(data.message || "已同步到电视", false);
    } else {
      setStatus(data.message || "同步失败", true);
    }
  } catch (e) {
    setStatus("连接电视失败，请检查是否在同一局域网或电视弹窗是否已关闭", true);
  }
}

function scheduleAutoSync() {
  clearTimeout(syncTimer);
  syncTimer = setTimeout(() => sendToTv("sync"), 350);
}

async function loadInitialState() {
  try {
    const res = await fetch("/api/state?t=" + encodeURIComponent(TOKEN));
    if (!res.ok) return;
    const data = await res.json();
    document.getElementById("name").value = data.name || "";
    document.getElementById("baseUrl").value = data.baseUrl || "http://";
    document.getElementById("username").value = data.username || "";
    document.getElementById("password").value = data.password || "";
    document.getElementById("trust").checked = data.trustSelfSignedCert !== false;
    setStatus("已连接到电视，输入将实时同步", false);
  } catch (e) {
    setStatus("无法读取电视端状态", true);
  }
}

["name", "baseUrl", "username", "password"].forEach(id => {
  document.getElementById(id).addEventListener("input", scheduleAutoSync);
});
document.getElementById("trust").addEventListener("change", scheduleAutoSync);
loadInitialState();
</script>
</body>
</html>
        """.trimIndent()
    }
}

/**
 * Zero-dependency flat JSON codec for [LanFormPayload] so both Android runtime and pure JVM
 * unit tests work identically without Android stub org.json limitations.
 */
internal object SimpleJson {

    fun quote(value: String): String {
        val sb = StringBuilder(value.length + 2)
        sb.append('"')
        for (ch in value) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> {
                    if (ch.code < 0x20) {
                        sb.append(String.format(Locale.US, "\\u%04x", ch.code))
                    } else {
                        sb.append(ch)
                    }
                }
            }
        }
        sb.append('"')
        return sb.toString()
    }

    fun encodePayload(payload: LanFormPayload): String {
        return buildString {
            append('{')
            append("\"name\":").append(quote(payload.name)).append(',')
            append("\"baseUrl\":").append(quote(payload.baseUrl)).append(',')
            append("\"username\":").append(quote(payload.username)).append(',')
            append("\"password\":").append(quote(payload.password)).append(',')
            append("\"trustSelfSignedCert\":").append(payload.trustSelfSignedCert)
            append('}')
        }
    }

    fun decodePayload(json: String): LanFormPayload? {
        val map = parseFlatObject(json) ?: return null
        return LanFormPayload(
            name = (map["name"] as? String).orEmpty(),
            baseUrl = (map["baseUrl"] as? String).orEmpty(),
            username = (map["username"] as? String).orEmpty(),
            password = (map["password"] as? String).orEmpty(),
            trustSelfSignedCert = (map["trustSelfSignedCert"] as? Boolean) ?: true,
            action = (map["action"] as? String) ?: "sync"
        )
    }

    private fun parseFlatObject(input: String): Map<String, Any?>? {
        val s = input.trim()
        if (!s.startsWith("{") || !s.endsWith("}")) return null
        val result = mutableMapOf<String, Any?>()
        var idx = 1
        val end = s.length - 1

        fun skipWs() {
            while (idx < end && s[idx].isWhitespace()) idx++
        }

        fun readString(): String? {
            if (idx >= end || s[idx] != '"') return null
            idx++
            val sb = StringBuilder()
            while (idx < end) {
                val c = s[idx++]
                when {
                    c == '"' -> return sb.toString()
                    c == '\\' && idx < end -> {
                        when (val esc = s[idx++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (idx + 4 <= end) {
                                    val hex = s.substring(idx, idx + 4)
                                    hex.toIntOrNull(16)?.let { sb.append(it.toChar()) }
                                    idx += 4
                                }
                            }
                            else -> sb.append(esc)
                        }
                    }
                    else -> sb.append(c)
                }
            }
            return null
        }

        while (idx < end) {
            skipWs()
            if (idx >= end) break
            val key = readString() ?: return null
            skipWs()
            if (idx >= end || s[idx] != ':') return null
            idx++
            skipWs()
            if (idx >= end) return null

            val value: Any? = when (s[idx]) {
                '"' -> readString() ?: return null
                't' -> {
                    if (s.startsWith("true", idx)) {
                        idx += 4
                        true
                    } else return null
                }
                'f' -> {
                    if (s.startsWith("false", idx)) {
                        idx += 5
                        false
                    } else return null
                }
                'n' -> {
                    if (s.startsWith("null", idx)) {
                        idx += 4
                        null
                    } else return null
                }
                else -> {
                    val start = idx
                    while (idx < end && s[idx] != ',' && !s[idx].isWhitespace()) idx++
                    s.substring(start, idx)
                }
            }
            result[key] = value
            skipWs()
            if (idx < end && s[idx] == ',') idx++
        }
        return result
    }
}
