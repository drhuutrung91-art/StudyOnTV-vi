package com.studyontv.tv

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.webkit.WebView
import org.json.JSONObject
import java.lang.ref.WeakReference

/**
 * Nhập câu trả lời bằng giọng nói trực tiếp trên trang làm bài (điện thoại / máy tính bảng):
 * Không chuyển trang, kết quả trả về ô nhập qua window.SOTV_VOICE_STATE.
 * Ưu tiên dịch vụ nhận dạng giọng nói đã cấu hình (chịu kiểm soát LocalOnlyGuard); chưa cấu hình thì dùng SpeechRecognizer hệ thống.
 */
object InlineVoiceInput {
    const val REQ_RECORD_AUDIO = 9412

    private val main = Handler(Looper.getMainLooper())
    private var targetWeb = WeakReference<WebView>(null)
    private var capture: VoiceCapture.Session? = null
    private var recognizer: SpeechRecognizer? = null
    private var pendingLang: String? = null

    fun toggle(context: Context, web: WebView, language: String) {
        main.post {
            val activeCapture = capture
            if (activeCapture != null && activeCapture.active) {
                activeCapture.stop()
                push(web, "checking", "")
                return@post
            }
            val activeRecognizer = recognizer
            if (activeRecognizer != null) {
                try { activeRecognizer.stopListening() } catch (_: Exception) { }
                push(web, "checking", "")
                return@post
            }
            targetWeb = WeakReference(web)
            val lang = SpeechReader.recognitionLanguage(language)
            if (Build.VERSION.SDK_INT >= 23 &&
                context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
            ) {
                if (context is Activity) {
                    pendingLang = lang
                    context.requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_RECORD_AUDIO)
                } else {
                    push(web, "error", "Vui lòng cấp quyền micro trong Cài đặt hệ thống trước")
                }
                return@post
            }
            startCapture(context, web, lang)
        }
    }

    fun onPermissionResult(activity: Activity, requestCode: Int, grantResults: IntArray): Boolean {
        if (requestCode != REQ_RECORD_AUDIO) return false
        val web = targetWeb.get()
        val lang = pendingLang ?: "vi-VN"
        pendingLang = null
        if (web == null) return true
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            startCapture(activity, web, lang)
        } else {
            push(web, "error", "Chưa cấp quyền micro, có thể dùng nút giọng nói trên bàn phím")
        }
        return true
    }

    fun cancel() {
        main.post {
            pendingLang = null
            capture?.cancel()
            capture = null
            releaseRecognizer()
            targetWeb.get()?.let { push(it, "idle", "") }
        }
    }

    private fun startCapture(context: Context, web: WebView, language: String) {
        val key = try { SpeechReader.recognizeKey(DeviceRuntime.store) } catch (_: Exception) { "" }
        if (key.isNotEmpty()) {
            val session = VoiceCapture.Session(
                key,
                onState = { st -> push(web, st, "") },
                onResult = { value ->
                    capture = null
                    push(web, "result", value)
                },
                onError = { msg ->
                    capture = null
                    push(web, "error", msg)
                }
            )
            if (session.start()) {
                capture = session
                return
            }
        }
        startSystemRecognizer(context.applicationContext, web, language)
    }

    private fun startSystemRecognizer(appContext: Context, web: WebView, language: String) {
        if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
            push(web, "error", "Thiết bị chưa có bộ nhận dạng giọng nói, hãy dùng nút mic trên bàn phím")
            return
        }
        releaseRecognizer()
        val sr = try { SpeechRecognizer.createSpeechRecognizer(appContext) } catch (_: Exception) { null }
        if (sr == null) {
            push(web, "error", "Khởi tạo nhận dạng giọng nói thất bại, hãy dùng nút mic trên bàn phím")
            return
        }
        recognizer = sr
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = push(web, "recording", "")
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() = push(web, "checking", "")
            override fun onError(error: Int) {
                releaseRecognizer()
                val msg = when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Chưa nghe rõ, hãy nói lại lần nữa"
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Vui lòng cấp quyền micro trước"
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Lỗi mạng khi nhận dạng giọng nói, vui lòng thử lại"
                    else -> "Nhận dạng giọng nói tạm không khả dụng, hãy dùng nút mic trên bàn phím"
                }
                push(web, "error", msg)
            }
            override fun onResults(results: Bundle?) {
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                releaseRecognizer()
                if (text.isBlank()) push(web, "error", "Chưa nghe rõ, hãy nói lại lần nữa")
                else push(web, "result", text)
            }
            override fun onPartialResults(partialResults: Bundle?) {
                val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (text.isNotBlank()) push(web, "partial", text)
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        }
        try {
            push(web, "recording", "")
            sr.startListening(intent)
        } catch (_: Exception) {
            releaseRecognizer()
            push(web, "error", "Không thể khởi động nhận dạng giọng nói, hãy dùng nút mic trên bàn phím")
        }
    }

    private fun releaseRecognizer() {
        val sr = recognizer ?: return
        recognizer = null
        try { sr.cancel() } catch (_: Exception) { }
        try { sr.destroy() } catch (_: Exception) { }
    }

    private fun push(web: WebView, status: String, text: String) {
        val s = JSONObject.quote(status)
        val t = JSONObject.quote(text)
        main.post {
            try { web.evaluateJavascript("window.SOTV_VOICE_STATE&&SOTV_VOICE_STATE($s,$t)", null) } catch (_: Throwable) { }
        }
    }
}
