package com.studyontv.tv

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.util.Locale
import javax.net.ssl.SSLException

/**
 * HTTP client cho API mô hình tương thích OpenAI, kiểm tra an toàn địa chỉ, bản địa hóa thông báo lỗi và trích xuất phản hồi JSON.
 */
internal object GradingClient {
    class ApiError(message: String) : Exception(message)

    internal data class ChatReply(val content: String, val finishReason: String, val reasoningChars: Int)

    private val thinkBlockRe = Regex("(?is)<(think|thinking)\\b[^>]*>.*?</\\1>")
    private val fenceBlockRe = Regex("(?s)```(?:json|JSON)?\\s*(.*?)\\s*```")
    private val maxTokensRangeBracketRe = Regex("""\[\s*\d+\s*,\s*(\d+)\s*]""")
    private val maxTokensCeilingRe = Regex("""(?:<=|at most|maximum(?:\s+allowed)?(?:\s+is)?|less than or equal to|up to|limit(?:\s+of)?|not exceed|exceeds?)\s*(\d+)""")
    private val maxTokensBetweenRe = Regex("""between\s+\d+\s+and\s+(\d+)""")

    /** Chỉ cho phép http trong mạng LAN / máy cục bộ (mô hình cục bộ), mạng công cộng bắt buộc dùng https để tránh API Key đi qua Internet ở dạng văn bản thuần */
    fun checkEndpoint(raw: String, localOnly: Boolean = LocalOnlyGuard.enabled): URL {
        val trimmed = raw.trim()
        val url = try { URL(trimmed) } catch (_: Exception) { throw IllegalArgumentException("Vui lòng nhập đầy đủ địa chỉ API, ví dụ https://api.deepseek.com/v1") }
        require(url.userInfo == null && url.ref == null && url.host.isNotEmpty()) { "Định dạng địa chỉ API không đúng" }
        if (localOnly && !LocalOnlyGuard.isLocalUrl(trimmed)) {
            throw IllegalArgumentException("Phiên bản riêng tư cục bộ (EU Local-Only) chỉ cho phép kết nối dịch vụ AI trên máy này hoặc trong mạng LAN (như Ollama cục bộ)")
        }
        require(url.protocol == "https" || (url.protocol == "http" && privateHost(url.host))) { "Giao diện mạng công cộng phải dùng HTTPS; http chỉ cho phép địa chỉ mạng LAN (như Ollama cục bộ)" }
        return url
    }

    fun isPrivateAddress(address: InetAddress): Boolean =
        address.isSiteLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress

    fun isPrivateAddresses(addresses: Array<InetAddress>): Boolean =
        addresses.isNotEmpty() && addresses.all(::isPrivateAddress)

    fun privateHost(host: String): Boolean = try {
        isPrivateAddresses(InetAddress.getAllByName(host))
    } catch (_: Exception) { false }

    private fun base(raw: String): String =
        raw.trim().trimEnd('/').removeSuffix("/chat/completions").removeSuffix("/models").trimEnd('/')

    fun chatUrl(raw: String): String { checkEndpoint(raw); return base(raw) + "/chat/completions" }
    fun modelsUrl(raw: String): String { checkEndpoint(raw); return base(raw) + "/models" }
    fun hostOf(raw: String): String = try { URL(raw).host ?: "" } catch (_: Exception) { "invalid-url" }

    fun validateTemperature(value: Double): Double {
        require(value.isFinite() && value in 0.0..2.0) { "Nhiệt độ (temperature) cần nằm trong khoảng 0–2" }
        return value
    }

    private fun isMaxTokensRangeError(lower: String): Boolean =
        ("max_tokens" in lower || "max_completion_tokens" in lower) && listOf(
            "range", "exceed", "maximum", "at most", "less than", "<=", "between",
            "too large", "out of", "limit", "invalid max_tokens", "invalid max_completion_tokens"
        ).any { it in lower }

    private fun nextClampedMaxTokens(lower: String, current: Int): Int? {
        val parsed = listOf(maxTokensRangeBracketRe, maxTokensCeilingRe, maxTokensBetweenRe)
            .firstNotNullOfOrNull { re -> re.find(lower)?.groupValues?.getOrNull(1)?.toIntOrNull() }
        if (parsed != null && parsed in 512 until current) return parsed
        return when {
            current > 8192 -> 8192
            current > 4096 -> 4096
            else -> null
        }
    }

    /** Chỉ hạ cấp và thử lại khi máy chủ báo lỗi rõ ràng không hỗ trợ trường tùy chọn tương ứng hoặc vượt quá giới hạn, tránh thử lại vô ích với lỗi 400 không liên quan. */
    fun applyRequestFallback(body: JSONObject, error: String?): String? {
        val message = error.orEmpty()
        if (!message.contains("HTTP 400") && !message.contains("HTTP 422")) return null
        val lower = message.lowercase(Locale.US)
        if (isMaxTokensRangeError(lower)) {
            val tokenKey = when {
                body.has("max_tokens") -> "max_tokens"
                body.has("max_completion_tokens") -> "max_completion_tokens"
                else -> null
            }
            if (tokenKey != null) {
                val current = body.optInt(tokenKey, 0)
                val clamped = nextClampedMaxTokens(lower, current)
                if (clamped != null) {
                    body.put(tokenKey, clamped)
                    return "clamp $tokenKey → $clamped"
                }
            }
            return null
        }
        return when {
            body.has("response_format") && ("response_format" in lower || "json_object" in lower) -> {
                body.remove("response_format")
                "without response_format"
            }
            body.has("top_p") && "top_p" in lower -> {
                body.remove("top_p")
                "without top_p"
            }
            body.has("max_tokens") && ("max_tokens" in lower || "max_completion_tokens" in lower) -> {
                body.put("max_completion_tokens", body.remove("max_tokens"))
                "max_tokens → max_completion_tokens"
            }
            else -> null
        }
    }

    fun request(url: String, key: String, body: JSONObject?, timeout: Int = 30000): JSONObject {
        val started = System.currentTimeMillis()
        val host = hostOf(url)
        val method = if (body == null) "GET" else "POST"
        fun elapsed() = System.currentTimeMillis() - started
        LocalOnlyGuard.requireLocalUrl(url, "dịch vụ AI (như Ollama mạng LAN)")
        val connection = URL(url).openConnection() as HttpURLConnection
        var responded = false
        try {
            connection.requestMethod = method
            connection.connectTimeout = 20000; connection.readTimeout = timeout
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("User-Agent", "StudyOnTV")
            if (key.isNotEmpty()) connection.setRequestProperty("Authorization", "Bearer $key")
            if (body != null) { connection.doOutput = true; connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) } }
            val code = connection.responseCode
            responded = true
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val bytes = stream?.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var n: Int
                while (input.read(buf).also { n = it } >= 0) {
                    if (out.size() + n > 2_000_000) {
                        Diag.warn("AI", "$method $host response too large bytes>${out.size()} elapsed=${elapsed()}ms")
                        throw ApiError("Phản hồi quá lớn")
                    }
                    out.write(buf, 0, n)
                }
                out.toByteArray()
            } ?: ByteArray(0)
            val text = String(bytes, Charsets.UTF_8)
            if (code !in 200..299) {
                val detail = extractErrorDetail(text)
                Diag.warn("AI", "$method $host http=$code elapsed=${elapsed()}ms timeout=${timeout}ms detail=${detail.take(120)}")
                throw ApiError(localizeApiError(code, detail))
            }
            Diag.info("AI", "$method $host http=$code elapsed=${elapsed()}ms bytes=${bytes.size}")
            return try { JSONObject(text) } catch (_: Exception) {
                Diag.warn("AI", "$method $host not-json elapsed=${elapsed()}ms")
                throw ApiError("Nội dung trả về không phải JSON, vui lòng xác nhận địa chỉ là giao diện tương thích OpenAI")
            }
        } catch (e: ApiError) {
            throw e
        } catch (e: UnknownHostException) {
            Diag.warn("AI", "$method $host failed=${e.javaClass.simpleName} elapsed=${elapsed()}ms")
            throw ApiError("Không thể phân giải tên miền, vui lòng kiểm tra mạng hoặc địa chỉ")
        } catch (e: SocketTimeoutException) {
            val connectStage = !responded && e.message.orEmpty().contains("connect", ignoreCase = true)
            Diag.warn("AI", "$method $host failed=${e.javaClass.simpleName} stage=${if (connectStage) "connect" else "read"} elapsed=${elapsed()}ms timeout=${timeout}ms")
            throw ApiError(if (connectStage)
                "Kết nối tới $host quá thời gian (20 giây), TV có thể không truy cập được địa chỉ này. Vui lòng kiểm tra kết nối mạng của TV hoặc thử phát Wi-Fi từ điện thoại để đối chiếu"
            else
                "Đã kết nối tới $host, nhưng không nhận được phản hồi trong ${timeout / 1000} giây; mô hình có thể quá chậm hoặc dịch vụ đang giới hạn tần suất")
        } catch (e: ConnectException) {
            Diag.warn("AI", "$method $host failed=${e.javaClass.simpleName} elapsed=${elapsed()}ms detail=${e.message.orEmpty().take(120)}")
            throw ApiError("Không thể kết nối tới $host (${e.message?.take(60)})")
        } catch (e: SSLException) {
            Diag.warn("AI", "$method $host failed=${e.javaClass.simpleName} elapsed=${elapsed()}ms detail=${e.message.orEmpty().take(120)}")
            throw ApiError("Bắt tay HTTPS thất bại, hệ thống thiết bị có thể quá cũ: ${e.message?.take(60)}")
        } catch (e: IOException) {
            Diag.warn("AI", "$method $host failed=${e.javaClass.simpleName} elapsed=${elapsed()}ms detail=${e.message.orEmpty().take(160)}")
            throw e
        } finally { connection.disconnect() }
    }

    fun localizeApiError(code: Int, rawDetail: String?): String {
        val detail = rawDetail.orEmpty().trim()
        val lower = detail.lowercase(Locale.US)
        return when {
            code == 402 || lower.contains("insufficient balance") || lower.contains("insufficient_quota") || lower.contains("exceeded your current quota") ->
                "Tài khoản không đủ số dư, vui lòng nạp tiền trên nền tảng nhà cung cấp dịch vụ rồi thử lại"
            code == 401 || code == 403 || lower.contains("invalid_api_key") || lower.contains("incorrect api key") || lower.contains("authentication fails") ->
                "API Key không hợp lệ hoặc không có quyền, vui lòng kiểm tra lại khóa đã nhập"
            code == 404 || lower.contains("model_not_found") || lower.contains("does not exist") ->
                "Địa chỉ API hoặc tên mô hình không tồn tại (HTTP $code), vui lòng kiểm tra địa chỉ API (như /v1) và tên mô hình"
            code == 429 || lower.contains("rate limit") || lower.contains("too many requests") ->
                "Yêu cầu quá thường xuyên hoặc bị giới hạn tần suất, vui lòng thử lại sau"
            code == 400 && (
                (lower.contains("messages.content.type") && lower.contains("'text'")) ||
                    (lower.contains("image_url") && (lower.contains("not support") || lower.contains("unknown variant") || lower.contains("invalid") || lower.contains("\u975e\u6cd5"))) ||
                    lower.contains("does not support image") ||
                    lower.contains("vision is not supported")
                ) ->
                "Mô hình đang chọn không hỗ trợ nhận diện hình ảnh, vui lòng đổi sang mô hình thị giác trong cài đặt AI hoặc tắt «Hỗ trợ nhận diện ảnh (chấm bài viết tay)»"
            lower.contains("context length") || lower.contains("maximum context") ||
                (lower.contains("token") && lower.contains("limit") && !lower.contains("max_tokens") && !lower.contains("max_completion_tokens")) ->
                "Nội dung đầu vào quá dài, vượt quá giới hạn xử lý một lần của mô hình, vui lòng rút gọn rồi thử lại"
            code in listOf(500, 502, 503, 504) || lower.contains("overloaded") || lower.contains("service unavailable") ->
                "Dịch vụ AI tạm thời bận (HTTP $code), vui lòng thử lại sau"
            else -> "Dịch vụ trả về lỗi (HTTP $code)" + if (detail.isNotEmpty()) ": ${detail.take(120)}" else ""
        }
    }

    /** Phân tích nội dung phản hồi chat/completions, phát hiện mô hình suy luận dùng cạn ngân sách đầu ra hoặc bị cắt độ dài để đưa ra gợi ý xử lý cụ thể. */
    fun extractChatReply(envelope: JSONObject): ChatReply {
        val choice = envelope.optJSONArray("choices")?.optJSONObject(0)
        val message = choice?.optJSONObject("message")
            ?: throw ApiError("Định dạng trả về không phải chat/completions")
        val finishReason = if (choice.isNull("finish_reason")) "" else choice.optString("finish_reason").trim()
        val content = if (message.isNull("content")) "" else message.optString("content").trim()
        val reasoning = listOf("reasoning_content", "reasoning").firstNotNullOfOrNull { key ->
            if (message.isNull(key)) null else message.optString(key).trim().takeIf { it.isNotEmpty() }
        }.orEmpty()
        if (content.isEmpty()) {
            if (finishReason.equals("length", ignoreCase = true) || reasoning.isNotEmpty()) {
                throw ApiError("Nội dung suy luận của mô hình quá dài, chưa xuất ra nội dung câu hỏi; vui lòng giảm số câu mỗi lần tạo hoặc đổi sang mô hình không suy luận")
            }
            throw ApiError("Mô hình trả về nội dung trống, vui lòng thử lại hoặc đổi mô hình")
        }
        if (finishReason.equals("length", ignoreCase = true) && !hasValidJsonObject(content)) {
            throw ApiError("Đầu ra của mô hình bị cắt do giới hạn độ dài, JSON không đầy đủ; vui lòng giảm số câu mỗi lần tạo hoặc đổi sang mô hình không suy luận")
        }
        return ChatReply(content, finishReason, reasoning.length)
    }

    fun chat(config: JSONObject, messages: JSONArray, maxTokens: Int, timeout: Int = 30000): String {
        val started = System.currentTimeMillis()
        val model = config.optString("model")
        val body = JSONObject().put("model", model).put("messages", messages)
            .put("temperature", validateTemperature(config.optDouble("temperature", 0.0)))
            .put("max_tokens", maxTokens).put("response_format", JSONObject().put("type", "json_object"))
        val url = chatUrl(config.getString("endpoint"))
        val key = config.optString("apiKey")
        var attempt = 0
        var envelope: JSONObject? = null
        while (envelope == null) {
            try {
                envelope = request(url, key, body, timeout)
            } catch (e: ApiError) {
                if (attempt >= 6) throw e
                val fallback = applyRequestFallback(body, e.message) ?: throw e
                attempt++
                Diag.info("AI", "chat ${hostOf(url)} retry#$attempt $fallback model=$model")
            }
        }
        val response = envelope ?: throw ApiError("Mô hình không trả về kết quả")
        val reply = try {
            extractChatReply(response)
        } catch (e: ApiError) {
            Diag.warn("AI", "chat ${hostOf(url)} unusable-reply model=$model elapsed=${System.currentTimeMillis() - started}ms detail=${e.message.orEmpty().take(120)}")
            throw e
        }
        Diag.info(
            "AI",
            "chat ok model=$model elapsed=${System.currentTimeMillis() - started}ms chars=${reply.content.length} reasoning=${reply.reasoningChars} finish=${reply.finishReason.ifEmpty { "none" }} retried=${attempt > 0}"
        )
        return reply.content
    }

    private fun JSONObject.nonBlankScalar(key: String): String {
        if (isNull(key)) return ""
        val value = opt(key) ?: return ""
        if (value is JSONObject || value is JSONArray) return ""
        return value.toString().trim()
    }

    fun extractErrorDetail(text: String): String {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return ""
        return try {
            val json = JSONObject(trimmed)
            val errorObj = json.optJSONObject("error")
            errorObj?.nonBlankScalar("message").orEmpty()
                .ifBlank { json.nonBlankScalar("message") }
                .ifBlank { json.nonBlankScalar("error") }
                .ifBlank {
                    errorObj?.let {
                        listOf(it.nonBlankScalar("type"), it.nonBlankScalar("code"))
                            .filter(String::isNotEmpty)
                            .distinct()
                            .joinToString(": ")
                    }.orEmpty()
                }
                .ifBlank { errorObj?.toString()?.takeIf { it != "{}" }?.take(160).orEmpty() }
                .ifBlank { trimmed.take(160) }
        } catch (_: Exception) {
            trimmed.take(160)
        }
    }

    private fun hasValidJsonObject(text: String): Boolean {
        val stripped = thinkBlockRe.replace(text, "").trim()
        for (match in fenceBlockRe.findAll(stripped)) {
            if (findFirstJsonObject(match.groupValues[1]) != null) return true
        }
        return findFirstJsonObject(stripped) != null
    }

    fun extractJson(text: String): JSONObject {
        val stripped = thinkBlockRe.replace(text, "").trim()
        for (match in fenceBlockRe.findAll(stripped)) {
            findFirstJsonObject(match.groupValues[1])?.let { return it }
        }
        findFirstJsonObject(stripped)?.let { return it }
        throw ApiError("Mô hình không trả về JSON đúng yêu cầu: " + stripped.ifEmpty { text }.take(80))
    }

    private fun findFirstJsonObject(input: String): JSONObject? {
        var pos = 0
        while (pos < input.length) {
            val start = input.indexOf('{', pos)
            if (start < 0) return null
            var depth = 0
            var inString = false
            var escaped = false
            var end = -1
            for (i in start until input.length) {
                val c = input[i]
                if (inString) {
                    if (escaped) {
                        escaped = false
                    } else if (c == '\\') {
                        escaped = true
                    } else if (c == '"') {
                        inString = false
                    }
                } else {
                    when (c) {
                        '"' -> inString = true
                        '{' -> depth++
                        '}' -> {
                            depth--
                            if (depth == 0) {
                                end = i
                                break
                            }
                        }
                    }
                }
            }
            if (end > start) {
                try {
                    return JSONObject(input.substring(start, end + 1))
                } catch (_: Exception) {
                    // Bỏ qua các đoạn ngoặc nhọn không phải JSON (như công thức LaTeX hoặc văn bản giải thích) để quét tiếp
                }
            }
            pos = start + 1
        }
        return null
    }

    /** Loại bỏ mọi trường ảnh Base64 nhúng trực tiếp trong JSON câu hỏi để tránh hàng trăm nghìn ký tự làm tràn prompt văn bản. */
    fun stripInlineQuestionMedia(question: JSONObject): JSONObject {
        val copy = JSONObject(question.toString())
        if (copy.optString("image").startsWith("data:image/", ignoreCase = true)) {
            copy.remove("image")
        }
        copy.optJSONArray("images")?.let { arr ->
            val kept = JSONArray()
            for (i in 0 until arr.length()) {
                val v = arr.optString(i)
                if (!v.startsWith("data:image/", ignoreCase = true)) kept.put(v)
            }
            if (kept.length() == 0) copy.remove("images") else copy.put("images", kept)
        }
        copy.optJSONArray("optionImages")?.let { arr ->
            val kept = JSONArray()
            var anyKept = false
            for (i in 0 until arr.length()) {
                val v = arr.optString(i)
                val clean = if (v.startsWith("data:image/", ignoreCase = true)) "" else v
                if (clean.isNotEmpty()) anyKept = true
                kept.put(clean)
            }
            if (!anyKept) copy.remove("optionImages") else copy.put("optionImages", kept)
        }
        return copy
    }
}
