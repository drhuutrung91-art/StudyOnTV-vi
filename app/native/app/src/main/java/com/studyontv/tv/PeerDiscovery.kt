package com.studyontv.tv

import android.content.Context
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.util.Locale

/**
 * Tự động phát hiện nhiều thiết bị trong mạng LAN (ST-611 / GitHub #171).
 *
 * 100% không phụ thuộc thư viện bên thứ ba, chỉ dùng `DatagramSocket` của thư viện chuẩn Java để phát broadcast thăm dò nhẹ qua cổng UDP 18099 trong mạng LAN,
 * tuyệt đối không truy cập mạng ngoài, phiên bản riêng tư chỉ cục bộ EU (`-PlocalOnly=true`) cũng hoạt động bình thường.
 */
object PeerDiscovery {
    const val DISCOVERY_PORT = 18099
    const val MAGIC_DISCOVER = "SOTV_DISCOVER_V1"
    const val MAGIC_PEER = "SOTV_PEER_V1"
    const val MAX_PACKET_BYTES = 512
    const val DEFAULT_PEER_TTL_MS = 90_000L
    const val DEFAULT_HTTP_PORT = 8099

    data class ParsedLanHost(val ip: String, val port: Int, val scheme: String = "http") {
        val host: String
            get() {
                val hp = PeerHostParser.formatHostPort(ip, port, scheme)
                return if (scheme == "https") "https://$hp" else hp
            }
        val baseUrl: String get() = "$scheme://${PeerHostParser.formatHostPort(ip, port, scheme)}"
    }

    data class PeerInfo(
        val id: String,
        val name: String,
        val ip: String,
        val port: Int,
        val version: String,
        val isTv: Boolean,
        val questions: Int,
        val lastSeenAt: Long,
        val scheme: String = "http"
    ) {
        val host: String
            get() {
                val hp = PeerHostParser.formatHostPort(ip, port, scheme)
                return if (scheme == "https") "https://$hp" else hp
            }

        fun toJson(nowMs: Long = System.currentTimeMillis(), ttlMs: Long = DEFAULT_PEER_TTL_MS): JSONObject =
            JSONObject()
                .put("id", id)
                .put("name", name)
                .put("ip", ip)
                .put("port", port)
                .put("scheme", scheme)
                .put("host", host)
                .put("version", version)
                .put("isTv", isTv)
                .put("questions", questions)
                .put("lastSeenAt", lastSeenAt)
                .put("online", nowMs - lastSeenAt <= ttlMs)
    }

    /**
     * Bảng phát hiện thiết bị mạng LAN an toàn đa luồng: khử trùng theo `id` thiết bị, tự động lọc máy cục bộ, dọn các mục ngoại tuyến quá hạn theo TTL.
     */
    internal class PeerRegistry(
        private val ttlMs: Long = DEFAULT_PEER_TTL_MS
    ) {
        private val peers = LinkedHashMap<String, PeerInfo>()

        @Synchronized
        fun record(
            peer: PeerInfo,
            selfId: String?,
            selfIp: String?,
            selfPort: Int,
            nowMs: Long = System.currentTimeMillis()
        ): Boolean {
            if (!isPrivateLanIp(peer.ip) || peer.port !in 1024..65535) return false
            if (!selfId.isNullOrBlank() && peer.id == selfId) return false
            if (!selfIp.isNullOrBlank() && peer.ip == selfIp && peer.port == selfPort) return false
            peers.entries.removeAll { it.value.ip == peer.ip && it.value.port == peer.port && it.key != peer.id }
            peers[peer.id] = peer
            pruneLocked(nowMs)
            return true
        }

        @Synchronized
        fun list(nowMs: Long = System.currentTimeMillis()): List<PeerInfo> {
            pruneLocked(nowMs)
            return peers.values.sortedWith(
                compareBy<PeerInfo> { it.name.lowercase(Locale.ROOT) }.thenBy { it.host }
            )
        }

        @Synchronized
        fun prune(nowMs: Long = System.currentTimeMillis()) {
            pruneLocked(nowMs)
        }

        @Synchronized
        fun clear() {
            peers.clear()
        }

        private fun pruneLocked(nowMs: Long) {
            peers.entries.removeAll { nowMs - it.value.lastSeenAt > ttlMs }
        }
    }

    /**
     * Kiểm tra nghiêm ngặt xem có phải chuỗi IPv4 mạng LAN riêng RFC1918 hay không (không phân giải DNS, chống SSRF).
     * Chỉ cho phép `10.0.0.0/8`, `172.16.0.0/12`, `192.168.0.0/16`;
     * từ chối dứt khoát IP công cộng, `127.x` (loopback), `169.254.x` (link-local/cloud metadata), dạng bát phân có số 0 đứng đầu giả mạo và ký tự không hợp lệ.
     */
    fun isPrivateLanIp(ip: String): Boolean {
        if (ip.isEmpty() || ip.length > 15) return false
        val parts = ip.split('.')
        if (parts.size != 4) return false
        val octets = IntArray(4)
        for (i in 0..3) {
            val p = parts[i]
            if (p.isEmpty() || p.length > 3) return false
            if (p.length > 1 && p[0] == '0') return false
            if (p.any { it !in '0'..'9' }) return false
            val v = p.toIntOrNull() ?: return false
            if (v !in 0..255) return false
            octets[i] = v
        }
        val a = octets[0]
        val b = octets[1]
        return a == 10 ||
            (a == 172 && b in 16..31) ||
            (a == 192 && b == 168)
    }

    /**
     * Phân tích và kiểm tra `ip` hoặc `ip:port` là địa chỉ đích mạng LAN riêng hợp lệ.
     * Cổng phải nằm trong `1024..65535`, từ chối scheme, đường dẫn, thông tin người dùng, khoảng trắng hoặc bất kỳ ký tự không hợp lệ nào.
     */
    fun parsePrivateLanHost(hostOrIp: String, defaultPort: Int = DEFAULT_HTTP_PORT): ParsedLanHost? {
        if (defaultPort !in 1024..65535) return null
        val trimmed = hostOrIp.trim()
        if (trimmed.isEmpty() || trimmed.length > 21) return null
        for (ch in trimmed) {
            if (ch !in '0'..'9' && ch != '.' && ch != ':') return null
        }
        val colonIdx = trimmed.indexOf(':')
        if (colonIdx < 0) {
            return if (isPrivateLanIp(trimmed)) ParsedLanHost(trimmed, defaultPort) else null
        }
        if (trimmed.indexOf(':', colonIdx + 1) >= 0) return null
        val ipPart = trimmed.substring(0, colonIdx)
        val portPart = trimmed.substring(colonIdx + 1)
        if (!isPrivateLanIp(ipPart)) return null
        if (portPart.isEmpty() || portPart.length > 5 || portPart[0] == '0') return null
        val port = portPart.toIntOrNull() ?: return null
        if (port !in 1024..65535) return null
        return ParsedLanHost(ipPart, port)
    }

    /**
     * Đầu vào bảo vệ SSRF bằng hàm thuần túy: chỉ cho phép IPv4 mạng LAN riêng RFC1918 và cổng `1024..65535`.
     */
    fun isPrivateLanHost(hostOrIp: String): Boolean = parsePrivateLanHost(hostOrIp) != null

    /** Đầu vào thêm thủ công nhiều thiết bị: bản tiêu chuẩn hỗ trợ mọi dải mạng/tên miền (gồm Tailscale/HTTPS), bản riêng tư chỉ cục bộ EU chỉ cho phép mạng LAN riêng. */
    fun parseManualPeerHost(
        rawInput: String,
        defaultPort: Int = DEFAULT_HTTP_PORT,
        localOnly: Boolean = LocalOnlyGuard.enabled
    ): ParsedLanHost? = PeerHostParser.parseManualPeerHost(rawInput, defaultPort, localOnly)

    internal fun encodeDiscoverPacket(): ByteArray =
        JSONObject().put("magic", MAGIC_DISCOVER).toString().toByteArray(Charsets.UTF_8)

    internal fun encodePeerPacket(
        id: String,
        name: String,
        port: Int,
        version: String,
        isTv: Boolean,
        questions: Int
    ): ByteArray {
        val safeId = id.trim().take(32)
        val safeName = name.trim().ifEmpty { "StudyOnTV" }.take(32)
        val safeVersion = version.trim().take(24)
        val safePort = port.coerceIn(1024, 65535)
        val safeQuestions = questions.coerceAtLeast(0)
        var bytes = JSONObject()
            .put("magic", MAGIC_PEER)
            .put("id", safeId)
            .put("name", safeName)
            .put("port", safePort)
            .put("version", safeVersion)
            .put("isTv", isTv)
            .put("questions", safeQuestions)
            .toString()
            .toByteArray(Charsets.UTF_8)
        if (bytes.size > MAX_PACKET_BYTES) {
            bytes = JSONObject()
                .put("magic", MAGIC_PEER)
                .put("id", safeId.take(16))
                .put("name", safeName.take(16))
                .put("port", safePort)
                .put("version", safeVersion.take(16))
                .put("isTv", isTv)
                .put("questions", safeQuestions)
                .toString()
                .toByteArray(Charsets.UTF_8)
        }
        return bytes
    }

    internal fun isDiscoverPacket(bytes: ByteArray, length: Int = bytes.size): Boolean {
        if (length !in 1..MAX_PACKET_BYTES || length > bytes.size) return false
        return try {
            JSONObject(String(bytes, 0, length, Charsets.UTF_8)).optString("magic") == MAGIC_DISCOVER
        } catch (_: Exception) {
            false
        }
    }

    internal fun parsePeerPacket(
        bytes: ByteArray,
        length: Int,
        senderIp: String,
        nowMs: Long = System.currentTimeMillis()
    ): PeerInfo? {
        if (length !in 1..MAX_PACKET_BYTES || length > bytes.size) return null
        if (!isPrivateLanIp(senderIp)) return null
        return try {
            val obj = JSONObject(String(bytes, 0, length, Charsets.UTF_8))
            if (obj.optString("magic") != MAGIC_PEER) return null
            val port = obj.optInt("port", -1)
            if (port !in 1024..65535) return null
            val id = obj.optString("id").trim().take(32).ifEmpty { "$senderIp:$port" }
            val name = obj.optString("name").trim().take(32).ifEmpty { senderIp }
            val version = obj.optString("version").trim().take(24)
            val isTv = obj.optBoolean("isTv", true)
            val questions = obj.optInt("questions", 0).coerceAtLeast(0)
            PeerInfo(
                id = id,
                name = name,
                ip = senderIp,
                port = port,
                version = version,
                isTv = isTv,
                questions = questions,
                lastSeenAt = nowMs
            )
        } catch (_: Exception) {
            null
        }
    }

    private val registry = PeerRegistry()
    private val lock = Any()
    @Volatile private var running = false
    @Volatile private var appContext: Context? = null
    @Volatile private var localStore: LocalStore? = null
    @Volatile private var portProvider: (() -> Int)? = null
    @Volatile private var ipProvider: (() -> String?)? = null
    private var socket: DatagramSocket? = null
    private var listenerThread: Thread? = null

    fun start(context: Context, store: LocalStore) {
        start(context, store, portProvider = { Prefs.localPort(context.applicationContext) }, ipProvider = null)
    }

    fun start(
        context: Context,
        store: LocalStore,
        portProvider: (() -> Int)? = null,
        ipProvider: (() -> String?)? = null
    ) {
        synchronized(lock) {
            appContext = context.applicationContext
            localStore = store
            if (portProvider != null) this.portProvider = portProvider
            if (ipProvider != null) this.ipProvider = ipProvider
            if (running) return

            val sock = try {
                DatagramSocket(null).apply {
                    reuseAddress = true
                    broadcast = true
                    soTimeout = 2000
                    bind(InetSocketAddress(DISCOVERY_PORT))
                }
            } catch (e: Exception) {
                Diag.warn("PeerDiscovery", "UDP $DISCOVERY_PORT bind failed, degraded mode: ${e.message}")
                null
            }

            socket = sock
            if (sock == null) return
            running = true
            listenerThread = Thread({ listenLoop(sock) }, "sotv-peer-discovery").apply {
                isDaemon = true
                start()
            }
            // Sau khi khởi động, phát broadcast bất đồng bộ một lần để báo sự hiện diện của bản thân và thăm dò thiết bị trong mạng LAN
            Thread({
                try {
                    broadcastPacket(sock, buildSelfPacket())
                    broadcastPacket(sock, encodeDiscoverPacket())
                } catch (_: Exception) {
                }
            }, "sotv-peer-announce").apply {
                isDaemon = true
                start()
            }
        }
    }

    fun stop() {
        val sock: DatagramSocket?
        synchronized(lock) {
            running = false
            sock = socket
            socket = null
            listenerThread = null
        }
        try {
            sock?.close()
        } catch (_: Exception) {
        }
    }

    /**
     * Chủ động gửi broadcast thăm dò UDP trong mạng LAN và chờ gói phản hồi (mặc định 700ms).
     * Ngay cả khi cổng lắng nghe 18099 bị hạ cấp do quyền/chiếm dụng, vẫn có thể hoàn tất quét chủ động qua cổng UDP tạm thời.
     */
    fun scan(timeoutMs: Long = 700L): List<PeerInfo> {
        MdnsDiscovery.refresh()
        val waitMs = timeoutMs.coerceIn(100L, 3000L)
        val discoverBytes = encodeDiscoverPacket()
        val selfBytes = try { buildSelfPacket() } catch (_: Exception) { null }
        var tempSock: DatagramSocket? = null
        try {
            tempSock = DatagramSocket().apply {
                broadcast = true
                soTimeout = 150
            }
            broadcastPacket(tempSock, discoverBytes)
            if (selfBytes != null) broadcastPacket(tempSock, selfBytes)
            val mainSock = socket
            if (mainSock != null && !mainSock.isClosed) {
                broadcastPacket(mainSock, discoverBytes)
            }

            val deadline = System.currentTimeMillis() + waitMs
            val buf = ByteArray(MAX_PACKET_BYTES)
            while (System.currentTimeMillis() < deadline) {
                val packet = DatagramPacket(buf, buf.size)
                try {
                    tempSock.receive(packet)
                    val senderIp = packet.address?.hostAddress.orEmpty()
                    val peer = parsePeerPacket(packet.data, packet.length, senderIp)
                    if (peer != null) {
                        recordPeer(peer)
                    }
                } catch (_: SocketTimeoutException) {
                    // continue until deadline
                } catch (_: Exception) {
                    break
                }
            }
        } catch (e: Exception) {
            Diag.warn("PeerDiscovery", "scan failed: ${e.message}")
        } finally {
            try { tempSock?.close() } catch (_: Exception) { }
        }
        return listPeers()
    }

    fun listPeers(): List<PeerInfo> = registry.list()

    internal fun recordProbedPeer(peer: PeerInfo): Boolean = recordPeer(peer)

    private fun recordPeer(peer: PeerInfo): Boolean {
        val ctx = appContext
        val selfId = ctx?.let { Prefs.deviceId(it) }
        val selfPort = currentPort()
        val selfIp = ipProvider?.invoke()
        return registry.record(peer, selfId, selfIp, selfPort)
    }

    private fun currentPort(): Int {
        val provided = try { portProvider?.invoke() } catch (_: Exception) { null }
        if (provided != null && provided in 1024..65535) return provided
        val ctx = appContext
        return if (ctx != null) Prefs.localPort(ctx) else DEFAULT_HTTP_PORT
    }

    private fun buildSelfPacket(): ByteArray {
        val ctx = appContext
        val store = localStore
        val id = ctx?.let { Prefs.deviceId(it) } ?: ""
        val name = ctx?.let { Prefs.deviceName(it) } ?: "StudyOnTV"
        val port = currentPort()
        val questions = try { store?.countQuestions() ?: 0 } catch (_: Exception) { 0 }
        return encodePeerPacket(
            id = id,
            name = name,
            port = port,
            version = BuildConfig.VERSION_NAME,
            isTv = BuildConfig.FLAVOR == "tv",
            questions = questions
        )
    }

    private fun listenLoop(sock: DatagramSocket) {
        val buf = ByteArray(MAX_PACKET_BYTES)
        while (running && !sock.isClosed) {
            try {
                val packet = DatagramPacket(buf, buf.size)
                sock.receive(packet)
                val senderIp = packet.address?.hostAddress.orEmpty()
                if (!isPrivateLanIp(senderIp)) continue

                if (isDiscoverPacket(packet.data, packet.length)) {
                    val replyBytes = buildSelfPacket()
                    val reply = DatagramPacket(replyBytes, replyBytes.size, packet.address, packet.port)
                    try {
                        sock.send(reply)
                    } catch (_: Exception) {
                    }
                    continue
                }

                val peer = parsePeerPacket(packet.data, packet.length, senderIp)
                if (peer != null) {
                    recordPeer(peer)
                }
            } catch (_: SocketTimeoutException) {
                registry.prune()
            } catch (_: Exception) {
                if (!running || sock.isClosed) break
            }
        }
    }

    private fun broadcastPacket(sock: DatagramSocket, data: ByteArray) {
        val targets = LinkedHashSet<InetAddress>()
        try {
            val ifaces = NetworkInterface.getNetworkInterfaces()
            while (ifaces != null && ifaces.hasMoreElements()) {
                val iface = ifaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                for (ia in iface.interfaceAddresses) {
                    val addr = ia.address
                    if (addr is Inet4Address && isPrivateLanIp(addr.hostAddress.orEmpty())) {
                        ia.broadcast?.let { targets.add(it) }
                    }
                }
            }
        } catch (_: Exception) {
        }
        try {
            targets.add(InetAddress.getByName("255.255.255.255"))
        } catch (_: Exception) {
        }
        for (target in targets) {
            try {
                sock.send(DatagramPacket(data, data.size, target, DISCOVERY_PORT))
            } catch (_: Exception) {
            }
        }
    }
}
