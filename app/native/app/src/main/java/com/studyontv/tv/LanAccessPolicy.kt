package com.studyontv.tv

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.net.URI
import java.util.Locale

/**
 * Chính sách kiểm soát truy cập và mã hóa/giải mã của dịch vụ HTTP mạng LAN:
 * Bao gồm kiểm tra CORS dải mạng riêng, cách ly route theo ba loại token, kiểm tra mật khẩu chuyển đổi bé, giải mã đoạn đường dẫn và thông báo kết quả đồng bộ.
 */
internal object LanAccessPolicy {
    /** Giải mã phần trăm UTF-8 theo quy tắc path segment RFC 3986 (giữ nguyên ký tự `+`, từ chối chuỗi `%` không hợp lệ). */
    fun decodePathSegment(raw: String): String {
        if ('%' !in raw) return raw
        val out = ByteArrayOutputStream(raw.length)
        var i = 0
        while (i < raw.length) {
            val ch = raw[i]
            if (ch == '%') {
                require(i + 2 < raw.length) { "Mã hóa tham số đường dẫn không hợp lệ" }
                val hi = Character.digit(raw[i + 1], 16)
                val lo = Character.digit(raw[i + 2], 16)
                require(hi in 0..15 && lo in 0..15) { "Mã hóa tham số đường dẫn không hợp lệ" }
                out.write((hi shl 4) or lo)
                i += 3
            } else {
                if (ch.code < 0x80) out.write(ch.code)
                else out.write(ch.toString().toByteArray(Charsets.UTF_8))
                i++
            }
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }

    /** Đọc toàn bộ request body đúng theo Content-Length; nếu client ngắt kết nối giữa chừng gây EOF thì ném EOFException để hủy yêu cầu. */
    fun readExactBody(input: InputStream, length: Int): String {
        val buf = ByteArray(length)
        var read = 0
        while (read < length) {
            val n = input.read(buf, read, length - read)
            if (n < 0) throw EOFException("Nội dung yêu cầu chưa nhận đủ (đã đọc $read / $length byte)")
            read += n
        }
        return String(buf, 0, read, Charsets.UTF_8)
    }

    /**
     * Chỉ cho phép yêu cầu cross-origin từ máy cục bộ hoặc địa chỉ mạng LAN riêng, ngăn trang web công cộng dò tìm API của TV qua Private Network Access.
     * Chỉ kiểm tra cú pháp thuần túy, tuyệt đối không phân giải DNS cho tên miền lạ (chống DNS Rebinding và nghẽn luồng).
     */
    fun allowedCorsOrigin(origin: String?): String? {
        if (origin == null || origin.isBlank()) return "*"
        val trimmed = origin.trim()
        if (trimmed.equals("null", ignoreCase = true)) return null
        val uri = try { URI(trimmed) } catch (_: Exception) { return null }
        val scheme = uri.scheme?.lowercase(Locale.US) ?: return null
        if (scheme != "http" && scheme != "https") return null
        if (uri.rawUserInfo != null || (!uri.rawPath.isNullOrEmpty() && uri.rawPath != "/") || uri.rawQuery != null || uri.rawFragment != null) {
            return null
        }
        val host = uri.host?.lowercase(Locale.US)?.removeSurrounding("[", "]") ?: return null
        if (host == "localhost" || host == "127.0.0.1" || host == "::1" || host.endsWith(".local") || host.endsWith(".lan")) {
            return trimmed
        }
        if (isPrivateIpv4Literal(host)) return trimmed
        return null
    }

    private fun isPrivateIpv4Literal(host: String): Boolean {
        val parts = host.split('.')
        if (parts.size != 4) return false
        val octets = IntArray(4)
        for (i in 0..3) {
            val p = parts[i]
            if (p.isEmpty() || p.length > 3 || p.any { it !in '0'..'9' }) return false
            val v = p.toIntOrNull() ?: return false
            if (v !in 0..255) return false
            octets[i] = v
        }
        return octets[0] == 10 ||
            octets[0] == 127 ||
            (octets[0] == 192 && octets[1] == 168) ||
            (octets[0] == 172 && octets[1] in 16..31) ||
            (octets[0] == 169 && octets[1] == 254)
    }

    /** Token thiết bị (WebView trang học tập) chỉ được phép gọi các API trạng thái học, chuyển đổi bé và làm bài, cấm thay đổi quy tắc, ngân hàng câu hỏi hoặc mật khẩu. */
    fun isDeviceRouteAllowed(method: String, path: String): Boolean = when {
        method == "GET" && (path == "/api/state" || path == "/api/learning/state") -> true
        method == "POST" && path in setOf(
            "/api/children/switch",
            "/api/quiz/start",
            "/api/quiz/answer",
            "/api/quiz/continue",
            "/api/quiz/review",
            "/api/quiz/skip",
            "/api/quiz/memorized",
            "/api/quiz/rate",
            "/api/event"
        ) -> true
        else -> false
    }

    /** Phân tích trường pin tùy chọn: không truyền hoặc null trả về null (giữ nguyên); truyền "" nghĩa là xóa; khác rỗng trả về chuỗi. */
    fun extractOptionalPin(input: JSONObject): String? =
        if (input.has("pin") && !input.isNull("pin")) input.optString("pin", "") else null

    /**
     * Đánh giá quyền chuyển đổi bé (ST-610):
     * Phiên phụ huynh, cùng một bé hoặc chưa đặt mật khẩu sẽ cho qua trực tiếp; khi trang học tập chuyển sang bé đã đặt mật khẩu cần cung cấp mật khẩu chuyển đổi hoặc mật khẩu chính của phụ huynh.
     */
    fun evaluateChildSwitch(
        targetId: String,
        activeId: String,
        isParent: Boolean,
        targetHasPin: Boolean,
        pin: String?,
        verifyChildPin: (String) -> Boolean,
        verifyParentPassword: (String) -> Boolean
    ): LanServer.Companion.ChildSwitchDecision {
        if (isParent || targetId == activeId || !targetHasPin) {
            return LanServer.Companion.ChildSwitchDecision(allowed = true)
        }
        val candidate = pin?.trim().orEmpty()
        if (candidate.isEmpty()) {
            return LanServer.Companion.ChildSwitchDecision(
                allowed = false,
                errorCode = "child_pin_required",
                message = "Vui lòng nhập mật khẩu chuyển đổi của bé này"
            )
        }
        if (verifyChildPin(candidate) || verifyParentPassword(candidate)) {
            return LanServer.Companion.ChildSwitchDecision(allowed = true)
        }
        return LanServer.Companion.ChildSwitchDecision(
            allowed = false,
            errorCode = "child_pin_invalid",
            message = "Mật khẩu chuyển đổi không đúng, vui lòng thử lại"
        )
    }

    /** Phán quyết xác thực thống nhất cho API `/api/`: trả về `null` là cho phép; ngược lại trả về `(httpStatus, message)`. */
    fun checkApiAccess(
        method: String,
        path: String,
        deviceAccess: Boolean,
        parent: Boolean,
        integration: IntegrationAuth.Scope?
    ): Pair<Int, String>? {
        val isPublicApi = path == "/api/hello" || (method == "GET" && path.startsWith(MediaStore.PREFIX))
        if (!path.startsWith("/api/") || isPublicApi) return null
        if (!deviceAccess && !parent && integration == null) return 401 to "unauthorized"
        if (integration != null && !deviceAccess && !parent) {
            val scope = when {
                path == "/api/state" && method == "GET" -> "read"
                path == "/api/device" && method == "GET" -> "read"
                path == "/api/coverage" && method == "GET" -> "read"
                path == "/api/analytics" && method == "GET" -> "read"
                path == "/api/remote" && method == "POST" -> "control"
                else -> null
            } ?: return 403 to "Giao diện này yêu cầu phụ huynh đăng nhập"
            if ((scope == "read" && !integration.read) || (scope == "control" && !integration.control)) {
                return 403 to "Mã thông báo tích hợp không có quyền này"
            }
        }
        if (deviceAccess && !parent && integration == null && !isDeviceRouteAllowed(method, path)) {
            return 403 to "forbidden"
        }
        return null
    }

    fun formatSyncSuccessMessage(
        scopes: Set<String>,
        mode: String,
        syncedQuestions: Int,
        totalQuestions: Int
    ): String {
        val parts = mutableListOf<String>()
        if ("config" in scopes) parts.add("kế hoạch học tập")
        if ("questions" in scopes) {
            val modeLabel = if (mode == "replace") "ghi đè" else "gộp"
            val count = if (mode == "replace") totalQuestions else syncedQuestions
            parts.add("bộ đề ($modeLabel $count câu)")
        }
        if ("speech" in scopes) parts.add("cài đặt đọc giọng nói")
        if ("grading" in scopes) parts.add("cấu hình mô hình AI")
        return if (parts.isEmpty()) "Đồng bộ hoàn tất" else "Đã đồng bộ " + parts.joinToString(", ")
    }
}
