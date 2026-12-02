package com.studyontv.parent

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Client ADB không dây (TCP v1) viết hoàn toàn bằng Kotlin, không phụ thuộc thư viện ngoài.
 * Hỗ trợ:
 * - `CNXN` + RSA `AUTH` (tự động thử chữ ký đã tin cậy; khi chưa tin cậy sẽ gửi khóa công khai và gọi callback nhắc người dùng bấm "Luôn cho phép" trên TV);
 * - Thực thi lệnh `shell:<cmd>`;
 * - Đẩy tệp lớn `sync:` (tự động tương thích payload 4KB của TV cũ và payload 256KB của TV mới).
 */
class AdbClient internal constructor(
    private val transport: Transport,
    val banner: String,
    val peerVersion: Int,
    val peerMaxPayload: Int
) : Closeable {

    interface Transport : Closeable {
        val input: InputStream
        val output: OutputStream
        fun setSoTimeout(timeoutMs: Int)
    }

    private class SocketTransport(private val socket: Socket) : Transport {
        override val input: InputStream = socket.getInputStream()
        override val output: OutputStream = socket.getOutputStream()
        override fun setSoTimeout(timeoutMs: Int) {
            socket.soTimeout = timeoutMs
        }
        override fun close() {
            try { socket.close() } catch (_: Exception) { }
        }
    }

    internal data class Packet(
        val command: Int,
        val arg0: Int,
        val arg1: Int,
        val payload: ByteArray
    )

    private var nextLocalId = 1

    /** Thực thi một lệnh shell trên thiết bị từ xa và trả về đầu ra chuẩn (gộp cả stderr). */
    fun shell(command: String, timeoutMs: Int = 30_000): String {
        transport.setSoTimeout(timeoutMs)
        val localId = nextLocalId++
        val dest = "shell:$command\u0000".toByteArray(Charsets.UTF_8)
        writePacket(Packet(A_OPEN, localId, 0, dest))

        val remoteId = awaitStreamOpen(localId)
        val out = ByteArrayOutputStream()
        while (true) {
            val pkt = readPacket(peerVersion)
            when (pkt.command) {
                A_WRTE -> {
                    if (pkt.arg1 == localId) {
                        if (out.size() < MAX_SHELL_OUTPUT_BYTES) {
                            val remain = MAX_SHELL_OUTPUT_BYTES - out.size()
                            out.write(pkt.payload, 0, minOf(pkt.payload.size, remain))
                        }
                        writePacket(Packet(A_OKAY, localId, pkt.arg0, EMPTY))
                    } else {
                        writePacket(Packet(A_CLSE, pkt.arg1, pkt.arg0, EMPTY))
                    }
                }
                A_CLSE -> {
                    if (pkt.arg1 == localId) {
                        writePacket(Packet(A_CLSE, localId, remoteId, EMPTY))
                        break
                    }
                }
                A_OKAY -> {
                    // Bỏ qua ACK dư thừa
                }
            }
        }
        return out.toString(Charsets.UTF_8.name())
    }

    /** Đẩy tệp cục bộ lên TV qua giao thức ADB `sync:` (quyền mặc định 0644). */
    fun pushFile(
        localFile: File,
        remotePath: String,
        onProgress: (percent: Int) -> Unit = {}
    ) {
        require(localFile.isFile) { "Không tìm thấy gói cài đặt cục bộ: ${localFile.path}" }
        val total = localFile.length()
        require(total > 0L) { "Gói cài đặt cục bộ là tệp rỗng" }
        FileInputStream(localFile).use { fis ->
            pushStream(
                source = fis,
                totalBytes = total,
                remotePath = remotePath,
                mtimeSeconds = (localFile.lastModified() / 1000L).coerceAtLeast(1L),
                onProgress = onProgress
            )
        }
    }

    internal fun pushStream(
        source: InputStream,
        totalBytes: Long,
        remotePath: String,
        mode: Int = DEFAULT_FILE_MODE,
        mtimeSeconds: Long = System.currentTimeMillis() / 1000L,
        onProgress: (percent: Int) -> Unit = {}
    ) {
        require(remotePath.startsWith("/")) { "Đường dẫn từ xa phải bắt đầu bằng /" }
        transport.setSoTimeout(60_000)
        val localId = nextLocalId++
        writePacket(Packet(A_OPEN, localId, 0, "sync:\u0000".toByteArray(Charsets.UTF_8)))
        val remoteId = awaitStreamOpen(localId)

        try {
            // 1. SEND + "$remotePath,${0x8000 | mode}"
            val spec = "$remotePath,${0x8000 or (mode and 0x0FFF)}".toByteArray(Charsets.UTF_8)
            val sendFrame = ByteBuffer.allocate(8 + spec.size).order(ByteOrder.LITTLE_ENDIAN)
                .put(SYNC_SEND)
                .putInt(spec.size)
                .put(spec)
                .array()
            writeStreamAndAwaitOkay(localId, remoteId, sendFrame)

            // 2. Đẩy luồng khối DATA: giữ chặt 8 + chunkSize <= peerMaxPayload, tương thích cả payload 4KB trên TV cũ lẫn thông lượng cao trên TV mới
            val maxChunk = minOf(peerMaxPayload - 8, MAX_SYNC_DATA_CHUNK).coerceAtLeast(1024)
            val buf = ByteArray(maxChunk)
            var sent = 0L
            var lastPct = -1
            while (true) {
                val n = source.read(buf)
                if (n <= 0) break
                val dataFrame = ByteBuffer.allocate(8 + n).order(ByteOrder.LITTLE_ENDIAN)
                    .put(SYNC_DATA)
                    .putInt(n)
                    .put(buf, 0, n)
                    .array()
                writeStreamAndAwaitOkay(localId, remoteId, dataFrame)
                sent += n
                val pct = if (totalBytes > 0L) ((sent * 100L) / totalBytes).toInt().coerceIn(0, 100) else 100
                if (pct != lastPct) {
                    lastPct = pct
                    onProgress(pct)
                }
            }

            // 3. DONE + mtime
            val doneFrame = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
                .put(SYNC_DONE)
                .putInt(mtimeSeconds.toInt())
                .array()
            writeStreamAndAwaitOkay(localId, remoteId, doneFrame)

            // 4. Chờ adbd trả về OKAY hoặc FAIL + msg
            val reply = ByteArrayOutputStream()
            while (true) {
                val pkt = readPacket(peerVersion)
                when (pkt.command) {
                    A_WRTE -> {
                        if (pkt.arg1 == localId) {
                            reply.write(pkt.payload)
                            writePacket(Packet(A_OKAY, localId, pkt.arg0, EMPTY))
                            val bytes = reply.toByteArray()
                            if (bytes.size >= 8) {
                                val tag = String(bytes, 0, 4, Charsets.US_ASCII)
                                val arg = ByteBuffer.wrap(bytes, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
                                when (tag) {
                                    "OKAY" -> break
                                    "FAIL" -> {
                                        val msgLen = arg.coerceIn(0, 4096)
                                        if (bytes.size >= 8 + msgLen) {
                                            val reason = String(bytes, 8, msgLen, Charsets.UTF_8)
                                            throw IOException("TV nhận gói cài đặt thất bại: $reason")
                                        }
                                    }
                                    else -> throw IOException("TV trả về trạng thái đồng bộ không xác định: $tag")
                                }
                            }
                        }
                    }
                    A_CLSE -> {
                        if (pkt.arg1 == localId) {
                            throw IOException("TV đã đóng kết nối ADB trước khi truyền xong")
                        }
                    }
                }
            }

            // 5. QUIT
            val quitFrame = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
                .put(SYNC_QUIT)
                .putInt(0)
                .array()
            try {
                writePacket(Packet(A_WRTE, localId, remoteId, quitFrame))
            } catch (_: Exception) {
            }
            onProgress(100)
        } finally {
            try {
                writePacket(Packet(A_CLSE, localId, remoteId, EMPTY))
            } catch (_: Exception) {
            }
        }
    }

    private fun awaitStreamOpen(localId: Int): Int {
        while (true) {
            val pkt = readPacket(peerVersion)
            when (pkt.command) {
                A_OKAY -> if (pkt.arg1 == localId) return pkt.arg0
                A_CLSE -> if (pkt.arg1 == localId) {
                    throw IOException("TV từ chối mở kênh ADB (vui lòng xác nhận đã bật gỡ lỗi)")
                }
                A_WRTE -> {
                    // Chủ động dọn gói dữ liệu còn sót lại từ kênh trước
                    writePacket(Packet(A_CLSE, pkt.arg1, pkt.arg0, EMPTY))
                }
            }
        }
    }

    private fun writeStreamAndAwaitOkay(localId: Int, remoteId: Int, data: ByteArray) {
        var offset = 0
        while (offset < data.size) {
            val chunkLen = minOf(peerMaxPayload, data.size - offset)
            val slice = if (offset == 0 && chunkLen == data.size) data else data.copyOfRange(offset, offset + chunkLen)
            writePacket(Packet(A_WRTE, localId, remoteId, slice))
            offset += chunkLen
            while (true) {
                val pkt = readPacket(peerVersion)
                when (pkt.command) {
                    A_OKAY -> if (pkt.arg1 == localId) break
                    A_CLSE -> if (pkt.arg1 == localId) {
                        throw IOException("TV đã ngắt kết nối ADB trong lúc truyền tệp")
                    }
                    A_WRTE -> {
                        // Rất hiếm khi kênh đồng bộ gửi FAIL sớm ngay trong lúc đang truyền
                        writePacket(Packet(A_OKAY, localId, pkt.arg0, EMPTY))
                        if (pkt.arg1 == localId && pkt.payload.size >= 8 &&
                            String(pkt.payload, 0, 4, Charsets.US_ASCII) == "FAIL"
                        ) {
                            val msg = String(pkt.payload, 8, pkt.payload.size - 8, Charsets.UTF_8)
                            throw IOException("TV đã dừng nhận tệp: $msg")
                        }
                    }
                }
            }
        }
    }

    private fun writePacket(packet: Packet) {
        writePacket(transport.output, packet)
    }

    private fun readPacket(negotiatedVersion: Int): Packet =
        readPacket(transport.input, negotiatedVersion)

    override fun close() {
        transport.close()
    }

    companion object {
        const val A_SYNC = 0x434e5953
        const val A_CNXN = 0x4e584e43
        const val A_OPEN = 0x4e45504f
        const val A_OKAY = 0x59414b4f
        const val A_CLSE = 0x45534c43
        const val A_WRTE = 0x45545257
        const val A_AUTH = 0x48545541

        const val AUTH_TOKEN = 1
        const val AUTH_SIGNATURE = 2
        const val AUTH_RSAPUBLICKEY = 3

        const val ADB_VERSION = 0x01000000
        const val ADB_VERSION_SKIP_CHECKSUM = 0x01000001
        const val CLIENT_MAX_PAYLOAD = 256 * 1024
        const val MAX_FRAME_PAYLOAD = 1024 * 1024
        const val MAX_SYNC_DATA_CHUNK = 32 * 1024
        const val MAX_SHELL_OUTPUT_BYTES = 2 * 1024 * 1024
        const val DEFAULT_FILE_MODE = 420 // 0644

        private val EMPTY = ByteArray(0)
        private val SYNC_SEND = "SEND".toByteArray(Charsets.US_ASCII)
        private val SYNC_DATA = "DATA".toByteArray(Charsets.US_ASCII)
        private val SYNC_DONE = "DONE".toByteArray(Charsets.US_ASCII)
        private val SYNC_QUIT = "QUIT".toByteArray(Charsets.US_ASCII)

        /**
         * Kết nối tới thiết bị ADB không dây trong mạng LAN (chỉ cho phép IP mạng LAN riêng RFC1918).
         */
        fun connect(
            host: String,
            port: Int = LanNet.DEFAULT_ADB_PORT,
            crypto: AdbCrypto,
            connectTimeoutMs: Int = 5_000,
            authWaitTimeoutMs: Int = 60_000,
            onWaitingForApproval: () -> Unit = {}
        ): AdbClient {
            require(LanNet.isPrivateLanIp(host)) { "Chỉ cho phép kết nối thiết bị trong mạng LAN gia đình (từ chối: $host)" }
            require(port in 1024..65535) { "Cổng ADB không hợp lệ: $port" }
            val socket = Socket()
            try {
                socket.tcpNoDelay = true
                socket.connect(InetSocketAddress(host, port), connectTimeoutMs)
                return handshake(
                    transport = SocketTransport(socket),
                    crypto = crypto,
                    initialTimeoutMs = 8_000,
                    authWaitTimeoutMs = authWaitTimeoutMs,
                    onWaitingForApproval = onWaitingForApproval
                )
            } catch (e: Exception) {
                try { socket.close() } catch (_: Exception) { }
                throw e
            }
        }

        internal fun handshake(
            transport: Transport,
            crypto: AdbCrypto,
            initialTimeoutMs: Int = 8_000,
            authWaitTimeoutMs: Int = 60_000,
            onWaitingForApproval: () -> Unit = {}
        ): AdbClient {
            transport.setSoTimeout(initialTimeoutMs)
            writePacket(
                transport.output,
                Packet(A_CNXN, ADB_VERSION, CLIENT_MAX_PAYLOAD, "host::\u0000".toByteArray(Charsets.UTF_8))
            )

            var triedSignature = false
            var sentPublicKey = false

            while (true) {
                val pkt = try {
                    readPacket(transport.input, ADB_VERSION_SKIP_CHECKSUM)
                } catch (e: SocketTimeoutException) {
                    if (sentPublicKey) {
                        throw IOException("Hết thời gian chờ cấp quyền, vui lòng chọn «Luôn cho phép» trên hộp thoại của thiết bị rồi thử lại", e)
                    }
                    throw IOException("Kết nối quá thời gian, vui lòng xác nhận đang dùng cùng Wi-Fi và đã bật gỡ lỗi", e)
                } catch (e: EOFException) {
                    if (sentPublicKey) {
                        throw IOException("Thiết bị đã hủy cấp quyền, hoặc cổng gỡ lỗi đang bị chiếm dụng", e)
                    }
                    throw IOException("Thiết bị đã ngắt kết nối, vui lòng xác nhận đã bật gỡ lỗi và không bị chiếm dụng", e)
                }

                when (pkt.command) {
                    A_CNXN -> {
                        val banner = String(pkt.payload, Charsets.UTF_8).trimEnd('\u0000')
                        val peerVersion = pkt.arg0
                        val peerMax = pkt.arg1.coerceIn(4096, CLIENT_MAX_PAYLOAD)
                        return AdbClient(transport, banner, peerVersion, peerMax)
                    }
                    A_AUTH -> {
                        if (pkt.arg0 != AUTH_TOKEN) {
                            throw IOException("TV trả về loại xác thực ADB bất thường: ${pkt.arg0}")
                        }
                        if (!triedSignature) {
                            triedSignature = true
                            val sig = crypto.signToken(pkt.payload)
                            writePacket(transport.output, Packet(A_AUTH, AUTH_SIGNATURE, 0, sig))
                        } else if (!sentPublicKey) {
                            sentPublicKey = true
                            onWaitingForApproval()
                            transport.setSoTimeout(authWaitTimeoutMs)
                            writePacket(transport.output, Packet(A_AUTH, AUTH_RSAPUBLICKEY, 0, crypto.androidPublicKey))
                        } else {
                            throw IOException("TV đã từ chối cấp quyền khóa công khai ADB")
                        }
                    }
                    else -> {
                        throw IOException("Bắt tay ADB nhận được lệnh ngoài dự kiến: 0x${pkt.command.toString(16)}")
                    }
                }
            }
        }

        internal fun checksum(data: ByteArray): Int {
            var sum = 0
            for (b in data) sum += (b.toInt() and 0xFF)
            return sum
        }

        internal fun encodeHeader(packet: Packet): ByteArray {
            val buf = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
            buf.putInt(packet.command)
            buf.putInt(packet.arg0)
            buf.putInt(packet.arg1)
            buf.putInt(packet.payload.size)
            buf.putInt(checksum(packet.payload))
            buf.putInt(packet.command xor -1)
            return buf.array()
        }

        internal fun writePacket(out: OutputStream, packet: Packet) {
            out.write(encodeHeader(packet))
            if (packet.payload.isNotEmpty()) out.write(packet.payload)
            out.flush()
        }

        internal fun readPacket(input: InputStream, negotiatedVersion: Int): Packet {
            val hdr = readFully(input, 24)
            val bb = ByteBuffer.wrap(hdr).order(ByteOrder.LITTLE_ENDIAN)
            val command = bb.int
            val arg0 = bb.int
            val arg1 = bb.int
            val dataLen = bb.int
            val dataCheck = bb.int
            val magic = bb.int

            if (magic != (command xor -1)) {
                throw IOException("Số ma thuật kiểm tra gói tin ADB không khớp (cổng đối phương có thể không phải dịch vụ ADB)")
            }
            if (dataLen !in 0..MAX_FRAME_PAYLOAD) {
                throw IOException("Độ dài gói tin ADB bất thường: $dataLen")
            }
            val payload = if (dataLen == 0) EMPTY else readFully(input, dataLen)
            val skipChecksum = dataCheck == 0 && negotiatedVersion >= ADB_VERSION_SKIP_CHECKSUM
            if (!skipChecksum && checksum(payload) != dataCheck) {
                throw IOException("Kiểm tra tổng kiểm nội dung gói tin ADB thất bại")
            }
            return Packet(command, arg0, arg1, payload)
        }

        private fun readFully(input: InputStream, length: Int): ByteArray {
            val out = ByteArray(length)
            var offset = 0
            while (offset < length) {
                val n = input.read(out, offset, length - offset)
                if (n < 0) throw EOFException("Kết nối ADB đã đóng")
                offset += n
            }
            return out
        }
    }
}
