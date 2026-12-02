package com.studyontv.tv

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Kiểm tra engine TTS cục bộ (#128: bấm đọc trên TV nhưng không có tiếng).
 *
 * Chỉ chạy một lần khi phụ huynh bấm "Kiểm tra giọng nói cục bộ" trên bảng điều khiển, để phân biệt ba trường hợp:
 *   - Hoàn toàn chưa cài engine TTS (danh sách engine rỗng)
 *   - Có engine nhưng thiếu gói ngôn ngữ (setLanguage trả về LANG_MISSING_DATA)
 *   - Engine không hỗ trợ ngôn ngữ này (LANG_NOT_SUPPORTED)
 * Đưa ra gợi ý và bước tiếp theo khác nhau cho từng trường hợp, thay vì chỉ báo một câu "Không có giọng nói cục bộ".
 *
 * Lưu ý: TextToSpeech bắt buộc phải khởi tạo trên luồng có Looper, nếu không callback khởi tạo sẽ không bao giờ tới;
 * ở đây post thống nhất lên main thread để khởi tạo, luồng gọi dùng latch chờ kết quả.
 */
object TtsProbe {
    const val TIMEOUT_MS = 3000L
    /** langStatus khi khởi tạo thất bại hoặc quá thời gian, tách biệt với các số âm LANG_* của TextToSpeech */
    const val STATUS_INIT_FAILED = -99

    /**
     * Đọc tên gói engine TTS mặc định từ cài đặt hệ thống (Settings.Secure.TTS_DEFAULT_SYNTH).
     * TextToSpeech.getDefaultEngine() là phương thức instance, không thể dùng trong ngữ cảnh tĩnh.
     */
    fun defaultEngine(context: Context): String = try {
        android.provider.Settings.Secure.getString(
            context.contentResolver, "tts_default_synth"
        ) ?: ""
    } catch (_: Throwable) { "" }

    /**
     * Các engine TTS đã cài đặt: chỉ tra PackageManager, không khởi tạo engine, rất nhanh.
     * Android 11+ cần khai báo TTS_SERVICE trong mục queries của AndroidManifest, nếu không danh sách này chắc chắn rỗng.
     */
    fun installedEngines(context: Context): JSONArray {
        val pm = context.packageManager
        val default = defaultEngine(context)
        val out = JSONArray()
        val seen = HashSet<String>()
        try {
            val intent = Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE)
            for (info in pm.queryIntentServices(intent, 0)) {
                val name = info.serviceInfo?.packageName ?: continue
                if (!seen.add(name)) continue
                val label = try { info.loadLabel(pm).toString().trim() } catch (_: Exception) { "" }
                out.put(JSONObject().put("name", name).put("label", label.ifEmpty { name }).put("default", name == default))
            }
        } catch (e: Exception) {
            Diag.warn("Speech", "query tts engines failed ${e.javaClass.simpleName}: ${e.message.orEmpty().take(80)}")
        }
        return out
    }

    internal data class ProbeOutcome(val langStatus: Int, val ok: Boolean, val hint: String)

    internal fun evaluateInitStatus(
        initStatus: Int,
        engine: String,
        tag: String,
        checkLanguage: () -> Int
    ): ProbeOutcome {
        if (initStatus != TextToSpeech.SUCCESS) {
            return ProbeOutcome(
                STATUS_INIT_FAILED,
                false,
                "Trình đọc giọng nói hệ thống không khởi động được (status=$initStatus). Hãy kiểm tra trong Cài đặt → Trợ năng → Chuyển văn bản thành giọng nói trên TV, hoặc chuyển sang dùng giọng nói DeepSeek"
            )
        }
        val langStatus = try { checkLanguage() } catch (_: Exception) { STATUS_INIT_FAILED }
        return when {
            langStatus >= TextToSpeech.LANG_AVAILABLE -> ProbeOutcome(
                langStatus,
                true,
                if (engine.isEmpty()) "Giọng nói cục bộ khả dụng" else "Giọng nói cục bộ khả dụng ($engine)"
            )
            langStatus == TextToSpeech.LANG_MISSING_DATA -> ProbeOutcome(
                langStatus,
                false,
                "Đã cài trình đọc ($engine), nhưng thiếu gói ngôn ngữ $tag. Bạn có thể nhấn «Cài gói ngôn ngữ» hoặc chuyển sang giọng nói DeepSeek"
            )
            langStatus == TextToSpeech.LANG_NOT_SUPPORTED -> ProbeOutcome(
                langStatus,
                false,
                "Trình đọc ($engine) không hỗ trợ $tag. Bạn có thể đổi trình đọc khác hoặc chuyển sang giọng nói DeepSeek"
            )
            else -> ProbeOutcome(
                langStatus,
                false,
                "Giọng nói cục bộ không khả dụng (langStatus=$langStatus), bạn có thể chuyển sang giọng nói DeepSeek"
            )
        }
    }

    /**
     * Máy trạng thái an toàn luồng cho một lần kiểm tra:
     * - Kết quả được chốt một lần bên trong khóa (ai đến trước thắng), mỗi lần tạo JSONObject độc lập để triệt tiêu sửa đổi đồng thời giữa các luồng;
     * - Tương thích với ROM kích hoạt onInit đồng bộ ngay lúc khởi tạo (ghi earlyInitStatus trước, sau attachEngine thì đánh giá và giải phóng ngay);
     * - Đảm bảo dưới mọi thứ tự thời gian (bình thường / callback đồng bộ / quá giờ / callback đến muộn sau khi quá giờ) engine luôn được shutdown đúng một lần.
     */
    internal class ProbeCoordinator<E : Any>(
        private val engineName: String,
        private val languageTag: String,
        private val checkLanguage: (E) -> Int,
        private val shutdown: (E) -> Unit
    ) {
        private val lock = Any()
        private val latch = CountDownLatch(1)
        private var engine: E? = null
        private var earlyInitStatus: Int? = null
        private var settled: JSONObject? = null
        private var shutdownDone = false

        fun isSettled(): Boolean = synchronized(lock) { settled != null }

        private fun buildResult(status: Int, ok: Boolean, hint: String): JSONObject =
            JSONObject()
                .put("engine", engineName)
                .put("language", languageTag)
                .put("ok", ok)
                .put("langStatus", status)
                .put("hint", hint)

        private fun complete(status: Int, ok: Boolean, hint: String): Boolean {
            val won = synchronized(lock) {
                if (settled != null) false
                else {
                    settled = buildResult(status, ok, hint)
                    true
                }
            }
            if (won) latch.countDown()
            return won
        }

        private fun takeEngineForShutdown(): E? = synchronized(lock) {
            if (shutdownDone) return null
            val target = engine ?: return null
            engine = null
            shutdownDone = true
            target
        }

        private fun shutdownIfPresent() {
            val target = takeEngineForShutdown() ?: return
            try { shutdown(target) } catch (_: Exception) { }
        }

        private fun evaluateAndFinish(target: E, status: Int) {
            try {
                val outcome = evaluateInitStatus(status, engineName, languageTag) { checkLanguage(target) }
                complete(outcome.langStatus, outcome.ok, outcome.hint)
            } finally {
                shutdownIfPresent()
            }
        }

        fun attachEngine(created: E) {
            var pendingStatus: Int? = null
            var shouldShutdown = false
            synchronized(lock) {
                engine = created
                if (settled != null) {
                    shouldShutdown = true
                } else if (earlyInitStatus != null) {
                    pendingStatus = earlyInitStatus
                    earlyInitStatus = null
                }
            }
            when {
                shouldShutdown -> shutdownIfPresent()
                pendingStatus != null -> evaluateAndFinish(created, pendingStatus!!)
            }
        }

        fun onInit(status: Int) {
            var attached: E? = null
            var alreadySettled = false
            synchronized(lock) {
                if (settled != null) {
                    alreadySettled = true
                } else if (engine == null) {
                    earlyInitStatus = status
                    return
                } else {
                    attached = engine
                }
            }
            if (alreadySettled) {
                shutdownIfPresent()
                return
            }
            evaluateAndFinish(attached!!, status)
        }

        fun onCreateFailed() {
            complete(STATUS_INIT_FAILED, false, "Thiết bị này không có trình đọc giọng nói hệ thống khả dụng, bạn có thể chuyển sang giọng nói DeepSeek")
            shutdownIfPresent()
        }

        fun awaitResult(timeoutMs: Long, postCleanup: (() -> Unit) -> Unit): Pair<JSONObject, Boolean> {
            val finished = try {
                latch.await(timeoutMs, TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                false
            }
            val timedOut = if (!finished) {
                val wonTimeout = complete(STATUS_INIT_FAILED, false, "Kiểm tra quá thời gian: trình đọc giọng nói không phản hồi, bạn có thể chuyển sang giọng nói DeepSeek")
                if (wonTimeout) {
                    postCleanup { shutdownIfPresent() }
                }
                wonTimeout
            } else {
                false
            }
            val snapshot = synchronized(lock) { settled!! }
            return JSONObject(snapshot.toString()) to timedOut
        }
    }

    /**
     * Kiểm tra engine mặc định có đọc được `language` hay không. Sẽ block tối đa `timeoutMs`, chỉ được gọi trên luồng nền.
     * Trả về {ok, engine, language, langStatus, hint}, trong đó hint hiển thị trực tiếp cho phụ huynh.
     */
    fun probe(context: Context, language: String = "zh-CN", timeoutMs: Long = TIMEOUT_MS): JSONObject {
        val app = context.applicationContext
        val engine = defaultEngine(app)
        val tag = SpeechReader.normalizeLanguageTag(language)
        val main = Handler(Looper.getMainLooper())
        val coordinator = ProbeCoordinator<TextToSpeech>(
            engineName = engine,
            languageTag = tag,
            checkLanguage = { tts -> tts.setLanguage(Locale.forLanguageTag(tag)) },
            shutdown = { tts -> tts.shutdown() }
        )
        main.post {
            if (coordinator.isSettled()) return@post
            try {
                val created = TextToSpeech(app) { status -> coordinator.onInit(status) }
                coordinator.attachEngine(created)
            } catch (e: Exception) {
                Diag.warn("Speech", "tts probe create failed ${e.javaClass.simpleName}: ${e.message.orEmpty().take(80)}")
                coordinator.onCreateFailed()
            }
        }
        val (result, timedOut) = coordinator.awaitResult(timeoutMs) { cleanup -> main.post(cleanup) }
        Diag.info("Speech", "tts probe engine=${result.optString("engine")} lang=$tag ok=${result.optBoolean("ok")} status=${result.optInt("langStatus")} timeout=$timedOut")
        return result
    }

    /** Mở trang "Cài đặt dữ liệu giọng nói" của hệ thống; một số TV không có lối vào này, trả về false để bảng điều khiển hiển thị hướng dẫn thay thế */
    fun openInstallVoiceData(context: Context): Boolean = try {
        context.startActivity(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: Exception) {
        Diag.warn("Speech", "cannot open install tts data: ${e.javaClass.simpleName}")
        false
    }
}
