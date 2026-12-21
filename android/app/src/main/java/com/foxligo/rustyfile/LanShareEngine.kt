package com.foxligo.rustyfile

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

data class DiscoveredPeer(
    val id: String,
    val name: String,
    val os: String,
    val ip: String,
    val port: Int,
    val lastSeenMs: Long
)

data class PendingRequest(
    val deviceId: String,
    val deviceName: String,
    val ip: String
)

data class RemoteEntry(
    val name: String,
    val isDir: Boolean,
    val size: Long
)

data class TransferStats(
    val fileName: String,
    val bytesDone: Long,
    val totalBytes: Long,
    val mbPerSec: Double
)

enum class ApprovalStatus { PENDING, APPROVED, REJECTED }

object LanShareEngine {
    const val DISCOVERY_PORT = 45454
    private const val MAX_PIN_ATTEMPTS = 5
    private const val LOCKOUT_MS = 60_000L

    // High-throughput LAN buffers: 1 MiB I/O chunks + 4 MiB TCP socket window for 5/6/7 GHz WiFi.
    private const val IO_CHUNK_BYTES = 1024 * 1024
    private const val SOCKET_BUF_BYTES = 4 * 1024 * 1024

    val myDeviceId: String = UUID.randomUUID().toString().replace("-", "").take(16)
    val myDeviceName: String = "${Build.MANUFACTURER} ${Build.MODEL}".trim()

    private val random = SecureRandom()

    @Volatile var isSharing: Boolean = false
        private set
    @Volatile var serverPort: Int = 0
        private set
    @Volatile var currentPin: String = ""
        private set
    @Volatile var sharedRoot: File? = null
        private set
    @Volatile var activeTransfer: TransferStats? = null
        private set

    private var serverSocket: ServerSocket? = null
    private var discoveryStarted = false
    private var wifiLock: WifiManager.WifiLock? = null
    private var appContext: Context? = null

    val peers = ConcurrentHashMap<String, DiscoveredPeer>()
    val pending = ConcurrentHashMap<String, PendingRequest>()
    private val approvals = ConcurrentHashMap<String, Pair<ApprovalStatus, String?>>()
    private val tokens = ConcurrentHashMap<String, String>()
    private val failedAttempts = ConcurrentHashMap<String, Pair<Int, Long>>()

    @Volatile var onStateChanged: (() -> Unit)? = null

    fun init(ctx: Context) {
        appContext = ctx.applicationContext
        startDiscovery()
    }

    private fun acquireHighPerfWifiLock() {
        val ctx = appContext ?: return
        try {
            if (wifiLock?.isHeld == true) return
            val wm = ctx.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return
            @Suppress("DEPRECATION")
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            wifiLock = wm.createWifiLock(mode, "FoxyFile:HighSpeedLAN").apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (_: Exception) {}
    }

    private fun releaseWifiLock() {
        try {
            if (wifiLock?.isHeld == true) wifiLock?.release()
        } catch (_: Exception) {}
    }

    fun isPrivateLan(addr: InetAddress): Boolean {
        if (addr.isLoopbackAddress || addr.isSiteLocalAddress || addr.isLinkLocalAddress) return true
        val b = addr.address
        if (b.size == 4) {
            val b0 = b[0].toInt() and 0xFF
            val b1 = b[1].toInt() and 0xFF
            if (b0 == 10) return true
            if (b0 == 172 && b1 in 16..31) return true
            if (b0 == 192 && b1 == 168) return true
            if (b0 == 127) return true
        }
        return false
    }

    fun getLocalLanIp(): String {
        return try {
            val ifaces = NetworkInterface.getNetworkInterfaces()
            while (ifaces.hasMoreElements()) {
                val iface = ifaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress && isPrivateLan(addr)) {
                        return addr.hostAddress ?: "127.0.0.1"
                    }
                }
            }
            "127.0.0.1"
        } catch (_: Exception) {
            "127.0.0.1"
        }
    }

    fun startDiscovery() {
        if (discoveryStarted) return
        discoveryStarted = true
        thread(isDaemon = true, name = "foxy-android-discovery") {
            var sock: DatagramSocket? = null
            try {
                sock = DatagramSocket(DISCOVERY_PORT).apply {
                    broadcast = true
                    soTimeout = 1000
                }
                val buf = ByteArray(2048)
                var lastBcast = 0L
                while (true) {
                    try {
                        val pkt = DatagramPacket(buf, buf.size)
                        sock.receive(pkt)
                        if (isPrivateLan(pkt.address)) {
                            val json = JSONObject(String(pkt.data, 0, pkt.length, Charsets.UTF_8))
                            if (json.optInt("v") == 1) {
                                val id = json.optString("id")
                                if (id.isNotEmpty() && id != myDeviceId) {
                                    if (json.optBoolean("sharing")) {
                                        peers[id] = DiscoveredPeer(
                                            id = id,
                                            name = json.optString("name", "Device"),
                                            os = json.optString("os", "unknown"),
                                            ip = pkt.address.hostAddress ?: "",
                                            port = json.optInt("port", 0),
                                            lastSeenMs = System.currentTimeMillis()
                                        )
                                    } else {
                                        peers.remove(id)
                                    }
                                    onStateChanged?.invoke()
                                }
                            }
                        }
                    } catch (_: Exception) {}

                    val now = System.currentTimeMillis()
                    val removed = peers.entries.removeIf { now - it.value.lastSeenMs > 10_000L }
                    if (removed) onStateChanged?.invoke()

                    if (isSharing && now - lastBcast >= 2000L) {
                        lastBcast = now
                        val msg = JSONObject().apply {
                            put("v", 1)
                            put("id", myDeviceId)
                            put("name", myDeviceName)
                            put("os", "android")
                            put("port", serverPort)
                            put("sharing", true)
                        }.toString().toByteArray(Charsets.UTF_8)
                        val bcast = DatagramPacket(msg, msg.size, InetAddress.getByName("255.255.255.255"), DISCOVERY_PORT)
                        try { sock.send(bcast) } catch (_: Exception) {}
                    }
                }
            } catch (_: Exception) {
            } finally {
                try { sock?.close() } catch (_: Exception) {}
            }
        }
    }

    fun startSharing(root: File) {
        stopSharing()
        startDiscovery()
        acquireHighPerfWifiLock()
        sharedRoot = root
        currentPin = String.format("%06d", random.nextInt(1_000_000))
        val ss = ServerSocket(0).apply {
            receiveBufferSize = SOCKET_BUF_BYTES
        }
        serverSocket = ss
        serverPort = ss.localPort
        isSharing = true
        onStateChanged?.invoke()

        thread(isDaemon = true, name = "foxy-android-http") {
            while (isSharing) {
                try {
                    val client = ss.accept()
                    val addr = client.inetAddress
                    if (addr == null || !isPrivateLan(addr)) {
                        client.close()
                        continue
                    }
                    client.tcpNoDelay = true
                    client.sendBufferSize = SOCKET_BUF_BYTES
                    client.receiveBufferSize = SOCKET_BUF_BYTES
                    thread(isDaemon = true) { handleClient(client) }
                } catch (_: Exception) {
                    if (!isSharing) break
                }
            }
        }
    }

    fun stopSharing() {
        isSharing = false
        serverPort = 0
        currentPin = ""
        pending.clear()
        approvals.clear()
        tokens.clear()
        releaseWifiLock()
        try { serverSocket?.close() } catch (_: Exception) {}
        serverSocket = null
        onStateChanged?.invoke()
    }

    fun approveDevice(deviceId: String) {
        val token = UUID.randomUUID().toString().replace("-", "") + UUID.randomUUID().toString().replace("-", "")
        tokens[token] = deviceId
        approvals[deviceId] = ApprovalStatus.APPROVED to token
        pending.remove(deviceId)
        onStateChanged?.invoke()
    }

    fun rejectDevice(deviceId: String) {
        approvals[deviceId] = ApprovalStatus.REJECTED to null
        pending.remove(deviceId)
        onStateChanged?.invoke()
    }

    private fun safeResolve(rel: String): File? {
        val root = sharedRoot ?: return null
        if (rel.contains('\u0000')) return null
        val clean = rel.trimStart('/', '\\')
        val candidate = if (clean.isEmpty()) root else File(root, clean)
        val canonRoot = root.canonicalFile
        val canonTarget = candidate.canonicalFile
        val rootPath = canonRoot.path
        val targetPath = canonTarget.path
        if (targetPath != rootPath && !targetPath.startsWith(rootPath + File.separator)) {
            return null
        }
        return canonTarget
    }

    private fun handleClient(socket: Socket) {
        socket.use { s ->
            s.soTimeout = 30_000
            val input = BufferedInputStream(s.getInputStream(), IO_CHUNK_BYTES)
            val output = BufferedOutputStream(s.getOutputStream(), IO_CHUNK_BYTES)
            val reader = BufferedReader(InputStreamReader(input, Charsets.UTF_8))
            val reqLine = reader.readLine() ?: return
            val parts = reqLine.trim().split(" ")
            if (parts.size < 2) return
            val method = parts[0]
            val rawTarget = parts[1]
            val qIdx = rawTarget.indexOf('?')
            val path = if (qIdx >= 0) rawTarget.substring(0, qIdx) else rawTarget
            val query = if (qIdx >= 0) rawTarget.substring(qIdx + 1) else ""

            val headers = HashMap<String, String>()
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon > 0) {
                    headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
                }
            }

            val ip = s.inetAddress?.hostAddress ?: ""
            val contentLen = headers["content-length"]?.toLongOrNull() ?: 0L

            when {
                method == "POST" && path == "/api/pair" -> {
                    if (contentLen > 65536) return writeJson(output, 413, """{"error":"too large"}""")
                    val buf = CharArray(contentLen.toInt())
                    var read = 0
                    while (read < buf.size) {
                        val r = reader.read(buf, read, buf.size - read)
                        if (r < 0) break
                        read += r
                    }
                    val json = try { JSONObject(String(buf, 0, read)) } catch (_: Exception) {
                        return writeJson(output, 400, """{"error":"invalid json"}""")
                    }
                    val fail = failedAttempts[ip]
                    if (fail != null && fail.first >= MAX_PIN_ATTEMPTS && System.currentTimeMillis() - fail.second < LOCKOUT_MS) {
                        return writeJson(output, 429, """{"error":"too many wrong PIN attempts, wait 60s"}""")
                    }
                    val pin = json.optString("pin").trim()
                    if (pin != currentPin) {
                        val nextCount = (fail?.first ?: 0) + 1
                        failedAttempts[ip] = nextCount to System.currentTimeMillis()
                        return writeJson(output, 403, """{"error":"wrong PIN"}""")
                    }
                    failedAttempts.remove(ip)
                    val devId = json.optString("device_id")
                    val devName = json.optString("device_name", "Device")
                    pending[devId] = PendingRequest(devId, devName, ip)
                    approvals[devId] = ApprovalStatus.PENDING to null
                    onStateChanged?.invoke()
                    writeJson(output, 200, """{"status":"pending"}""")
                }
                method == "GET" && path == "/api/poll" -> {
                    val devId = queryParam(query, "device_id")
                    val st = approvals[devId]
                    when (st?.first) {
                        ApprovalStatus.PENDING -> writeJson(output, 200, """{"status":"pending"}""")
                        ApprovalStatus.APPROVED -> writeJson(output, 200, JSONObject().apply {
                            put("status", "approved")
                            put("token", st.second)
                        }.toString())
                        else -> writeJson(output, 200, """{"status":"rejected"}""")
                    }
                }
                method == "GET" && path == "/api/list" -> {
                    if (!isAuthorized(headers)) return writeJson(output, 401, """{"error":"unauthorized"}""")
                    val rel = queryParam(query, "path")
                    val dir = safeResolve(rel) ?: return writeJson(output, 403, """{"error":"invalid path"}""")
                    if (!dir.isDirectory) return writeJson(output, 404, """{"error":"not a directory"}""")
                    val arr = JSONArray()
                    val children = dir.listFiles()?.sortedWith(compareByDescending<File> { it.isDirectory }.thenBy { it.name.lowercase() }) ?: emptyList()
                    for (f in children) {
                        arr.put(JSONObject().apply {
                            put("name", f.name)
                            put("is_dir", f.isDirectory)
                            put("size", if (f.isDirectory) 0L else f.length())
                        })
                    }
                    writeJson(output, 200, JSONObject().apply {
                        put("path", rel)
                        put("entries", arr)
                    }.toString())
                }
                method == "GET" && path == "/api/download" -> {
                    if (!isAuthorized(headers)) return writeJson(output, 401, """{"error":"unauthorized"}""")
                    val rel = queryParam(query, "path")
                    val file = safeResolve(rel) ?: return writeJson(output, 403, """{"error":"invalid path"}""")
                    if (!file.isFile) return writeJson(output, 404, """{"error":"not found"}""")
                    val head = "HTTP/1.1 200 OK\r\nContent-Type: application/octet-stream\r\nContent-Length: ${file.length()}\r\nConnection: close\r\n\r\n"
                    output.write(head.toByteArray(Charsets.UTF_8))
                    FileInputStream(file).use { fis ->
                        val b = ByteArray(IO_CHUNK_BYTES)
                        while (true) {
                            val n = fis.read(b)
                            if (n <= 0) break
                            output.write(b, 0, n)
                        }
                    }
                    output.flush()
                }
                method == "POST" && path == "/api/upload" -> {
                    if (!isAuthorized(headers)) return writeJson(output, 401, """{"error":"unauthorized"}""")
                    val dirRel = queryParam(query, "path")
                    val name = queryParam(query, "name")
                    if (name.isEmpty() || name.contains('/') || name.contains('\\') || name == "." || name == "..") {
                        return writeJson(output, 400, """{"error":"invalid filename"}""")
                    }
                    val dir = safeResolve(dirRel) ?: return writeJson(output, 403, """{"error":"invalid folder"}""")
                    val dest = File(dir, name)
                    BufferedOutputStream(FileOutputStream(dest), IO_CHUNK_BYTES).use { fos ->
                        val b = ByteArray(IO_CHUNK_BYTES)
                        var remaining = contentLen
                        while (remaining > 0) {
                            val toRead = minOf(b.size.toLong(), remaining).toInt()
                            val n = input.read(b, 0, toRead)
                            if (n <= 0) break
                            fos.write(b, 0, n)
                            remaining -= n
                        }
                        fos.flush()
                    }
                    writeJson(output, 200, """{"status":"uploaded"}""")
                }
                else -> writeJson(output, 404, """{"error":"not found"}""")
            }
        }
    }

    private fun isAuthorized(headers: Map<String, String>): Boolean {
        val auth = headers["authorization"] ?: return false
        if (!auth.startsWith("Bearer ")) return false
        val tok = auth.removePrefix("Bearer ").trim()
        return tokens.containsKey(tok)
    }

    private fun writeJson(out: BufferedOutputStream, code: Int, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.1 $code OK\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        out.write(head.toByteArray(Charsets.UTF_8))
        out.write(bytes)
        out.flush()
    }

    private fun queryParam(query: String, key: String): String {
        for (pair in query.split('&')) {
            val eq = pair.indexOf('=')
            if (eq > 0 && pair.substring(0, eq) == key) {
                return URLDecoder.decode(pair.substring(eq + 1), "UTF-8")
            }
        }
        return ""
    }

    // --- Client calls with High-Perf WiFiLock & 1 MiB streaming + live MB/s reporting ---

    fun pairWithPeer(ip: String, port: Int, pin: String): Result<String> {
        val addr = InetAddress.getByName(ip)
        if (!isPrivateLan(addr)) return Result.failure(Exception("Blocked: non-LAN IP"))
        val conn = (URL("http://$ip:$port/api/pair").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 5000
            readTimeout = 5000
            setRequestProperty("Content-Type", "application/json")
        }
        val payload = JSONObject().apply {
            put("device_id", myDeviceId)
            put("device_name", myDeviceName)
            put("pin", pin)
        }.toString().toByteArray(Charsets.UTF_8)
        conn.outputStream.use { it.write(payload) }
        val code = conn.responseCode
        val text = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.readText() ?: ""
        return if (code == 200) Result.success("pending") else Result.failure(Exception("PIN rejected ($code): $text"))
    }

    fun pollApproval(ip: String, port: Int): Pair<String, String?> {
        val addr = InetAddress.getByName(ip)
        if (!isPrivateLan(addr)) return "rejected" to null
        val conn = (URL("http://$ip:$port/api/poll?device_id=$myDeviceId").openConnection() as HttpURLConnection).apply {
            connectTimeout = 5000
            readTimeout = 5000
        }
        val text = conn.inputStream.bufferedReader().readText()
        val json = JSONObject(text)
        return json.optString("status") to json.optString("token").takeIf { it.isNotEmpty() }
    }

    fun listRemote(ip: String, port: Int, token: String, relPath: String): List<RemoteEntry> {
        val addr = InetAddress.getByName(ip)
        require(isPrivateLan(addr)) { "Non-LAN IP blocked" }
        val enc = URLEncoder.encode(relPath, "UTF-8")
        val conn = (URL("http://$ip:$port/api/list?path=$enc").openConnection() as HttpURLConnection).apply {
            setRequestProperty("Authorization", "Bearer $token")
            connectTimeout = 5000
            readTimeout = 10000
        }
        val json = JSONObject(conn.inputStream.bufferedReader().readText())
        val arr = json.getJSONArray("entries")
        return List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            RemoteEntry(o.getString("name"), o.getBoolean("is_dir"), o.getLong("size"))
        }
    }

    fun downloadRemoteFile(ip: String, port: Int, token: String, relPath: String, destFile: File): Double {
        val addr = InetAddress.getByName(ip)
        require(isPrivateLan(addr)) { "Non-LAN IP blocked" }
        acquireHighPerfWifiLock()
        try {
            val enc = URLEncoder.encode(relPath, "UTF-8")
            val conn = (URL("http://$ip:$port/api/download?path=$enc").openConnection() as HttpURLConnection).apply {
                setRequestProperty("Authorization", "Bearer $token")
                connectTimeout = 5000
                readTimeout = 60000
            }
            val total = conn.contentLengthLong.coerceAtLeast(0L)
            val started = System.nanoTime()
            var done = 0L
            var lastUi = started
            BufferedInputStream(conn.inputStream, IO_CHUNK_BYTES).use { ins ->
                BufferedOutputStream(FileOutputStream(destFile), IO_CHUNK_BYTES).use { fos ->
                    val buf = ByteArray(IO_CHUNK_BYTES)
                    while (true) {
                        val n = ins.read(buf)
                        if (n <= 0) break
                        fos.write(buf, 0, n)
                        done += n
                        val now = System.nanoTime()
                        if (now - lastUi > 150_000_000L) {
                            lastUi = now
                            val secs = ((now - started) / 1e9).coerceAtLeast(0.01)
                            activeTransfer = TransferStats(destFile.name, done, total, (done / (1024.0 * 1024.0)) / secs)
                            onStateChanged?.invoke()
                        }
                    }
                    fos.flush()
                }
            }
            val secs = ((System.nanoTime() - started) / 1e9).coerceAtLeast(0.01)
            return (done / (1024.0 * 1024.0)) / secs
        } finally {
            activeTransfer = null
            if (!isSharing) releaseWifiLock()
            onStateChanged?.invoke()
        }
    }

    fun uploadFileToRemote(ip: String, port: Int, token: String, remoteDir: String, localFile: File): Double {
        val addr = InetAddress.getByName(ip)
        require(isPrivateLan(addr)) { "Non-LAN IP blocked" }
        acquireHighPerfWifiLock()
        try {
            val encDir = URLEncoder.encode(remoteDir, "UTF-8")
            val encName = URLEncoder.encode(localFile.name, "UTF-8")
            val total = localFile.length()
            val conn = (URL("http://$ip:$port/api/upload?path=$encDir&name=$encName").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setFixedLengthStreamingMode(total)
                setRequestProperty("Authorization", "Bearer $token")
                connectTimeout = 5000
                readTimeout = 60000
            }
            val started = System.nanoTime()
            var done = 0L
            var lastUi = started
            BufferedOutputStream(conn.outputStream, IO_CHUNK_BYTES).use { os ->
                BufferedInputStream(FileInputStream(localFile), IO_CHUNK_BYTES).use { fis ->
                    val buf = ByteArray(IO_CHUNK_BYTES)
                    while (true) {
                        val n = fis.read(buf)
                        if (n <= 0) break
                        os.write(buf, 0, n)
                        done += n
                        val now = System.nanoTime()
                        if (now - lastUi > 150_000_000L) {
                            lastUi = now
                            val secs = ((now - started) / 1e9).coerceAtLeast(0.01)
                            activeTransfer = TransferStats(localFile.name, done, total, (done / (1024.0 * 1024.0)) / secs)
                            onStateChanged?.invoke()
                        }
                    }
                    os.flush()
                }
            }
            if (conn.responseCode !in 200..299) {
                throw Exception("Upload failed: HTTP ${conn.responseCode}")
            }
            val secs = ((System.nanoTime() - started) / 1e9).coerceAtLeast(0.01)
            return (done / (1024.0 * 1024.0)) / secs
        } finally {
            activeTransfer = null
            if (!isSharing) releaseWifiLock()
            onStateChanged?.invoke()
        }
    }
}
