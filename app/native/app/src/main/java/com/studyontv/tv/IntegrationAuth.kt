package com.studyontv.tv

import android.content.Context
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Token độc lập dùng cho tự động hóa nhà thông minh (Home Assistant, v.v.).
 * - Mặc định tắt, chỉ có thể tạo, sửa quyền hoặc thu hồi từ trang phụ huynh;
 * - Chỉ lưu mã băm SHA-256 của token, bản rõ chỉ trả về một lần khi tạo;
 * - Phân quyền gồm "chỉ đọc" và "điều khiển": chỉ đọc xem được trạng thái học tập, điều khiển có thể mở khóa / tạm dừng từ xa.
 */
object IntegrationAuth {
    private val random = SecureRandom()
    private const val PREFIX = "sotv_"
    private const val PER_MINUTE = 240
    private var windowStart = 0L
    private var windowCount = 0

    data class Scope(val read: Boolean, val control: Boolean)

    private fun prefs(context: Context) = context.getSharedPreferences("integration", Context.MODE_PRIVATE)

    private fun digest(value: String): ByteArray = MessageDigest.getInstance("SHA-256").digest(value.toByteArray())

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

    fun state(context: Context): JSONObject {
        val p = prefs(context)
        return JSONObject()
            .put("enabled", p.getBoolean("enabled", false))
            .put("read", p.getBoolean("read", true))
            .put("control", p.getBoolean("control", false))
            .put("hasToken", p.contains("hash"))
            .put("hint", p.getString("hint", ""))
            .put("createdAt", p.getLong("created_at", 0))
    }

    @Synchronized
    fun update(context: Context, enabled: Boolean?, read: Boolean?, control: Boolean?) {
        val edit = prefs(context).edit()
        if (enabled != null) edit.putBoolean("enabled", enabled)
        if (read != null) edit.putBoolean("read", read)
        if (control != null) edit.putBoolean("control", control)
        edit.commit()
    }

    /** Tạo token mới, token cũ mất hiệu lực ngay lập tức. Bản rõ chỉ trả về một lần tại đây. */
    @Synchronized
    fun issue(context: Context, read: Boolean, control: Boolean): String {
        val token = PREFIX + hex(ByteArray(32).also { random.nextBytes(it) })
        prefs(context).edit()
            .putBoolean("enabled", true).putBoolean("read", read).putBoolean("control", control)
            .putString("hash", hex(digest(token)))
            .putString("hint", token.take(PREFIX.length + 6) + "…")
            .putLong("created_at", System.currentTimeMillis())
            .commit()
        return token
    }

    @Synchronized
    fun revoke(context: Context) {
        prefs(context).edit().remove("hash").remove("hint").remove("created_at").putBoolean("enabled", false).commit()
    }

    /** Xác thực token và trả về quyền hạn; nếu chưa bật, không có token hoặc không khớp đều trả về null. */
    @Synchronized
    fun verify(context: Context, token: String?): Scope? {
        if (token == null || token.length !in 16..128 || !token.startsWith(PREFIX)) return null
        val p = prefs(context)
        if (!p.getBoolean("enabled", false)) return null
        val saved = p.getString("hash", "") ?: return null
        if (saved.length != 64) return null
        if (!MessageDigest.isEqual(saved.toByteArray(), hex(digest(token)).toByteArray())) return null
        return Scope(p.getBoolean("read", true), p.getBoolean("control", false))
    }

    /** Giới hạn lưu lượng tổng đơn giản: token đã đủ ngẫu nhiên, ở đây chỉ để chống script gọi lặp API liên tục. */
    @Synchronized
    fun takeBudget(): Boolean {
        val now = System.currentTimeMillis()
        if (now - windowStart > 60_000) { windowStart = now; windowCount = 0 }
        windowCount++
        return windowCount <= PER_MINUTE
    }
}
