package com.studyontv.tv

import android.content.Context
import android.speech.tts.TextToSpeech
import org.json.JSONObject

/**
 * Hồi quy #106 / #87 / #81: không trả lại khóa AI, hạ cấp ngôn ngữ đọc, cấu trúc báo cáo lỗi đọc/âm thanh.
 *
 * Chỉ kiểm tra logic thuần túy: không kết nối mạng, không giả mạo engine TTS (có hay không có engine thật đều chỉ khẳng định "lỗi được bắt lại, không ném ngoại lệ").
 */
object AiTtsRegression {
    fun run(context: Context) {
        val grading = gradingSettings(context)
        speechSettings(grading)
        grading.close()
        context.deleteDatabase("ai-tts-regression.db")
        languageFallback()
        wavParsing()
        failureNotice(context)
        ttsProbe(context)
    }

    /**
     * Đọc DeepSeek trả về WAV: MediaPlayer trên thiết bị Huawei không phát được (Prepare failed status=0x1),
     * chuyển sang tự phân tích PCM đưa cho AudioTrack. Ở đây khẳng định trình phân tích nhận WAV chuẩn,
     * chấp nhận chunk đi kèm, từ chối dữ liệu không phải âm thanh.
     */
    private fun wavParsing() {
        fun wav(rate: Int, channels: Int, bits: Int, frames: Int, extraChunk: Boolean = false): ByteArray {
            val dataSize = frames * channels * bits / 8
            val out = java.io.ByteArrayOutputStream()
            fun le32(v: Int) { out.write(v and 0xFF); out.write(v shr 8 and 0xFF); out.write(v shr 16 and 0xFF); out.write(v shr 24 and 0xFF) }
            fun le16(v: Int) { out.write(v and 0xFF); out.write(v shr 8 and 0xFF) }
            out.write("RIFF".toByteArray()); le32(36 + dataSize); out.write("WAVE".toByteArray())
            if (extraChunk) { out.write("LIST".toByteArray()); le32(4); out.write(byteArrayOf(1, 2, 3, 4)) }
            out.write("fmt ".toByteArray()); le32(16); le16(1); le16(channels); le32(rate)
            le32(rate * channels * bits / 8); le16(channels * bits / 8); le16(bits)
            out.write("data".toByteArray()); le32(dataSize); out.write(ByteArray(dataSize))
            return out.toByteArray()
        }

        val mono = WavAudio.parse(wav(16000, 1, 16, 800))
        check(mono != null) { "WAV PCM 16-bit chuẩn phải phân tích được" }
        check(mono!!.sampleRate == 16000 && mono.channels == 1 && mono.bitsPerSample == 16)
        check(mono.frames == 800L && mono.data.size == 1600) { "Số frame / độ dài PCM phải tính đúng theo số kênh và độ sâu bit" }

        val stereo = WavAudio.parse(wav(24000, 2, 16, 120, extraChunk = true))
        check(stereo != null && stereo.channels == 2 && stereo.frames == 120L) { "WAV có chunk phụ như LIST cũng phải phân tích được" }

        check(WavAudio.parse(wav(16000, 1, 8, 100)) == null) { "PCM không phải 16-bit giao cho MediaPlayer, không tự phát" }
        check(WavAudio.parse(wav(16000, 1, 16, 0)) == null) { "Khi không có dữ liệu âm thanh không được coi là phát được" }
        check(WavAudio.parse("{\"error\":\"insufficient balance\"}".toByteArray()) == null)
        check(!WavAudio.isWave("{\"error\":\"x\"}".toByteArray())) { "Nội dung lỗi JSON không được coi là âm thanh" }
        check(WavAudio.isWave(wav(16000, 1, 16, 10)))
    }

    /** #128: Thăm dò engine dù có hay không đều phải trả về kết quả đọc được, trả về đúng hạn timeout, không ném ngoại lệ */
    private fun ttsProbe(context: Context) {
        // probe phụ thuộc khởi tạo trên luồng chính + latch, gọi trực tiếp trên luồng chính sẽ bị deadlock
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) return
        val engines = TtsProbe.installedEngines(context)
        check(engines.length() >= 0)
        val started = System.currentTimeMillis()
        val result = TtsProbe.probe(context, "zh-Hans-CN", 1500)
        check(System.currentTimeMillis() - started < 6000) { "Thăm dò phải trả về theo đúng timeout" }
        check(result.has("ok") && result.has("langStatus")) { "Cấu trúc kết quả thăm dò không đầy đủ: $result" }
        check(result.getString("hint").isNotBlank()) { "Kết quả thăm dò phải kèm giải thích đọc được" }
        check(result.getString("language") == "zh-CN") { "Nhãn ngôn ngữ thăm dò phải được chuẩn hóa" }
    }

    /** #106: Không trả lại Key, để trống giữ Key cũ, clearKey có hiệu lực, kiểm tra chế độ AI và giới hạn http */
    private fun gradingSettings(context: Context): LocalStore {
        val name = "ai-tts-regression.db"
        context.deleteDatabase(name)
        val store = LocalStore(context, name)
        val defaults = GradingService.settings(store)
        check(!defaults.has("apiKey")) { "GET /api/grading không được trả lại API Key" }
        check(!defaults.getBoolean("hasKey") && defaults.getString("mode") == "manual")

        val saved = GradingService.save(store, JSONObject().put("mode", "ai").put("provider", "custom")
            .put("endpoint", "https://api.example.test/v1").put("model", "demo-model")
            .put("apiKey", "sk-secret-value").put("passScore", 70))
        check(!saved.has("apiKey")) { "Giá trị trả về của save không được chứa Key" }
        check(saved.getBoolean("hasKey"))
        check(saved.getInt("passScore") == 70)
        check(saved.getString("chatUrl") == "https://api.example.test/v1/chat/completions")
        check(!saved.toString().contains("sk-secret-value")) { "Bất kỳ JSON nào trả cho bảng điều khiển đều không được chứa Key" }
        check(JSONObject(store.get("grading_settings", "{}")).getString("apiKey") == "sk-secret-value")

        // Để trống khóa trong biểu mẫu nghĩa là giữ nguyên giá trị cũ
        val kept = GradingService.save(store, JSONObject().put("model", "demo-model-2").put("apiKey", "   "))
        check(kept.getString("model") == "demo-model-2")
        check(!kept.has("apiKey") && kept.getBoolean("hasKey"))
        check(JSONObject(store.get("grading_settings", "{}")).getString("apiKey") == "sk-secret-value") { "Key toàn khoảng trắng phải giữ lại giá trị cũ" }

        // clearKey thực sự xóa sạch
        val cleared = GradingService.save(store, JSONObject().put("mode", "manual").put("clearKey", true))
        check(!cleared.getBoolean("hasKey") && !cleared.has("apiKey"))
        check(!JSONObject(store.get("grading_settings", "{}")).has("apiKey")) { "Sau clearKey trong bộ nhớ cũng không được còn Key" }
        check(!cleared.toString().contains("sk-secret-value"))

        // Chế độ AI thiếu Key (mạng công cộng) phải từ chối và không ghi
        try {
            GradingService.save(store, JSONObject().put("mode", "ai").put("endpoint", "https://api.example.test/v1").put("model", "m"))
            error("Chế độ AI không có Key phải bị từ chối")
        } catch (_: IllegalArgumentException) { }
        check(JSONObject(store.get("grading_settings", "{}")).getString("mode") == "manual")

        // http mạng nội bộ (mô hình cục bộ) cho phép không dùng Key
        val local = GradingService.save(store, JSONObject().put("mode", "ai").put("provider", "ollama")
            .put("endpoint", "http://127.0.0.1:11434/v1").put("model", "qwen2.5:7b").put("passScore", 60))
        check(!local.getBoolean("hasKey")) { "Mô hình mạng nội bộ không cần Key" }
        check(local.getString("chatUrl") == "http://127.0.0.1:11434/v1/chat/completions")

        // http mạng công cộng bắt buộc từ chối (Key không được truyền rõ trên Internet)
        try {
            GradingService.save(store, JSONObject().put("endpoint", "http://api.example.test/v1"))
            error("Địa chỉ http công cộng phải bị từ chối")
        } catch (_: IllegalArgumentException) { }
        // Phạm vi điểm đạt
        try {
            GradingService.save(store, JSONObject().put("passScore", 101))
            error("Điểm đạt vượt phạm vi phải bị từ chối")
        } catch (_: IllegalArgumentException) { }
        check(GradingService.save(store, JSONObject()).getInt("passScore") == 60)
        return store
    }

    /** Tái sử dụng ngữ nghĩa SpeechReader Key đã được FeatureRegression kiểm tra, ở đây chỉ bổ sung "không trả lại Key" và kiểm tra định tuyến */
    private fun speechSettings(store: LocalStore) {
        SpeechReader.save(store, JSONObject().put("mode", "system").put("azureKey", "azure-secret"))
        val settings = SpeechReader.settings(store)
        check(!settings.has("azureKey") && settings.getBoolean("azureKeySet")) { "speech settings không được trả lại Key" }
        check(!settings.toString().contains("azure-secret"))
        // Để trống để giữ nguyên
        SpeechReader.save(store, JSONObject().put("mode", "azure").put("azureKey", ""))
        check(JSONObject(store.get("speech_settings", "{}")).getString("azureKey") == "azure-secret")
        check(SpeechReader.recognitionLanguage("zh-HK") == "zh-HK") { "Câu hỏi tiếng Quảng Đông nhận dạng theo tiếng Quảng Đông (#126)" }
        check(SpeechReader.recognitionLanguage("ja-JP") in SpeechReader.whitelist) { "Ngôn ngữ ngoài danh sách cho phép phải hạ cấp về ngôn ngữ trong danh sách" }
        // Nội dung đọc: cài đặt cũ chưa có trường này mặc định "chỉ đọc đề bài", giá trị không hợp lệ không được lưu
        check(SpeechReader.settings(store).getString("readScope") == "question") { "Khi chưa thiết lập nội dung đọc mặc định chỉ đọc đề bài" }
        SpeechReader.save(store, JSONObject().put("mode", "system").put("readScope", "questionOptionsAnswer"))
        check(SpeechReader.settings(store).getString("readScope") == "questionOptionsAnswer") { "Nội dung đọc phải lưu được" }
        check(runCatching { SpeechReader.save(store, JSONObject().put("mode", "system").put("readScope", "all")) }.isFailure) { "Nội dung đọc không xác định phải bị từ chối" }
        check(SpeechReader.settings(store).getString("readScope") == "questionOptionsAnswer") { "Sau khi từ chối không được thay đổi giá trị đã lưu" }
    }

    /** Hạ cấp ngôn ngữ: khi thiếu/không hỗ trợ sẽ hạ về ngôn ngữ mặc định và đánh dấu degraded, cả hai đều lỗi thì không ném ngoại lệ */
    private fun languageFallback() {
        check(SpeechReader.recognitionLanguage("zh-CN") == "zh-CN")
        check(SpeechReader.recognitionLanguage("en-GB") == "en-GB")
        check(SpeechReader.recognitionLanguage("") in SpeechReader.whitelist) { "Câu hỏi không gắn ngôn ngữ nhận dạng theo ngôn ngữ trong danh sách cho phép" }
        check(SpeechReader.recognitionLanguage("").let { it == SpeechReader.defaultLanguage() || it == "zh-CN" }) { "Khi ngôn ngữ hệ thống nằm trong danh sách cho phép thì theo hệ thống (hệ thống tiếng Quảng Đông / Phồn thể không ép chuyển về Quan thoại nữa)" }
        check(SpeechReader.recognitionLanguage("ja-JP") != "ja-JP") { "Ngôn ngữ ngoài danh sách cho phép không được dùng âm thầm nguyên trạng" }

        val missing = SpeechReader.resolveLanguage("ja-JP", "zh-CN") {
            if (it == "ja-JP") TextToSpeech.LANG_MISSING_DATA else TextToSpeech.LANG_AVAILABLE
        }
        check(missing.accepted && missing.degraded) { "LANG_MISSING_DATA phải hạ cấp và đánh dấu degraded" }
        check(missing.requested == "ja-JP" && missing.language == "zh-CN" && missing.reason == "fallback")

        val unsupported = SpeechReader.resolveLanguage("xx-XX", "en-US") {
            if (it == "xx-XX") TextToSpeech.LANG_NOT_SUPPORTED else TextToSpeech.LANG_COUNTRY_AVAILABLE
        }
        check(unsupported.accepted && unsupported.degraded && unsupported.language == "en-US")

        val ok = SpeechReader.resolveLanguage("zh-CN", "en-US") { TextToSpeech.LANG_COUNTRY_VAR_AVAILABLE }
        check(ok.accepted && !ok.degraded && ok.language == "zh-CN" && ok.reason == "available")

        val none = SpeechReader.resolveLanguage("ja-JP", "ko-KR") { TextToSpeech.LANG_NOT_SUPPORTED }
        check(!none.accepted && none.degraded && none.reason == "unavailable") { "Khi cả hai ngôn ngữ đều không khả dụng phải báo thất bại rõ ràng" }

        val blank = SpeechReader.resolveLanguage("", "zh-CN") { TextToSpeech.LANG_AVAILABLE }
        check(blank.accepted && !blank.degraded && blank.language == "zh-CN") { "Ngôn ngữ trống dùng trực tiếp ngôn ngữ mặc định, không tính là hạ cấp" }

        val unknown = SpeechReader.resolveLanguage("ja-JP", "zh-CN") { null }
        check(unknown.accepted && !unknown.degraded) { "Khi engine chưa sẵn sàng (không xác định được) không được báo nhầm hạ cấp" }

        // Engine bị thu hồi / setLanguage ném ngoại lệ: phải được bắt lại, không ném ra quy trình đọc
        val broken = SpeechReader.resolveLanguage("ja-JP", "zh-CN") { throw IllegalStateException("engine gone") }
        check(broken.accepted && !broken.degraded)

        // #128: Nhãn BCP47 có phần mở rộng chữ viết phải chuẩn hóa, nếu không một số engine trả thẳng LANG_MISSING_DATA (có gói giọng nói cũng không đọc được)
        check(SpeechReader.normalizeLanguageTag("zh-Hans-CN") == "zh-CN")
        check(SpeechReader.normalizeLanguageTag("zh-Hans") == "zh-CN")
        check(SpeechReader.normalizeLanguageTag("zh-Hant-TW") == "zh-TW")
        check(SpeechReader.normalizeLanguageTag("zh-Hant-HK") == "zh-HK")
        check(SpeechReader.normalizeLanguageTag("en") == "en-US")
        check(SpeechReader.normalizeLanguageTag("en-AU") == "en-GB")
        check(SpeechReader.normalizeLanguageTag("ja-JP") == "ja-JP") { "Ngôn ngữ khác giữ nguyên" }
        check(SpeechReader.normalizeLanguageTag("") == "zh-CN")

        val default = SpeechReader.defaultLanguage()
        check(default.isNotBlank()) { "Ngôn ngữ mặc định của thiết bị phải đọc được" }
        check(default == SpeechReader.normalizeLanguageTag(default)) { "Ngôn ngữ mặc định phải là nhãn đã chuẩn hóa" }
        check(SpeechReader.resolveLanguage("ja-JP") { tag -> if (tag == default) TextToSpeech.LANG_AVAILABLE else TextToSpeech.LANG_NOT_SUPPORTED }.language == default)
    }

    /** Đọc/phát chạy bất đồng bộ qua main.post: thăm dò chờ trạng thái thay đổi ngoài luồng chính */
    private fun waitFor(timeoutMs: Long, condition: () -> Boolean): Boolean {
        val until = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < until) {
            if (condition()) return true
            Thread.sleep(150)
        }
        return condition()
    }

    /** Cấu trúc thông tin lỗi (cả phương thức cầu nối speechStatus / SOTV_SPEECH_NOTICE đều dùng) + không sập khi thiếu engine */
    private fun failureNotice(context: Context) {
        // Trên thiết bị có thể còn lưu cài đặt đọc đám mây (đã thử thủ công DeepSeek): nhánh hạ cấp ngôn ngữ này phải cố định dùng engine hệ thống,
        // nếu không xx-XX sẽ bị gửi lên đám mây tổng hợp, lẫn các lỗi kiểu 401 không liên quan tới #87.
        runCatching { SpeechReader.save(DeviceRuntime.store, JSONObject().put("mode", "system")) }
        val notice = SpeechReader.failureNotice("system", "language-unavailable", "ja-JP", "", true, "Giọng nói hệ thống của thiết bị này không hỗ trợ ja-JP")
        check(!notice.getBoolean("ok"))
        check(notice.getString("reason") == "language-unavailable")
        check(notice.getString("requested") == "ja-JP")
        check(notice.getBoolean("degraded") && notice.getString("message").contains("ja-JP"))
        check(notice.getLong("at") > 0)
        for (key in listOf("ok", "mode", "requested", "language", "degraded", "reason", "message", "at")) check(notice.has(key)) { "Cấu trúc lỗi thiếu trường $key" }
        check(JSONObject(notice.toString()).getString("reason") == "language-unavailable") { "Cấu trúc phải tuần tự hóa trực tiếp qua cầu nối được" }

        val idle = SpeechReader.status()
        check(idle.getBoolean("ok") && idle.getString("reason") == "idle")
        check(idle.has("language") && idle.has("degraded") && idle.has("mode"))

        // Địa chỉ âm thanh không hợp lệ: báo đồng bộ (không im lặng, không ném ngoại lệ)
        SpeechReader.playAudio(context, "ftp://example.test/a.mp3")
        val failed = SpeechReader.status()
        check(!failed.getBoolean("ok")) { "playAudio thất bại phải báo lại" }
        check(failed.getString("reason") == "unsupported-url")
        check(failed.getString("mode") == "audio")

        // Báo cáo dạng callback: cầu nối nhận đúng cùng một cấu trúc
        var pushed: JSONObject? = null
        SpeechReader.playAudio(context, "file:///no/such.mp3") { pushed = it }
        check(pushed != null && !pushed!!.getBoolean("ok")) { "Callback của cầu nối phải nhận được thông tin lỗi" }
        check(pushed!!.getString("reason") == "unsupported-url")

        // Ghi chú: setOnErrorListener của MediaPlayer đi cùng một luồng audioFailed()/notify(mode=audio),
        // cấu trúc đã được khẳng định ở trên; trên trình giả lập MediaHTTP sẽ chặn hơn chục giây (không có máy chủ mp3 thật), ở đây không giả lập máy chủ âm thanh.

        // Văn bản rỗng: no-op, không đổi trạng thái cũng không ném ngoại lệ
        val audioStatus = SpeechReader.status().toString()
        SpeechReader.read(context, "   ", "zh-CN")
        Thread.sleep(200)
        check(SpeechReader.status().toString() == audioStatus) { "Đọc văn bản rỗng không được làm đổi trạng thái" }

        // Engine thật có thể có hoặc không: chỉ yêu cầu "lỗi được bắt lại và không ném ngoại lệ"
        try {
            SpeechReader.read(context, "Kiểm tra đọc", "ja-JP")
            SpeechReader.read(context, "test reading", "en-GB")
            SpeechReader.stop()
        } catch (e: Throwable) {
            error("Lỗi khi đọc phải được bắt lại, không được ném ra bên gọi: ${e.javaClass.simpleName}: ${e.message}")
        }
        // Trạng thái phải là JSON đọc được (dù có engine hay không)
        check(SpeechReader.status().has("reason"))
        check(SpeechReader.defaultLanguage().isNotBlank())

        // #87: Khi ngôn ngữ chắc chắn không được hỗ trợ phải có trạng thái rõ ràng (hạ cấp hoặc thất bại), không được im lặng
        val before = SpeechReader.status().optLong("at")
        SpeechReader.read(context, "Kiểm tra hạ cấp ngôn ngữ", "xx-XX")
        val changed = waitFor(12000) { SpeechReader.status().optLong("at") != before }
        if (!changed) {
            // Thiết bị này trong 12 giây chưa khởi động xong TTS engine: ít nhất không được sập, trạng thái vẫn đọc được
            check(SpeechReader.status().has("reason")) { "Khi engine chưa sẵn sàng thì trạng thái vẫn phải đọc được" }
        } else {
            val status = SpeechReader.status()
            val reason = status.getString("reason")
            check(reason != "idle") { "Sau khi đọc xong phải có trạng thái rõ ràng: $status" }
            if (reason == "engine-unavailable") {
                // Máy không có TTS engine: lỗi phải được bắt và ghi thành thông báo đọc được
                check(!status.getBoolean("ok") && status.getString("message").isNotEmpty()) { "Thiếu engine phải báo lỗi: $status" }
            } else {
                check(reason in setOf("language-fallback", "language-unavailable", "utterance-error")) {
                    "xx-XX không được hỗ trợ phải đánh dấu hạ cấp, thực tế reason=$reason ($status)"
                }
                check(status.getBoolean("degraded")) { "Hạ cấp ngôn ngữ phải đánh dấu degraded=true: $status" }
                check(status.getString("requested").isNotEmpty()) { "Phải giữ lại ngôn ngữ đã yêu cầu để tiện tra soát: $status" }
                if (!status.getBoolean("ok")) check(status.getString("message").isNotEmpty()) { "Thất bại phải kèm thông báo đọc được: $status" }
            }
        }
        SpeechReader.stop()
    }
}
