package com.studyontv.tv

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GradingRequestFallbackTest {
    @Test
    fun keepsConfiguredTemperatureAndRetriesOtherNamedParameters() {
        val body = JSONObject()
            .put("model", "gpt-6-luna")
            .put("temperature", 0)
            .put("max_tokens", 200)
            .put("response_format", JSONObject().put("type", "json_object"))

        assertNull(
            GradingService.RequestFallback.apply(
                body,
                "Dịch vụ trả về lỗi (HTTP 400): Unsupported value: 'temperature' does not support 0 with this model. Only the default (1) value is supported."
            )
        )
        assertEquals(0, body.getInt("temperature"))
        assertTrue(body.has("response_format"))
        assertTrue(body.has("max_tokens"))

        assertEquals(
            "max_tokens → max_completion_tokens",
            GradingService.RequestFallback.apply(
                body,
                "Dịch vụ trả về lỗi (HTTP 400): Unsupported parameter: 'max_tokens'. Use 'max_completion_tokens' instead."
            )
        )
        assertFalse(body.has("max_tokens"))
        assertEquals(200, body.getInt("max_completion_tokens"))
    }

    @Test
    fun removesResponseFormatAndTopPOnlyWhenTheProviderReportsThoseFields() {
        val body = JSONObject()
            .put("response_format", JSONObject().put("type", "json_object"))
            .put("top_p", 1)

        assertEquals(
            "without response_format",
            GradingService.RequestFallback.apply(body, "HTTP 422: response_format is not supported")
        )
        assertFalse(body.has("response_format"))
        assertTrue(body.has("top_p"))

        assertEquals(
            "without top_p",
            GradingService.RequestFallback.apply(body, "HTTP 400: top_p is not supported by this model")
        )
        assertFalse(body.has("top_p"))
    }

    @Test
    fun doesNotRetryUnrelatedErrorsOrRepeatAnAlreadyRemovedField() {
        val body = JSONObject().put("model", "missing-model").put("temperature", 0)

        assertNull(GradingService.RequestFallback.apply(body, "Dịch vụ trả về lỗi (HTTP 400): model not found"))
        assertTrue(body.has("temperature"))
        assertNull(GradingService.RequestFallback.apply(body, "Dịch vụ trả về lỗi (HTTP 400): temperature is invalid"))
        assertNull(GradingService.RequestFallback.apply(body, "Dịch vụ trả về lỗi (HTTP 401): temperature is invalid"))
    }

    @Test
    fun validatesTemperatureInTheOpenAiCompatibleRange() {
        assertEquals(0.0, GradingService.validateTemperature(0.0), 0.0)
        assertEquals(1.0, GradingService.validateTemperature(1.0), 0.0)
        assertEquals(2.0, GradingService.validateTemperature(2.0), 0.0)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsTemperatureBelowZero() {
        GradingService.validateTemperature(-0.1)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsTemperatureAboveTwo() {
        GradingService.validateTemperature(2.1)
    }

    @Test
    fun extractsErrorDetailAcrossOpenAiOllamaAndPlainTextShapes() {
        val ollamaDetail = GradingService.extractErrorDetail("""{"error":"model_not_found"}""")
        assertEquals("model_not_found", ollamaDetail)
        assertTrue(GradingService.localizeApiError(400, ollamaDetail).contains("tên mô hình không tồn tại"))

        assertEquals("bad key", GradingService.extractErrorDetail("""{"message":"bad key"}"""))

        val nestedDetail = GradingService.extractErrorDetail("""{"error":{"message":"max_tokens unsupported"}}""")
        assertEquals("max_tokens unsupported", nestedDetail)
        val localized = GradingService.localizeApiError(400, nestedDetail)
        val body = JSONObject().put("max_tokens", 200)
        assertEquals("max_tokens → max_completion_tokens", GradingService.RequestFallback.apply(body, localized))

        assertEquals("400", GradingService.extractErrorDetail("""{"error":{"code":"400"}}"""))
        assertEquals(
            "bad_request: invalid_param",
            GradingService.extractErrorDetail("""{"error":{"code":"invalid_param","type":"bad_request"}}""")
        )
        assertEquals("502 Bad Gateway", GradingService.extractErrorDetail("  502 Bad Gateway  "))
        assertEquals("", GradingService.extractErrorDetail("   "))
        assertTrue(
            GradingService.localizeApiError(400, "messages.content.type is invalid, expected ['text']")
                .contains("không hỗ trợ nhận diện hình ảnh")
        )
    }

    @Test
    fun extractsJsonFromThinkBlocksMarkdownFencesAndSurroundingProse() {
        val withThink = "<think>Suy nghĩ chứa {1} công thức \\frac{1}{2}</think>\n{\"score\":85,\"feedback\":\"Khá tốt\"}"
        val parsedThink = GradingService.extractJson(withThink)
        assertEquals(85, parsedThink.getInt("score"))
        assertEquals("Khá tốt", parsedThink.getString("feedback"))

        val withFence = "Giải thích {x}:\n```json\n{\"score\":92,\"feedback\":\"Chứa \\\"}\\\" và {1}\"}\n```\nBổ sung {y}"
        val parsedFence = GradingService.extractJson(withFence)
        assertEquals(92, parsedFence.getInt("score"))
        assertEquals("Chứa \"}\" và {1}", parsedFence.getString("feedback"))

        val withProse = "Tập hợp {1, 2} kết quả như sau: {\"score\":88,\"feedback\":\"Chính xác\"} Ghi chú {done}"
        val parsedProse = GradingService.extractJson(withProse)
        assertEquals(88, parsedProse.getInt("score"))
        assertEquals("Chính xác", parsedProse.getString("feedback"))
    }

    @Test(expected = Exception::class)
    fun extractJsonRejectsTextWithoutValidJsonObject() {
        GradingService.extractJson("<think>{\"score\":100}</think> Chỉ có văn bản thường {not-json}")
    }

    @Test
    fun isPrivateAddressesRequiresAllResolvedIpsToBePrivate() {
        val loopback = java.net.InetAddress.getByAddress("localhost", byteArrayOf(127, 0, 0, 1))
        val lan = java.net.InetAddress.getByAddress("ollama.local", byteArrayOf(192.toByte(), 168.toByte(), 1, 10))
        val lan10 = java.net.InetAddress.getByAddress("10.0.0.2", byteArrayOf(10, 0, 0, 2))
        val publicWithLocalSuffix = java.net.InetAddress.getByAddress("evil.local", byteArrayOf(8, 8, 8, 8))

        assertTrue(GradingService.isPrivateAddresses(arrayOf(loopback)))
        assertTrue(GradingService.isPrivateAddresses(arrayOf(lan, lan10)))
        // Mixed private + public DNS records must be rejected.
        assertFalse(GradingService.isPrivateAddresses(arrayOf(lan, publicWithLocalSuffix)))
        // .local suffix resolving to a public IP must be rejected.
        assertFalse(GradingService.isPrivateAddresses(arrayOf(publicWithLocalSuffix)))
        // Empty resolution must be rejected.
        assertFalse(GradingService.isPrivateAddresses(emptyArray()))
    }

    @Test
    fun checkEndpointBlocksPublicUrlInLocalOnlyModeAndAllowsLanOllama() {
        var blocked = false
        try {
            GradingService.checkEndpoint("https://api.deepseek.com/v1", localOnly = true)
        } catch (e: IllegalArgumentException) {
            blocked = e.message.orEmpty().contains("Phiên bản riêng tư cục bộ")
        }
        assertTrue(blocked)

        val lanUrl = GradingService.checkEndpoint("http://192.168.1.10:11434/v1", localOnly = true)
        assertEquals("192.168.1.10", lanUrl.host)
    }

    @Test
    fun applyApiKeyMutationClearsBeforeApplyingNewApiKey() {
        val next = JSONObject().put("apiKey", "sk-old")
        // clearKey=true + new apiKey: clears old key first, keeps newly submitted apiKey.
        GradingService.applyApiKeyMutation(next, JSONObject().put("clearKey", true).put("apiKey", "  sk-new  "))
        assertEquals("sk-new", next.optString("apiKey"))

        // clearKey=true alone: removes apiKey.
        GradingService.applyApiKeyMutation(next, JSONObject().put("clearKey", true))
        assertFalse(next.has("apiKey"))
    }

    @Test
    fun clampsMaxTokensWhenProviderRejectsUpperBoundAndPreservesRenameFallback() {
        val deepseekBody = JSONObject().put("max_tokens", 16384)
        val localizedRange = GradingService.localizeApiError(
            400,
            "Invalid max_tokens value, the valid range of max_tokens is [1, 8192]"
        )
        assertEquals(
            "clamp max_tokens → 8192",
            GradingService.RequestFallback.apply(deepseekBody, localizedRange)
        )
        assertEquals(8192, deepseekBody.getInt("max_tokens"))

        val limitBody = JSONObject().put("max_tokens", 12000)
        val localizedLimit = GradingService.localizeApiError(
            400,
            "max_tokens exceeds limit of 4096"
        )
        assertTrue(localizedLimit.contains("HTTP 400"))
        assertEquals(
            "clamp max_tokens → 4096",
            GradingService.RequestFallback.apply(limitBody, localizedLimit)
        )
        assertEquals(4096, limitBody.getInt("max_tokens"))
        // Already at 4096 floor -> no infinite retry.
        assertNull(GradingService.RequestFallback.apply(limitBody, localizedLimit))
    }

    @Test
    fun extractChatReplyExplainsThinkingBudgetExhaustionAndLengthTruncation() {
        val thinkingOnly = JSONObject().put(
            "choices",
            org.json.JSONArray().put(
                JSONObject()
                    .put("finish_reason", "length")
                    .put(
                        "message",
                        JSONObject()
                            .put("content", "")
                            .put("reasoning_content", "Phân tích kiến thức trước rồi soạn mười câu...")
                    )
            )
        )
        var emptyErr = ""
        try {
            GradingService.extractChatReply(thinkingOnly)
        } catch (e: Exception) {
            emptyErr = e.message.orEmpty()
        }
        assertTrue(emptyErr.contains("suy luận của mô hình quá dài"))

        val truncatedJson = JSONObject().put(
            "choices",
            org.json.JSONArray().put(
                JSONObject()
                    .put("finish_reason", "length")
                    .put("message", JSONObject().put("content", "{\"items\":[{\"q\":\"Chưa viết xong"))
            )
        )
        var truncatedErr = ""
        try {
            GradingService.extractChatReply(truncatedJson)
        } catch (e: Exception) {
            truncatedErr = e.message.orEmpty()
        }
        assertTrue(truncatedErr.contains("bị cắt do giới hạn độ dài"))

        // Complete JSON even if finish_reason == length (trailing prose cut off) still succeeds.
        val completeWithLength = JSONObject().put(
            "choices",
            org.json.JSONArray().put(
                JSONObject()
                    .put("finish_reason", "length")
                    .put(
                        "message",
                        JSONObject()
                            .put("content", "{\"items\":[]}\nGhi chú bị cắt")
                            .put("reasoning_content", "Suy luận ngắn")
                    )
            )
        )
        val reply = GradingService.extractChatReply(completeWithLength)
        assertTrue(reply.content.startsWith("{\"items\":[]}"))
        assertEquals(13, reply.reasoningChars)
    }
}
