package com.studyontv.tv

import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.widget.FrameLayout

class GateOverlay(
    private val context: Context,
    private val windowType: Int,
    private val goHome: (() -> Boolean)? = null
) {
    private val handler = Handler(Looper.getMainLooper())
    private val manager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var container: FrameLayout? = null
    private var web: WebView? = null
    private val inlineInput = GateOverlayInput(context)
    @Volatile private var attached = false
    private var currentReason = ""
    private val remote = RemoteKeys { Bridge().openParent() }
    val isShowing: Boolean get() = attached
    @Volatile var lastError: String = ""
        private set
    /** Phân loại lỗi: permission / window / layout / "" (rỗng = không lỗi). Đọc được trực tiếp trong chẩn đoán. */
    @Volatile var lastErrorKind: String = ""
        private set
    /** addView thành công != thực sự nhìn thấy được: ngay sau đó kiểm tra kích thước và khả năng hiển thị của cửa sổ (một số TV chấp nhận cửa sổ nhưng cấp kích thước 0) */
    @Volatile var verifiedVisible: Boolean = false
        private set
    /** document.readyState của trang nổi có complete hay không (căn cứ chẩn đoán màn hình đen / dịch vụ cục bộ chưa khởi chạy) */
    @Volatile var pageReady: Boolean = false
        private set
    private var attachAt = 0L
    private var verifyAttempts = 0

    /**
     * Gate có thực sự đang trên màn hình không.
     *
     * Khi addView vừa trả về vẫn chưa biết có bị hệ thống loại bỏ / kích thước có bằng 0 hay không, nên để một
     * khoảng ân hạn [GatePresentation.VISIBILITY_GRACE_MS]; quá thời hạn mà vẫn chưa kiểm tra đạt thì không tính là đã bật lên.
     */
    fun presenting(now: Long = SystemClock.elapsedRealtime()): Boolean =
        GatePresentation.presenting(attached, verifiedVisible, now - attachAt)

    fun windowTypeName(): String = windowTypeName(windowType)

    /**
     * Tự kiểm tra sau addView: kích thước 0 / isShown=false đều chứng tỏ cửa sổ chưa thực sự lên màn hình.
     * Thử tổng cộng 3 lần (1.0s / 1.9s / 2.8s): màn hình lớn tạo WebView lần đầu có thể chậm,
     * không thể chỉ vì một lần bố cục chưa xong mà coi trang học tập vừa bật lên là thất bại.
     */
    private val probePageTask = Runnable { if (attached) probePage() }

    private val verifyVisibility = object : Runnable {
        override fun run() {
            if (!attached) return
            val view = web ?: return
            val w = view.width
            val h = view.height
            val shown = try { view.isShown } catch (_: Exception) { false }
            if (w > 0 && h > 0 && shown) {
                verifiedVisible = true
                lastErrorKind = ""
                lastError = ""
                Diag.info("Gate", "overlay visible ${w}x$h type=${windowTypeName()} attempts=${verifyAttempts + 1}")
                return
            }
            verifyAttempts++
            if (verifyAttempts < 3) {
                handler.postDelayed(this, 900)
                return
            }
            verifiedVisible = false
            lastErrorKind = "layout"
            lastError = "window-not-visible ${w}x$h shown=$shown type=${windowTypeName()}"
            Diag.warn("Gate", "overlay attached but not visible: $lastError")
        }
    }

    /** Trang cục bộ chưa tải xong sẽ chỉ có màn hình đen: ghi một dòng chẩn đoán để phân biệt "cửa sổ chưa bật" và "đã bật nhưng bị đen" */
    private fun probePage() {
        val view = web ?: return
        try {
            view.evaluateJavascript("document.readyState") { value ->
                pageReady = value != null && value.contains("complete")
                if (!pageReady) Diag.warn("Gate", "overlay page not ready state=$value type=${windowTypeName()}")
            }
        } catch (e: Exception) { Diag.warn("Gate", "page probe failed ${e.javaClass.simpleName}: ${e.message ?: ""}") }
    }

    private fun fail(kind: String, detail: String) {
        lastErrorKind = kind
        lastError = detail
    }

    fun show(reason: String): Boolean {
        if (attached) {
            // Khi đã gắn vào màn hình mà lý do kiểm soát thay đổi (ví dụ đang ở trang làm bài giữa chừng nhảy vào cài đặt hệ thống thành settings, hoặc khôi phục về timeup) cũng phải chuyển route đích
            if (reason != currentReason) {
                currentReason = reason
                dismissInlineInput(notifyCancel = true)
                val targetUrl = Prefs.localBase(context) + "#/" + gateLearningPage(reason)
                web?.let { view ->
                    view.loadUrl(targetUrl)
                    view.evaluateJavascript("window.SOTV_RESUME&&SOTV_RESUME()", null)
                }
            }
            return true
        }
        // Khi chưa có quyền cửa sổ nổi thì trả luôn lý do lỗi dễ đọc, không tạo WebView nữa (tạo xong cũng không gắn lên được).
        if (windowType == applicationWindowType() && !canDraw(context)) {
            fail("permission", "permission-denied canDraw=false type=${windowTypeName()}")
            Diag.warn("Gate", "overlay refused: $lastError")
            return false
        }
        handler.removeCallbacks(release); releaseScheduled = false
        val reused = web != null
        val page = gateLearningPage(reason)
        val url = Prefs.localBase(context) + "#/$page"
        val view = web ?: run {
            val created = WebShell(context).createOrNull("about:blank")
            if (created == null) {
                fail("webview-missing", "Hệ thống thiếu thành phần WebView, không thể hiển thị trang học dạng cửa sổ nổi")
                return false
            }
            created.addJavascriptInterface(Bridge(), "SOTVNative")
            created.setOnKeyListener { _, _, event ->
                handleFallbackVolumeKey(event) || remote.handle(created, event)
            }
            // TV đời cũ (Phicomm T1 v.v.) nếu bắt đầu tải khi WebView chưa attach thì sau khi gắn lên lớp phủ rất dễ bị màn hình đen mãi.
            // Tạo WebView trống trước, sau khi addView thành công mới loadUrl; khi cần thiết dùng lớp phần mềm (software layer) dự phòng.
            if (Build.VERSION.SDK_INT < 26) created.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
            web = created
            created
        }
        val host = container ?: FrameLayout(context).also { created ->
            created.addView(view, FrameLayout.LayoutParams(-1, -1))
            container = created
        }
        val bg = TvUi.background(context)
        host.setBackgroundColor(bg)
        view.setBackgroundColor(bg)
        if (view.parent == null) host.addView(view, FrameLayout.LayoutParams(-1, -1))
        val needLoad = !reused || reason != currentReason
        currentReason = reason
        val params = WindowManager.LayoutParams(-1, -1, windowType,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.OPAQUE)
        params.gravity = Gravity.TOP or Gravity.START
        params.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        params.title = "StudyOnTV gate"
        return try {
            view.visibility = View.VISIBLE
            host.visibility = View.VISIBLE
            manager.addView(host, params)
            attached = true
            attachAt = SystemClock.elapsedRealtime()
            verifiedVisible = false
            pageReady = false
            verifyAttempts = 0
            lastError = ""
            lastErrorKind = ""
            if (needLoad) {
                view.loadUrl(url)
                view.postDelayed({ try { view.invalidate(); view.requestLayout() } catch (_: Exception) { } }, 350)
                if (reused) view.evaluateJavascript("window.SOTV_RESUME&&SOTV_RESUME()", null)
            } else view.evaluateJavascript("window.SOTV_RESUME&&SOTV_RESUME()", null)
            view.requestFocus()
            handler.removeCallbacks(verifyVisibility)
            handler.removeCallbacks(probePageTask)
            handler.postDelayed(verifyVisibility, 1000)
            handler.postDelayed(probePageTask, 2500)
            MediaPause.pause(context)
            true
        } catch (e: Exception) {
            fail("window", "window=${windowTypeName()} ${e.javaClass.simpleName}: ${e.message ?: ""}")
            Diag.error("Gate", "addView failed type=${windowTypeName()} canDraw=${canDraw(context)}", e)
            destroy()
            false
        }
    }

    fun suspend() = suspendInternal(notifyCancel = true)

    private fun suspendInternal(notifyCancel: Boolean) {
        handler.removeCallbacks(verifyVisibility)
        handler.removeCallbacks(probePageTask)
        dismissInlineInput(notifyCancel = notifyCancel)
        val host = container ?: return
        if (attached) {
            try { web?.evaluateJavascript("window.SOTV_PAUSE&&SOTV_PAUSE()", null) } catch (_: RuntimeException) { }
            try { manager.removeViewImmediate(host) } catch (_: Exception) { }
        }
        if (attached && !InputSupport.active) MediaPause.release(context)
        if (attached) SpeechReader.stop()
        attached = false
        verifiedVisible = false
        pageReady = false
        attachAt = 0L
    }

    private fun showInlineInput(draft: String, prompt: String, passwordMode: Boolean) {
        val host = container ?: return
        val targetWeb = web ?: return
        if (!attached) return
        inlineInput.show(host, targetWeb, draft, prompt, passwordMode)
    }

    private fun dismissInlineInput(notifyCancel: Boolean) {
        inlineInput.dismiss(web, notifyCancel)
    }

    private val release = Runnable { destroy() }

    /**
     * Thu gọn trang học tập nổi. Giữ WebView lại 60 giây trước khi hủy: khi trẻ vừa mở khóa lại nhanh chóng hết giờ, hoặc khi phụ huynh điều chỉnh quy tắc,
     * lần bật lại không cần tải lại toàn bộ trang (trước đây mỗi lần đều đen màn hình tải lại 1-2 giây).
     */
    private var releaseScheduled = false

    fun hide() {
        if (web == null) return
        suspend()
        // hideAll() được gọi mỗi giây, chỉ đặt lịch hủy ở lần thu gọn đầu tiên, nếu không bộ đếm giờ sẽ bị đẩy lùi liên tục
        if (!releaseScheduled) { releaseScheduled = true; handler.postDelayed(release, 60000) }
    }

    fun destroy() {
        handler.removeCallbacks(release); releaseScheduled = false
        handler.removeCallbacks(verifyVisibility)
        handler.removeCallbacks(probePageTask)
        val view = web ?: return
        suspendInternal(notifyCancel = false)
        MediaPause.release(context)
        (view.parent as? ViewGroup)?.removeView(view)
        container = null
        web = null
        currentReason = ""
        verifiedVisible = false
        pageReady = false
        view.destroy()
    }

    fun showNavigationBlocked(): Boolean = presenting() && LearningNavigation.showBlockedNotice(web)

    /**
     * Cửa sổ nổi không thuộc Activity nên không đặt được volumeControlStream; trong lúc đọc âm thanh chiếm luồng dự phòng không phải media nếu không chỉ định,
     * PhoneFallbackEventHandler sẽ theo USE_DEFAULT_STREAM_TYPE định tuyến phím âm lượng sang luồng trợ năng/báo thức và đẩy thẻ âm lượng AOSP lên (#209).
     * Chỉ định hướng phím tăng/giảm âm lượng sang STREAM_MUSIC trong khoảng cửa sổ thời gian luồng dự phòng hoạt động, bình thường hoàn toàn không chặn phím âm lượng cứng.
     */
    private fun handleFallbackVolumeKey(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (code != KeyEvent.KEYCODE_VOLUME_UP && code != KeyEvent.KEYCODE_VOLUME_DOWN) return false
        if (!SpeechAudioPlayer.fallbackStreamRecentlyActive()) return false
        if (event.action == KeyEvent.ACTION_UP) return true
        if (event.action != KeyEvent.ACTION_DOWN) return false
        return try {
            val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
            val dir = if (code == KeyEvent.KEYCODE_VOLUME_UP) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
            audio.adjustSuggestedStreamVolume(dir, AudioManager.STREAM_MUSIC, AudioManager.FLAG_SHOW_UI)
            true
        } catch (_: Exception) {
            false
        }
    }

    private inner class Bridge {
        @JavascriptInterface fun apiToken(): String = AdminAuth.deviceToken
        @JavascriptInterface fun deviceInfo(): String = org.json.JSONObject()
            .put("platform", if (DeviceBridge.isTv(context)) "android-tv" else "android").put("night", TvUi.systemNight(context)).toString()
        @JavascriptInterface fun answerInput(voice: Boolean) {
            handler.post {
                web?.let { InputSupport.open(context, it, voice) }
                if (InputSupport.active) suspend()
            }
        }
        @JavascriptInterface fun answerText(draft: String, prompt: String) {
            handler.post {
                if (DeviceBridge.isTv(context) && attached) {
                    showInlineInput(draft, prompt, passwordMode = false)
                } else {
                    web?.let { InputSupport.openText(context, it, draft, prompt) }
                    if (InputSupport.active) suspend()
                }
            }
        }
        private fun canExitNow(): Boolean = try {
            DeviceRuntime.learning.status().optBoolean("canExit")
        } catch (_: Throwable) {
            false
        }
        @JavascriptInterface fun resumePrevious() {
            if (!canExitNow()) return
            handler.post {
                if (!canExitNow()) return@post
                val target = GateService.rememberedActive()
                hide()
                GateService.hideGates()
                if (target == null || target == context.packageName || Foreground.isLauncher(target)) return@post
                // Sau khi thu gọn lớp phủ nổi, hệ thống thường đưa ứng dụng gốc quay lại foreground; nếu chưa quay lại thì chủ động kéo lên
                handler.postDelayed({
                    if (!canExitNow()) return@postDelayed
                    val now = try { Foreground.current(context) } catch (_: Exception) { null }
                    if (now == null || now == context.packageName || Foreground.isLauncher(now))
                        DeviceBridge.launchPackage(context, target)
                }, 700)
            }
        }
        @JavascriptInterface fun backToQuiz() {
            handler.post {
                context.startActivity(Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
                hide()
            }
        }
        @JavascriptInterface fun readAloud(text: String) = SpeechReader.read(context, text, "", ::speechNotice)
        @JavascriptInterface fun readInLanguage(text: String, language: String) = SpeechReader.read(context, text, language, ::speechNotice)
        /** Câu hỏi nghe: đọc theo tốc độ chỉ định của câu hỏi (listenRate), truyền rate = -1 nghĩa là theo tốc độ đọc chung */
        @JavascriptInterface fun readWithRate(text: String, language: String, rate: Double) = SpeechReader.read(context, text, language, ::speechNotice, rate)
        @JavascriptInterface fun stopReading() = SpeechReader.stop()
        @JavascriptInterface fun playAudio(url: String) = SpeechReader.playAudio(context, url, ::speechNotice)
        /** Kết quả của lần đọc / phát âm thanh gần nhất (khi thất bại sẽ có giá trị reason/message/degraded, #87 không còn im lặng) */
        @JavascriptInterface fun speechStatus(): String = SpeechReader.status().toString()
        /** Đẩy thông báo lỗi sang trang web: trang nào gắn window.SOTV_SPEECH_NOTICE sẽ hiển thị được nhắc nhở */
        private fun speechNotice(payload: org.json.JSONObject) {
            val view = web ?: return
            view.post { try { view.evaluateJavascript("window.SOTV_SPEECH_NOTICE&&SOTV_SPEECH_NOTICE($payload)", null) } catch (_: Throwable) { } }
        }
        @JavascriptInterface fun watchLesson() { handler.post { VideoLessons.open(context);hide() } }
        @JavascriptInterface fun answerVoice(draft: String, prompt: String, language: String) {
            handler.post {
                web?.let { InputSupport.openVoice(context, it, draft, prompt, SpeechReader.recognitionLanguage(language)) }
                if (InputSupport.active) suspend()
            }
        }
        @JavascriptInterface fun toggleInlineVoice(language: String) {
            handler.post { web?.let { InlineVoiceInput.toggle(context, it, language) } }
        }
        @JavascriptInterface fun stopInlineVoice() { InlineVoiceInput.cancel() }
        @JavascriptInterface fun updateInfo(): String = ""
        @JavascriptInterface fun openParent() {
            handler.post {
                GateService.hideGates()
                hide()
                context.startActivity(Intent(context, ParentActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
        @JavascriptInterface fun askParentPassword() {
            handler.post {
                val allowed = try { DeviceRuntime.store.config().optBoolean("allowQuizUnlock", false) } catch (_: Throwable) { false }
                if (!allowed) return@post
                val prompt = "Nhập mật khẩu phụ huynh để mở khóa tạm thời ${DeviceBridge.QUIZ_UNLOCK_MINUTES} phút"
                if (DeviceBridge.isTv(context) && attached) {
                    showInlineInput("", prompt, passwordMode = true)
                } else {
                    web?.let { InputSupport.openPassword(context, it, prompt) }
                    if (InputSupport.active) suspend()
                }
            }
        }
        @JavascriptInterface fun quizUnlock(value: String): String {
            val allowed = try { DeviceRuntime.store.config().optBoolean("allowQuizUnlock", false) } catch (_: Throwable) { false }
            if (!allowed) return org.json.JSONObject().put("ok", false).put("error", "disabled").toString()
            if (!AdminAuth.verify(context, value)) return org.json.JSONObject().put("ok", false).put("error", "wrong").toString()
            return try {
                AdminAuth.markVerified()
                val status = DeviceRuntime.learning.remote("unlock", DeviceBridge.QUIZ_UNLOCK_MINUTES, "quiz")
                Diag.info("Auth", "Phụ huynh mở khóa tạm thời ${DeviceBridge.QUIZ_UNLOCK_MINUTES} phút trên lớp phủ kiểm soát")
                GateService.hideGates()
                GateService.refreshNow()
                org.json.JSONObject().put("ok", true).put("status", status).toString()
            } catch (e: Exception) {
                Diag.warn("Auth", "overlay quiz unlock failed: ${e.message}")
                org.json.JSONObject().put("ok", false).put("error", "failed").toString()
            }
        }
        @JavascriptInterface fun askSettingsPassword() {
            handler.post {
                val prompt = "Nhập mật khẩu quản trị để tạm thời vào Cài đặt hệ thống 2 phút"
                if (DeviceBridge.isTv(context) && attached) {
                    showInlineInput("", prompt, passwordMode = true)
                } else {
                    web?.let { InputSupport.openPassword(context, it, prompt) }
                    if (InputSupport.active) suspend()
                }
            }
        }
        @JavascriptInterface fun settingsUnlock(value: String): String {
            if (!AdminAuth.verify(context, value)) return org.json.JSONObject().put("ok", false).put("error", "wrong").toString()
            SystemSettingsGuard.grant()
            Diag.info("Auth", "Phụ huynh đã xác thực mật khẩu trên lớp phủ chặn, cho phép vào Cài đặt hệ thống tạm thời 2 phút")
            handler.post { hide() }
            GateService.hideGates()
            GateService.refreshNow()
            return org.json.JSONObject().put("ok", true).toString()
        }
        @JavascriptInterface fun navigationBlocked(): Boolean {
            LearningNavigation.notifyBlocked(context)
            return true
        }
        @JavascriptInterface fun exitToLauncher() {
            if (!canExitNow()) return
            handler.post {
                if (!canExitNow()) return@post
                hide()
                if (goHome?.invoke() != true) {
                    try {
                        context.startActivity(
                            Intent(Intent.ACTION_MAIN)
                                .addCategory(Intent.CATEGORY_HOME)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    } catch (e: Exception) {
                        // Màn hình chính của Huawei Smart Screen và một số Xiaomi TV khai báo quyền riêng của hãng, bên ngoài gọi startActivity(HOME) sẽ ném SecurityException
                        Diag.warn("Gate", "exitToLauncher startActivity failed: ${e.javaClass.simpleName} ${e.message ?: ""}")
                    }
                }
            }
        }
    }

    companion object {
        @Suppress("DEPRECATION")
        fun applicationWindowType(): Int = if (Build.VERSION.SDK_INT >= 26)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE

        @Suppress("DEPRECATION")
        fun windowTypeName(type: Int): String = when (type) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY -> "TYPE_APPLICATION_OVERLAY"
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY -> "TYPE_ACCESSIBILITY_OVERLAY"
            WindowManager.LayoutParams.TYPE_PHONE -> "TYPE_PHONE"
            else -> "TYPE_$type"
        }

        /**
         * Có thể vẽ cửa sổ nổi hay không.
         *
         * Cách triển khai cũ chỉ đọc `Settings.canDrawOverlays()`, khi hãng ánh xạ nó sang AppOps khác thì mãi mãi đọc ra false,
         * nên `show()` không bao giờ thử addView (issue #92 Changhong). Nay giao cho [OverlayAccess]:
         * API cài đặt / AppOps / một phép thăm dò addView 1x1 thực tế (kết quả lưu đệm trong phiên).
         */
        fun canDraw(context: Context): Boolean = OverlayAccess.canDraw(context)
    }
}
