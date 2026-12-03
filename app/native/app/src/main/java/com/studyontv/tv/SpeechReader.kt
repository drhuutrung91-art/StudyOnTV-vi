package com.studyontv.tv

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.widget.Toast
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.util.Locale

/**
 * Activity và lớp phủ dùng chung một luồng đọc câu hỏi; khi đám mây thất bại sẽ báo nguyên nhân và lùi về giọng hệ thống.
 *
 * Có hai kênh báo trạng thái: `status()` (hàm bridge `speechStatus` kéo về) và callback `notice` (đẩy sang trang web qua SOTV_SPEECH_NOTICE).
 */
object SpeechReader {
    /** Danh sách mã ngôn ngữ nhận dạng giọng nói được hỗ trợ (ngoài danh sách sẽ hạ về ngôn ngữ mặc định). */
    private val RECOGNITION_LANGUAGES = listOf("vi-VN", "zh-CN", "zh-HK", "zh-TW", "en-US", "en-GB")
    /** Ngôn ngữ đọc có thể gắn cho từng câu hỏi; "" nghĩa là theo ngôn ngữ hệ thống của thiết bị. */
    val LANGUAGES = listOf("", "vi-VN", "zh-CN", "zh-HK", "zh-TW", "en-US", "en-GB")
    /** Danh sách ngôn ngữ được hỗ trợ cho nhận dạng giọng nói (ngoài whitelist sẽ hạ cấp, dùng cho assertion trong regression test) */
    val whitelist: List<String> get() = RECOGNITION_LANGUAGES
    /** Hai giọng đọc của DeepSeek (tổng hợp + chuyển giọng nói thành văn bản) */
    val DEEPSEEK_VOICES = listOf("stella", "tide")
    /** Luồng chuyển giọng nói thành văn bản: system dùng bộ nhận dạng hệ thống, deepseek tải lên DeepSeek, auto dùng DeepSeek nếu đã điền Key */
    val RECOGNIZE_MODES = listOf("system", "deepseek", "auto")
    /** Phạm vi nội dung tự động đọc: chỉ đề bài, đề bài và các lựa chọn, đề bài + lựa chọn + đáp án */
    val READ_SCOPES = listOf("question", "questionOptions", "questionOptionsAnswer")

    private val main by lazy { Handler(Looper.getMainLooper()) }
    @Volatile private var generation = 0
    private var system: TextToSpeech? = null
    private var ready = false
    private var pending: (() -> Unit)? = null
    /** Kết quả đọc / phát gần nhất, phục vụ bridge speechStatus và assertion trong regression test */
    @Volatile private var last: JSONObject? = null
    @Volatile private var speaking = false
    /** Thời điểm hoạt động đọc gần nhất (elapsedRealtime), tránh MediaPause.enforce nhận nhầm tiếng đọc của chính app thành video chạy nền */
    @Volatile private var lastSpokeAt = 0L
    /** Callback báo cáo của bridge (chỉ giữ trong suốt một lần đọc / phát, giải phóng trong stopNow để tránh giữ chặt WebView dài hạn) */
    private var notice: ((JSONObject) -> Unit)? = null
    private var cachedContext: Context? = null
    @Volatile private var currentText = ""
    @Volatile private var currentLanguage = ""
    /** Ghi đè tốc độ đọc cho một lần phát: câu hỏi nghe hiểu có thể chỉ định theo từng câu, -1 nghĩa là theo speechRate toàn cục */
    @Volatile private var currentRate = -1.0
    @Volatile private var lastUtteranceId = ""
    @Volatile private var retriedDefault = false
    @Volatile private var retriedSpeakError = false

    /** Các lỗi cần hiện Toast trực tiếp trên màn hình TV: những nguyên nhân phổ biến nhất khiến TV đời cũ bấm đọc mà không có tiếng */
    private val TOAST_REASONS = setOf("engine-unavailable", "language-unavailable", "language-check-failed", "utterance-error", "cloud-unavailable")
    private val SENTENCE_ENDS = ".!?;\n\u3002\uff01\uff1f\uff1b"

    internal fun markSpeaking(active: Boolean) {
        speaking = active
        lastSpokeAt = try { android.os.SystemClock.elapsedRealtime() } catch (_: Throwable) { 0L }
    }

    fun settings(store: LocalStore): JSONObject = SpeechSettings.settings(store)

    fun save(store: LocalStore, input: JSONObject): JSONObject =
        SpeechSettings.save(store, input) { CloudSpeechProviders.clearCaches() }

    /**
     * Đọc văn bản. `language` là ngôn ngữ câu hỏi; nếu engine không hỗ trợ sẽ lùi về ngôn ngữ mặc định của thiết bị, vẫn không được thì báo lỗi.
     * `rate` là tốc độ của lần đọc này (listenRate của câu hỏi nghe hiểu), -1 nghĩa là dùng tốc độ toàn cục trong cài đặt đọc.
     */
    fun read(context: Context, text: String, language: String = "", notice: ((JSONObject) -> Unit)? = null, rate: Double = -1.0) {
        if (text.isBlank()) return
        val app = context.applicationContext
        main.post {
            val config = try { JSONObject(DeviceRuntime.store.get("speech_settings", "{}")) } catch (_: Throwable) { JSONObject() }
            currentRate = if (rate.isFinite() && rate in 0.7..1.5) rate else -1.0
            if (currentRate > 0) config.put("speechRate", currentRate)
            val mode = config.optString("mode", "auto")
            val chosen = when {
                LocalOnlyGuard.enabled -> "system"
                mode == "auto" -> when {
                    deepseekKey(config).isNotEmpty() -> "deepseek"
                    config.optString("azureKey").isNotEmpty() -> "azure"
                    config.optString("aliyunSecret").isNotEmpty() -> "aliyun"
                    TtsProbe.defaultEngine(app).isNotEmpty() -> "system"
                    else -> "edge"
                }
                // Khi TV không có engine giọng nói tích hợp sẵn, nếu phụ huynh đã cấu hình DeepSeek Key trong "API mô hình", tự động dùng DeepSeek để đọc dự phòng
                mode == "system" && TtsProbe.defaultEngine(app).isEmpty() && deepseekKey(config).isNotEmpty() -> "deepseek"
                else -> mode
            }
            // TTS hệ thống dùng QUEUE_FLUSH để ghi đè lượt đọc cũ, tránh việc một số firmware khi gọi liên tiếp system.stop() + speak() âm thầm bỏ qua các câu sau
            stopNow(stopSystem = chosen != "system")
            val request = generation
            this.notice = notice
            cachedContext = app
            val clean = safeTruncate(text, 10000)
            val spoken = when (val override = config.optString("readLanguage").trim()) {
                "system" -> ""
                "" -> language
                else -> override
            }
            if (chosen == "system") systemRead(app, clean, spoken, request)
            else SpeechAudioPlayer.cloudPart(app, main, cloudChunks(clean, chosen), 0, spoken, config, chosen, request)
        }
    }

    private fun rateOf(config: JSONObject): Double {
        val raw = if (currentRate in 0.7..1.5) currentRate else config.optDouble("speechRate", 1.0)
        return raw.takeIf { it.isFinite() }?.coerceIn(0.7, 1.5) ?: 1.0
    }

    /** Phát âm thanh câu hỏi: khi thất bại sẽ ghi chẩn đoán + hiện Toast + báo lại cho frontend */
    fun playAudio(context: Context, url: String, notice: ((JSONObject) -> Unit)? = null) {
        val app = context.applicationContext
        if (!(url.startsWith("https://") || url.startsWith("http://"))) {
            recordFailure("audio", "unsupported-url", "", "", false, "Địa chỉ âm thanh không hợp lệ, không thể phát", notice)
            return
        }
        if (LocalOnlyGuard.enabled && !LocalOnlyGuard.isLocalUrl(url)) {
            recordFailure("audio", "local-only-blocked", "", "", false, "Phiên bản riêng tư cục bộ chỉ cho phép phát âm thanh trên máy này hoặc trong mạng LAN", notice)
            return
        }
        main.post {
            stopNow(); val request = generation
            this.notice = notice
            cachedContext = app
            SpeechAudioPlayer.playUrl(
                context = app,
                url = url,
                request = request,
                onDone = { notify(true, "audio", "done", "", "", false, "") },
                onFailed = { reason, message -> audioFailed(app, request, reason, message) }
            )
        }
    }

    fun stop() { main.post { stopNow() } }

    fun status(): JSONObject = last?.let { JSONObject(it.toString()) } ?: JSONObject()
        .put("ok", true).put("mode", "").put("requested", "").put("language", "").put("degraded", false)
        .put("reason", "idle").put("message", "").put("at", 0L)

    fun speaking(): Boolean = speaking

    /** Đang đọc hoặc vừa đọc xong (Android AudioManager.isMusicActive sau khi ngừng phát vẫn còn dư âm trạng thái 1-2 giây) */
    fun speakingRecently(graceMs: Long = 2500L): Boolean {
        if (speaking) return true
        val at = lastSpokeAt
        if (at <= 0L) return false
        val now = try { android.os.SystemClock.elapsedRealtime() } catch (_: Throwable) { return false }
        return now - at < graceMs
    }

    fun failureNotice(mode: String, reason: String, requested: String, language: String, degraded: Boolean, message: String): JSONObject =
        JSONObject().put("ok", false).put("mode", mode).put("requested", requested).put("language", language)
            .put("degraded", degraded).put("reason", reason).put("message", message).put("at", System.currentTimeMillis())

    /** Chuẩn hóa thẻ BCP47: bỏ phần mở rộng chữ viết để tránh một số TTS engine trả về LANG_MISSING_DATA */
    fun normalizeLanguageTag(raw: String): String {
        val tag = raw.trim()
        return when {
            tag.isEmpty() -> "vi-VN"
            tag == "vi" || tag.startsWith("vi-") -> "vi-VN"
            tag.startsWith("zh-Hans") || tag == "zh" || tag == "zh-CN" -> "zh-CN"
            tag.startsWith("zh-Hant-TW") || tag == "zh-TW" -> "zh-TW"
            tag.startsWith("zh-Hant-HK") || tag == "zh-HK" || tag.startsWith("zh-Hant-MO") -> "zh-HK"
            tag.startsWith("en-US") || tag == "en" -> "en-US"
            tag.startsWith("en-GB") || tag.startsWith("en-") -> "en-GB"
            else -> tag
        }
    }

    fun defaultLanguage(): String = normalizeLanguageTag(Locale.getDefault().toLanguageTag())

    data class LanguagePlan(val requested: String, val language: String, val accepted: Boolean, val degraded: Boolean, val reason: String)

    fun resolveLanguage(requested: String, fallback: String = defaultLanguage(), available: (String) -> Int?): LanguagePlan {
        val want = requested.trim()
        val primary = want.ifEmpty { fallback }
        val status = ask(available, primary)
        if (status == null || status >= TextToSpeech.LANG_AVAILABLE) return LanguagePlan(want, primary, true, false, "available")
        if (primary == fallback) return LanguagePlan(want, primary, false, true, "unavailable")
        val fallbackStatus = ask(available, fallback)
        if (fallbackStatus == null || fallbackStatus >= TextToSpeech.LANG_AVAILABLE) return LanguagePlan(want, fallback, true, true, "fallback")
        return LanguagePlan(want, primary, false, true, "unavailable")
    }

    private fun ask(available: (String) -> Int?, tag: String): Int? = try { available(tag) } catch (_: Exception) { null }

    fun recognitionLanguage(requested: String): String {
        val want = requested.trim()
        if (want.isEmpty()) return defaultLanguage().takeIf { it in RECOGNITION_LANGUAGES } ?: "vi-VN"
        if (want in RECOGNITION_LANGUAGES) return want
        val fallback = defaultLanguage().takeIf { it in RECOGNITION_LANGUAGES } ?: "vi-VN"
        Diag.warn("Speech", "recognition language $want not supported, degraded to $fallback")
        return fallback
    }

    internal fun currentGeneration(): Int = generation

    internal fun bumpGeneration(): Int {
        pending = null
        notice = null
        return ++generation
    }

    internal fun notify(
        ok: Boolean,
        mode: String,
        reason: String,
        requested: String,
        language: String,
        degraded: Boolean,
        message: String,
        request: Int? = null
    ) {
        if (request != null && request != generation) return
        val payload = failureNotice(mode, reason, requested, language, degraded, message).put("ok", ok)
        last = payload
        if (ok) return
        Diag.warn("Speech", "failed mode=$mode reason=$reason requested=${requested.ifEmpty { "-" }} used=${language.ifEmpty { "-" }} message=$message")
        if (reason in TOAST_REASONS) main.post {
            if (request != null && request != generation) return@post
            try { cachedContext?.let { Toast.makeText(it, message, Toast.LENGTH_LONG).show() } } catch (_: Exception) { }
        }
        val callback = notice ?: return
        val copy = JSONObject(payload.toString())
        main.post {
            if (request != null && request != generation) return@post
            try { callback(copy) } catch (_: Exception) { }
        }
    }

    private fun recordFailure(mode: String, reason: String, requested: String, language: String, degraded: Boolean, message: String, callback: ((JSONObject) -> Unit)?) {
        val payload = failureNotice(mode, reason, requested, language, degraded, message)
        last = payload
        Diag.warn("Speech", "failed mode=$mode reason=$reason requested=${requested.ifEmpty { "-" }} used=${language.ifEmpty { "-" }} message=$message")
        try { callback?.invoke(JSONObject(payload.toString())) } catch (_: Exception) { }
    }

    private fun audioFailed(context: Context, request: Int, reason: String, message: String) {
        if (request != generation) return
        markSpeaking(false)
        notify(false, "audio", reason, "", "", false, message)
        try { Toast.makeText(context, "Không thể phát âm thanh, vui lòng kiểm tra mạng hoặc chuyển sang đọc thành tiếng", Toast.LENGTH_SHORT).show() } catch (_: Exception) { }
    }

    private fun stopNow(stopSystem: Boolean = true) {
        generation++; pending = null
        if (stopSystem) system?.stop()
        SpeechAudioPlayer.stopNow()
        markSpeaking(false); currentText = ""; currentLanguage = ""; lastUtteranceId = ""; retriedDefault = false; retriedSpeakError = false
        notice = null
    }

    private val progress = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) { markSpeaking(true) }
        override fun onDone(utteranceId: String?) {
            if (utteranceId != lastUtteranceId) return
            markSpeaking(false); currentText = ""; currentLanguage = ""; lastUtteranceId = ""
        }
        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) = onError(utteranceId, TextToSpeech.ERROR)
        override fun onError(utteranceId: String?, errorCode: Int) {
            Diag.warn("Speech", "utterance error id=$utteranceId code=$errorCode language=${currentLanguage.ifEmpty { "-" }}")
            val request = utteranceId?.split("-")?.getOrNull(1)?.toIntOrNull() ?: return
            if (request != generation) return
            markSpeaking(false)
            val text = currentText; val context = cachedContext
            val fallback = defaultLanguage()
            if (!retriedDefault && context != null && text.isNotEmpty() && currentLanguage != fallback) {
                retriedDefault = true
                Diag.warn("Speech", "retry reading with default language $fallback (was ${currentLanguage.ifEmpty { "-" }})")
                main.post { speakSystem(context, text, fallback, request, "system") }
                return
            }
            notify(false, "system", "utterance-error", currentLanguage, currentLanguage, true,
                "Phát giọng nói hệ thống thất bại (code=$errorCode), bạn có thể đổi ngôn ngữ khác hoặc dùng giọng nói đám mây")
        }
    }

    internal fun fallbackToSystem(context: Context, text: String, language: String, request: Int, mode: String, cloudError: String = "") =
        systemRead(context, text, language, request, mode, cloudError)

    private fun systemRead(context: Context, text: String, language: String, request: Int, mode: String = "system", cloudError: String = "") {
        if (request != generation) return
        cachedContext = context.applicationContext
        val speak = { if (request == generation) speakSystem(context, text, language, request, mode, cloudError) }
        if (ready) speak()
        else {
            pending = speak
            if (system == null) system = TextToSpeech(context) { status ->
                main.post {
                    ready = status == TextToSpeech.SUCCESS
                    val action = pending; pending = null
                    if (ready) system?.setOnUtteranceProgressListener(progress)
                    else { system?.shutdown(); system = null; Diag.warn("Speech", "tts init failed status=$status") }
                    action?.invoke()
                }
            }
        }
    }

    private fun speakSystem(context: Context, text: String, language: String, request: Int, mode: String, cloudError: String = "") {
        val engine = system
        if (engine == null) {
            val msg = if (cloudError.isNotEmpty()) {
                "$cloudError (và thiết bị này không có giọng nói hệ thống tích hợp)"
            } else {
                "TV này không có giọng nói hệ thống tích hợp nên không thể đọc; phụ huynh có thể nhập DeepSeek Key trong mục «API mô hình» ở bảng quản trị để tự động dùng giọng nói đám mây"
            }
            notify(false, mode, if (cloudError.isNotEmpty()) "cloud-unavailable" else "engine-unavailable", language, "", cloudError.isNotEmpty(), msg)
            return
        }
        val plan = try {
            resolveLanguage(language) { tag -> try { engine.setLanguage(Locale.forLanguageTag(tag)) } catch (_: Exception) { null } }
        } catch (e: Exception) {
            Diag.warn("Speech", "setLanguage failed ${e.javaClass.simpleName}: ${e.message.orEmpty().take(120)}")
            notify(false, mode, "language-check-failed", language, "", false, cloudError.ifEmpty { "Giọng nói hệ thống không khả dụng (${e.javaClass.simpleName})" })
            return
        }
        if (plan.reason == "fallback") Diag.info("Speech", "language ${plan.requested} unavailable, fell back to ${plan.language}")
        if (!plan.accepted) {
            val msg = if (cloudError.isNotEmpty()) {
                "$cloudError (và giọng nói hệ thống không hỗ trợ ${plan.requested})"
            } else {
                "Giọng nói hệ thống của thiết bị này không hỗ trợ ${plan.requested}, hãy cài thêm gói giọng nói hoặc cấu hình giọng nói DeepSeek rồi thử lại"
            }
            notify(false, mode, if (cloudError.isNotEmpty()) "cloud-unavailable" else "language-unavailable", plan.requested, plan.language, true, msg)
            return
        }
        val route = SpeechAudioPlayer.routeFor(context)
        try { engine.setAudioAttributes(route.attributes) } catch (_: Exception) { }
        val speakParams = if (route.gain < 0.999f) {
            android.os.Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, route.gain) }
        } else null
        try { engine.setSpeechRate(rateOf(currentSettings()).toFloat()) } catch (_: Exception) { }
        currentText = text; currentLanguage = plan.language
        if (plan.degraded) retriedDefault = true
        // Gom theo câu tới tối đa 180 ký tự rồi xếp hàng đọc, tránh TTS tích hợp trên TV bị cắt ngang khi đọc câu dài
        val max = minOf(180, TextToSpeech.getMaxSpeechInputLength())
        val parts = packedSentences(text, max).ifEmpty { listOf(text) }
        lastUtteranceId = "sotv-$request-${parts.size - 1}"
        parts.forEachIndexed { index, part ->
            val rc = engine.speak(part, if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, speakParams, "sotv-$request-$index")
            if (rc == TextToSpeech.ERROR) {
                Diag.warn("Speech", "engine.speak returned ERROR on part $index, reinitializing TTS")
                try { engine.shutdown() } catch (_: Exception) { }
                system = null; ready = false
                if (!retriedSpeakError) {
                    retriedSpeakError = true
                    systemRead(context, text, language, request, mode, cloudError)
                } else {
                    notify(false, mode, "speak-error", plan.requested, plan.language, plan.degraded,
                        "Trình đọc giọng nói hệ thống không phản hồi, vui lòng thử lại hoặc chuyển sang giọng nói đám mây")
                }
                return
            }
        }
        markSpeaking(true)
        notify(true, mode, if (plan.degraded) "language-fallback" else "ok", plan.requested.ifEmpty { plan.language }, plan.language, plan.degraded, "")
    }

    private fun currentSettings(): JSONObject = try { JSONObject(DeviceRuntime.store.get("speech_settings", "{}")) } catch (_: Exception) { JSONObject() }

    internal fun safeTruncate(text: String, maxChars: Int): String {
        if (maxChars <= 0) return ""
        if (text.length <= maxChars) return text
        var end = maxChars
        if (end > 0 && Character.isHighSurrogate(text[end - 1])) end--
        return text.substring(0, end)
    }

    internal fun chunkCodePointSafe(text: String, limit: Int): List<String> {
        if (text.isEmpty() || limit <= 0) return if (text.isEmpty()) emptyList() else listOf(text)
        val out = ArrayList<String>()
        var pos = 0
        while (pos < text.length) {
            var end = minOf(pos + limit, text.length)
            if (end < text.length && end > pos &&
                Character.isHighSurrogate(text[end - 1]) && Character.isLowSurrogate(text[end])
            ) {
                if (end - 1 > pos) end-- else end++
            }
            out.add(text.substring(pos, end))
            pos = end
        }
        return out
    }

    fun cloudChunks(text: String, mode: String = "azure"): List<String> =
        if (mode == "deepseek") packedSentences(text, 400) else chunkCodePointSafe(text, 150)

    private fun packedSentences(text: String, limit: Int): List<String> {
        val pieces = ArrayList<String>(); val current = StringBuilder()
        fun flush() { val piece = current.toString().trim(); if (piece.isNotEmpty()) pieces.add(piece); current.setLength(0) }
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            if (Character.isHighSurrogate(ch) && i + 1 < text.length && Character.isLowSurrogate(text[i + 1])) {
                current.append(ch).append(text[i + 1])
                i += 2
                if (current.length >= limit) flush()
            } else {
                current.append(ch)
                i++
                if (ch in SENTENCE_ENDS || current.length >= limit) flush()
            }
        }
        flush()
        val packed = ArrayList<String>(); val buffer = StringBuilder()
        for (piece in pieces) {
            if (buffer.isNotEmpty() && buffer.length + piece.length > limit) { packed.add(buffer.toString()); buffer.setLength(0) }
            buffer.append(piece)
        }
        if (buffer.isNotEmpty()) packed.add(buffer.toString())
        return packed.ifEmpty { listOf(text) }
    }

    internal fun resolveDeepseekKey(config: JSONObject, gradingJsonProvider: () -> String): String =
        SpeechSettings.resolveDeepseekKey(config, gradingJsonProvider)
    fun deepseekKey(config: JSONObject = currentSettings(), store: LocalStore? = null): String =
        SpeechSettings.deepseekKey(config, store)
    internal fun resolveRecognizeKey(localOnly: Boolean, speechJson: String, gradingJsonProvider: () -> String): String =
        SpeechSettings.resolveRecognizeKey(localOnly, speechJson, gradingJsonProvider)
    fun recognizeKey(store: LocalStore): String = SpeechSettings.recognizeKey(store)
    internal fun applySpeechKeyMutations(next: JSONObject, input: JSONObject) =
        SpeechSettings.applySpeechKeyMutations(next, input)

    internal fun requireCloudHttpAllowed(what: String, localOnly: Boolean = LocalOnlyGuard.enabled) =
        CloudSpeechProviders.requireCloudHttpAllowed(what, localOnly)
    internal fun openCloudConnection(url: String, what: String, localOnly: Boolean = LocalOnlyGuard.enabled): HttpURLConnection =
        CloudSpeechProviders.openCloudConnection(url, what, localOnly)
    internal fun formatDeepSeekError(what: String, code: Int, rawDetail: String?): String =
        CloudSpeechProviders.formatDeepSeekError(what, code, rawDetail)
    fun transcribe(key: String, wav: ByteArray): String = CloudSpeechProviders.transcribe(key, wav)
    internal fun isValidCachedAudio(mode: String, bytes: ByteArray): Boolean =
        CloudSpeechProviders.isValidCachedAudio(mode, bytes)
    internal fun readDiskCacheFromDir(dir: File, mode: String, cacheKey: String): ByteArray? =
        CloudSpeechProviders.readDiskCacheFromDir(dir, mode, cacheKey)
    internal fun writeDiskCacheToDir(dir: File, cacheKey: String, bytes: ByteArray) =
        CloudSpeechProviders.writeDiskCacheToDir(dir, cacheKey, bytes)
    internal fun synthWithCacheCore(cacheDir: File, mode: String, cacheKey: String, synthesize: () -> ByteArray): ByteArray =
        CloudSpeechProviders.synthWithCacheCore(cacheDir, mode, cacheKey, synthesize)

    internal fun validatePcmBufferSize(minBytes: Int): Int = SpeechAudioPlayer.validatePcmBufferSize(minBytes)
    internal fun validateAudioTrackState(state: Int) = SpeechAudioPlayer.validateAudioTrackState(state)
    internal fun validatePcmWrite(written: Int, isCurrent: Boolean): Int = SpeechAudioPlayer.validatePcmWrite(written, isCurrent)
}
