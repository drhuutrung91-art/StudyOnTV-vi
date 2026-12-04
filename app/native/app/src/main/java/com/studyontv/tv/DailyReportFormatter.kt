package com.studyontv.tv

import org.json.JSONArray
import org.json.JSONObject
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.math.roundToInt

/**
 * Module thuần giao thức và kết xuất nội dung cho Webhook báo cáo học tập hằng ngày:
 * nhận diện kênh, bảo mật & ẩn thông tin nhạy cảm URL, ký HMAC-SHA256 cho DingTalk, mã hóa payload đa kênh, kiểm tra mã trả về và phán đoán lịch chống gửi trùng.
 */
internal object DailyReportFormatter {
    internal const val MAX_DAILY_RETRIES = 3
    internal val CHANNELS = setOf("auto", "telegram", "wecom", "feishu", "dingtalk", "bark", "serverchan", "custom")

    internal data class ChildSnapshot(
        val name: String,
        val answered: Int,
        val correct: Int,
        val accuracy: Int,
        val rounds: Int,
        val watchMinutes: Double,
        val dailyLimitMinutes: Int,
        val wrongCount: Int,
        val dueCount: Int,
        val streakDays: Int,
        val pendingReviews: Int
    )

    internal data class ReportData(
        val date: String,
        val device: String,
        val children: List<ChildSnapshot>
    ) {
        val hasActivity: Boolean get() = children.any { it.answered > 0 || it.watchMinutes >= 0.5 || it.pendingReviews > 0 }
        val title: String get() = "[Báo cáo học tập] $date · $device"
    }

    fun detectChannel(rawUrl: String): String {
        val url = try { URL(rawUrl.trim()) } catch (_: Exception) { return "custom" }
        val host = url.host.orEmpty().lowercase(Locale.US)
        return when {
            host == "api.telegram.org" -> "telegram"
            host == "qyapi.weixin.qq.com" -> "wecom"
            host == "open.feishu.cn" || host == "open.larksuite.com" -> "feishu"
            host == "oapi.dingtalk.com" -> "dingtalk"
            host == "api.day.app" -> "bark"
            host == "sctapi.ftqq.com" || host.endsWith(".ftqq.com") || host.endsWith(".push.ft07.com") -> "serverchan"
            else -> "custom"
        }
    }

    fun resolveChannel(configured: String, rawUrl: String): String {
        val clean = configured.trim().lowercase(Locale.US)
        return if (clean.isEmpty() || clean == "auto" || clean !in CHANNELS) detectChannel(rawUrl) else clean
    }

    /** Kiểm tra địa chỉ Webhook: mạng công cộng bắt buộc HTTPS, HTTP chỉ giới hạn trong LAN/cục bộ; bản riêng tư EU nghiêm cấm địa chỉ công cộng. */
    fun validateUrl(raw: String, localOnly: Boolean = LocalOnlyGuard.enabled): URL {
        val trimmed = raw.trim()
        require(trimmed.isNotEmpty() && trimmed.length <= 2048) { "Vui lòng nhập địa chỉ Webhook hợp lệ" }
        val url = try { URL(trimmed) } catch (_: Exception) {
            throw IllegalArgumentException("Định dạng địa chỉ Webhook không đúng, vui lòng bắt đầu bằng https://")
        }
        require(url.protocol in listOf("http", "https") && url.userInfo == null && url.ref == null && url.host.isNotEmpty()) {
            "Vui lòng nhập địa chỉ HTTP/HTTPS không chứa tên người dùng và mật khẩu"
        }
        if (localOnly && !LocalOnlyGuard.isLocalUrl(trimmed)) {
            throw IllegalArgumentException("Phiên bản riêng tư cục bộ (EU Local-Only) chỉ cho phép đẩy tới dịch vụ Webhook trên máy này hoặc trong mạng LAN")
        }
        require(url.protocol == "https" || LocalOnlyGuard.isLocalHost(url.host)) {
            "Địa chỉ Webhook mạng công cộng phải dùng HTTPS; HTTP chỉ cho phép địa chỉ mạng LAN hoặc máy cục bộ"
        }
        return url
    }

    /** Chỉ hiển thị giao thức + máy chủ + phần che giấu cho frontend, tuyệt đối không trả lại đường dẫn hoặc tham số truy vấn chứa Token/Key. */
    fun maskUrl(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        return try {
            val u = URL(trimmed)
            val port = if (u.port > 0) ":${u.port}" else ""
            "${u.protocol}://${u.host}$port/••••"
        } catch (_: Exception) {
            "Đã cấu hình"
        }
    }

    /** Ký DingTalk (HMAC-SHA256): giữ nguyên nếu không có secret. */
    fun signDingTalkUrl(rawUrl: String, secret: String, timestampMs: Long): String {
        val key = secret.trim()
        if (key.isEmpty()) return rawUrl
        val stringToSign = "$timestampMs\n$key"
        val mac = Mac.getInstance("HmacSHA256").apply {
            init(SecretKeySpec(key.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        }
        val sign = URLEncoder.encode(MediaStore.encodeBase64(mac.doFinal(stringToSign.toByteArray(Charsets.UTF_8))), "UTF-8")
        val sep = if ('?' in rawUrl) "&" else "?"
        return "${rawUrl}${sep}timestamp=$timestampMs&sign=$sign"
    }

    fun renderText(report: ReportData, markdown: Boolean): String = buildString {
        if (markdown) append("### ").append(report.title).append("\n\n")
        else append(report.title).append("\n")
        if (report.children.isEmpty()) {
            append("Hôm nay chưa có lịch sử học tập và xem")
            return@buildString
        }
        report.children.forEachIndexed { idx, c ->
            if (idx > 0) append("\n")
            append(if (markdown) "**${c.name}**" else "[${c.name}]").append("\n")
            if (c.answered == 0 && c.watchMinutes < 0.5 && c.pendingReviews == 0) {
                append("Hôm nay chưa có lịch sử trả lời câu hỏi và xem\n")
            } else {
                if (c.answered > 0) {
                    append("· Trả lời: ").append(c.answered).append(" câu (tỷ lệ đúng ").append(c.accuracy)
                        .append("%, vượt qua ").append(c.rounds).append(" lượt)\n")
                } else {
                    append("· Trả lời: 0 câu\n")
                }
                append("· Thời gian xem: ").append(c.watchMinutes.roundToInt()).append(" phút")
                if (c.dailyLimitMinutes > 0) append(" / giới hạn ").append(c.dailyLimitMinutes).append(" phút")
                append("\n")
                append("· Câu sai chờ ôn: ").append(c.wrongCount).append(" câu · Cần ôn tập: ").append(c.dueCount)
                    .append(" câu · Chuỗi thắng: ").append(c.streakDays).append(" ngày\n")
                if (c.pendingReviews > 0) append("· Chờ phụ huynh chấm: ").append(c.pendingReviews).append(" câu\n")
            }
        }
    }.trim()

    fun extractTelegramChatId(rawUrl: String, secret: String): String {
        val cleanSecret = secret.trim()
        if (cleanSecret.isNotEmpty()) return cleanSecret
        val query = try { URL(rawUrl.trim()).query.orEmpty() } catch (_: Exception) { "" }
        for (pair in query.split("&")) {
            val idx = pair.indexOf('=')
            if (idx > 0 && pair.substring(0, idx) == "chat_id") {
                val value = try { java.net.URLDecoder.decode(pair.substring(idx + 1), "UTF-8") } catch (_: Exception) { pair.substring(idx + 1) }
                if (value.isNotBlank()) return value.trim()
            }
        }
        return ""
    }

    @JvmOverloads
    fun buildPayload(channel: String, report: ReportData, secret: String = ""): JSONObject {
        val plain = renderText(report, markdown = false)
        val md = renderText(report, markdown = true)
        return when (channel) {
            "telegram" -> JSONObject()
                .put("chat_id", secret.trim())
                .put("text", plain)
                .put("disable_web_page_preview", true)
            "wecom" -> JSONObject().put("msgtype", "markdown").put("markdown", JSONObject().put("content", md))
            "feishu" -> JSONObject().put("msg_type", "text").put("content", JSONObject().put("text", plain))
            "dingtalk" -> JSONObject().put("msgtype", "markdown")
                .put("markdown", JSONObject().put("title", report.title).put("text", md))
            "bark" -> JSONObject().put("title", report.title).put("body", plain).put("group", "Học Trước Xem Sau")
            "serverchan" -> JSONObject().put("title", report.title).put("desp", md)
            else -> {
                val arr = JSONArray()
                report.children.forEach { c ->
                    arr.put(
                        JSONObject()
                            .put("name", c.name).put("answered", c.answered).put("correct", c.correct)
                            .put("accuracy", c.accuracy).put("rounds", c.rounds)
                            .put("watchMinutes", (c.watchMinutes * 10.0).roundToInt() / 10.0)
                            .put("wrongCount", c.wrongCount).put("dueCount", c.dueCount)
                            .put("streakDays", c.streakDays).put("pendingReviews", c.pendingReviews)
                    )
                }
                JSONObject()
                    .put("event", "daily_report").put("date", report.date).put("device", report.device)
                    .put("title", report.title).put("text", plain).put("children", arr)
            }
        }
    }

    /** Kiểm tra mã HTTP và mã nghiệp vụ của từng kênh đẩy; thành công trả về null, thất bại trả về thông báo dễ đọc. */
    fun verifyProviderResponse(channel: String, httpCode: Int, responseBody: String): String? {
        val body = responseBody.trim()
        if (httpCode !in 200..299) {
            val detail = body.take(120)
            return "Đẩy thông báo thất bại (HTTP $httpCode)" + if (detail.isNotEmpty()) ": $detail" else ""
        }
        val json = (if (body.startsWith("{")) try { JSONObject(body) } catch (_: Exception) { null } else null)
            ?: return null
        return when (channel) {
            "telegram" -> {
                if (!json.optBoolean("ok", true)) {
                    "Đẩy Telegram thất bại: ${json.optString("description").take(100)}"
                } else null
            }
            "wecom", "dingtalk" -> {
                val code = json.optInt("errcode", 0)
                if (code != 0) "Đẩy thông báo bị từ chối (errcode=$code): ${json.optString("errmsg").take(100)}" else null
            }
            "feishu" -> {
                val code = if (json.has("code")) json.optInt("code", 0) else json.optInt("StatusCode", 0)
                if (code != 0) {
                    val msg = json.optString("msg").ifEmpty { json.optString("StatusMessage") }
                    "Đẩy Feishu thất bại (code=$code): ${msg.take(100)}"
                } else null
            }
            "bark" -> {
                val code = json.optInt("code", 200)
                if (code != 200) "Đẩy Bark thất bại (code=$code): ${json.optString("message").take(100)}" else null
            }
            "serverchan" -> {
                val code = json.optInt("code", 0)
                if (code != 0) "Đẩy ServerChan thất bại (code=$code): ${json.optString("message").take(100)}" else null
            }
            else -> null
        }
    }

    /** Phán đoán lập lịch thuần: đảm bảo mỗi ngày chỉ gửi thành công một lần; thất bại sẽ thử lại tối đa 3 lần theo khoảng giãn cách lùi dần. */
    fun shouldTriggerScheduledPush(
        enabled: Boolean,
        hasUrl: Boolean,
        nowHour: Int,
        nowMinute: Int,
        targetHour: Int,
        targetMinute: Int,
        todayKey: String,
        lastSentDay: String,
        retryDay: String,
        retryCount: Int,
        nowElapsed: Long,
        nextRetryAt: Long
    ): Boolean {
        if (!enabled || !hasUrl || todayKey.isEmpty()) return false
        if (lastSentDay == todayKey) return false
        if (nowHour * 60 + nowMinute < targetHour * 60 + targetMinute) return false
        if (retryDay == todayKey && retryCount >= MAX_DAILY_RETRIES) return false
        if (retryDay == todayKey && nowElapsed < nextRetryAt) return false
        return true
    }
}
