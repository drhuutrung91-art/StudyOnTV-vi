package com.studyontv.tv

import android.app.Activity
import android.app.UiModeManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.speech.tts.TextToSpeech
import android.webkit.JavascriptInterface
import org.json.JSONObject
import java.util.Locale

open class DeviceBridge(protected val activity: Activity, private val connectionAllowed: Boolean = false, private val web: android.webkit.WebView? = null) {
    @JavascriptInterface
    fun answerInput(voice: Boolean) {
        activity.runOnUiThread { web?.let { InputSupport.open(activity, it, voice) } }
    }

    @JavascriptInterface
    fun answerText(draft: String, prompt: String) {
        activity.runOnUiThread { web?.let { InputSupport.openText(activity, it, draft, prompt) } }
    }

    @JavascriptInterface
    fun apiToken(): String = AdminAuth.deviceToken

    /** Nút trên trang kết nối (phụ huynh đã xác thực): cài đặt quyền / đổi mật khẩu */
    @JavascriptInterface
    fun openPermissions() {
        if (!connectionAllowed) return
        activity.runOnUiThread { activity.startActivity(Intent(activity, OnboardingActivity::class.java)) }
    }

    /** Trang web trong môi trường HTTP LAN không dùng được Clipboard API, giao cho native ghi vào bảng nhớ tạm là ổn định nhất */
    @JavascriptInterface
    fun copyText(value: String): Boolean {
        if (!connectionAllowed) return false
        return try {
            val manager = activity.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager ?: return false
            manager.setPrimaryClip(android.content.ClipData.newPlainText("Học Trước Xem Sau", value))
            true
        } catch (e: Exception) {
            Diag.warn("UI", "copyText failed: ${e.message}")
            false
        }
    }

    @JavascriptInterface
    fun changePassword() {
        if (!connectionAllowed) return
        activity.runOnUiThread { (activity as? ParentActivity)?.changePassword() }
    }

    @JavascriptInterface
    fun deviceInfo(): String = JSONObject().put("platform", if (isTv(activity)) "android-tv" else "android")
        .put("model", Build.MODEL).put("version", BuildConfig.VERSION_NAME).put("night", TvUi.systemNight(activity)).toString()

    @JavascriptInterface
    fun lanInfo(): String = if (connectionAllowed) DeviceRuntime.connection(activity).toString() else ""

    @JavascriptInterface
    fun openParent() {
        activity.runOnUiThread {
            activity.startActivity(Intent(activity, ParentActivity::class.java))
        }
    }

    /**
     * Lối vào mở khóa cho phụ huynh trên trang khóa / trang trả lời câu hỏi (#201): phụ huynh dùng trực tiếp điều khiển từ xa nhập mật khẩu để mở khóa tạm thời 30 phút.
     * Mặc định tắt (allowQuizUnlock) để tránh bày lối vào mật khẩu trước mặt trẻ; mật khẩu chỉ kiểm tra cục bộ trên máy, không gửi ra ngoài.
     */
    @JavascriptInterface
    fun askParentPassword() {
        activity.runOnUiThread {
            if (!quizUnlockAllowed()) return@runOnUiThread
            web?.let { InputSupport.openPassword(activity, it, "Nhập mật khẩu phụ huynh để mở khóa tạm thời $QUIZ_UNLOCK_MINUTES phút") }
        }
    }

    /** Kiểm tra mật khẩu phụ huynh và mở khóa tạm thời; trả về {ok, status} hoặc {ok:false, error:disabled|wrong|failed} */
    @JavascriptInterface
    fun quizUnlock(value: String): String {
        if (!quizUnlockAllowed()) return JSONObject().put("ok", false).put("error", "disabled").toString()
        if (!AdminAuth.verify(activity, value)) return JSONObject().put("ok", false).put("error", "wrong").toString()
        return try {
            AdminAuth.markVerified()
            val status = DeviceRuntime.learning.remote("unlock", QUIZ_UNLOCK_MINUTES, "quiz")
            Diag.info("Auth", "Phụ huynh mở khóa tạm thời $QUIZ_UNLOCK_MINUTES phút tại trang khóa")
            GateService.hideGates()
            GateService.refreshNow()
            JSONObject().put("ok", true).put("status", status).toString()
        } catch (e: Exception) {
            Diag.warn("Auth", "quiz unlock failed: ${e.message}")
            JSONObject().put("ok", false).put("error", "failed").toString()
        }
    }

    private fun quizUnlockAllowed(): Boolean = try {
        DeviceRuntime.store.config().optBoolean("allowQuizUnlock", false)
    } catch (_: Throwable) { false }

    /**
     * Lối vào xác minh phụ huynh tại trang chặn cài đặt hệ thống / quản lý ứng dụng: chỉ tạm thời cho phép vào cài đặt hệ thống trong 2 phút (không cộng thời lượng xem giải trí),
     * thuận tiện cho phụ huynh kết nối WiFi / Bluetooth hoặc quản lý thiết bị bình thường, chuyển về ứng dụng này hoặc hết 2 phút sẽ khôi phục chặn ngay.
     */
    @JavascriptInterface
    fun askSettingsPassword() {
        activity.runOnUiThread {
            web?.let { InputSupport.openPassword(activity, it, "Nhập mật khẩu quản trị để tạm thời vào Cài đặt hệ thống 2 phút") }
        }
    }

    @JavascriptInterface
    fun settingsUnlock(value: String): String {
        if (!AdminAuth.verify(activity, value)) return JSONObject().put("ok", false).put("error", "wrong").toString()
        SystemSettingsGuard.grant()
        Diag.info("Auth", "Phụ huynh đã xác thực mật khẩu tại trang chặn cài đặt, cho phép vào Cài đặt hệ thống tạm thời 2 phút")
        GateService.hideGates()
        activity.runOnUiThread {
            leaveLearningPage()
        }
        GateService.refreshNow()
        return JSONObject().put("ok", true).toString()
    }

    @JavascriptInterface
    fun navigationBlocked(): Boolean {
        LearningNavigation.notifyBlocked(activity)
        return true
    }

    /**
     * Rời trang học tập và quay về task trước đó:
     * Một số firmware Android 10 của Skyworth (như 7T875_A23S) khi system_server thực thi moveActivityTaskToBack
     * để lùi về màn hình chính sẽ ném từ xa NullPointerException (ActivityInfo bị rỗng), bắt ngoại lệ rồi hạ cấp gọi finish để tránh văng ứng dụng.
     */
    private fun leaveLearningPage() {
        if (activity is GateActivity) {
            activity.finish()
            return
        }
        try {
            activity.moveTaskToBack(true)
        } catch (e: RuntimeException) {
            Diag.warn("UI", "moveTaskToBack failed ${e.javaClass.simpleName}: ${e.message.orEmpty().take(80)}")
            try { activity.finish() } catch (_: Exception) { }
        }
    }

    @JavascriptInterface
    fun exitToLauncher() {
        val status = DeviceRuntime.learning.status()
        if (!status.optBoolean("canExit")) return
        activity.runOnUiThread {
            GateService.hideGates()
            // Trả lời xong phải quay lại "task trước đó", tuyệt đối không được chủ động nhảy về màn hình chính, nếu không video đang phát sẽ bị đẩy mất (#54 / #63).
            // GateActivity là task độc lập (singleInstance + taskAffinity riêng), sau khi finish hệ thống sẽ tự động
            // đưa task bên dưới (ứng dụng xem video) quay lại foreground; còn giao diện chính thì đẩy thẳng cả task ra background.
            leaveLearningPage()
        }
    }

    /**
     * Sau khi trả lời mở khóa xong thì quay lại khung hình trước lúc làm bài.
     *
     * Trước tiên thu gọn trang kiểm soát và đẩy task của mình ra nền; thông thường ứng dụng trước đó sẽ quay lại foreground;
     * nếu sau vài trăm mili-giây foreground vẫn là chính mình hoặc màn hình chính (một số máy coi trang làm bài là task độc lập,
     * sau khi finish lại lộ ra màn hình chính), thì chủ động kéo ứng dụng đã ghi nhớ lên.
     */
    @JavascriptInterface
    fun resumePrevious() {
        val status = DeviceRuntime.learning.status()
        if (!status.optBoolean("canExit")) return
        // Không kiểm tra connectionAllowed: dùng chung một bridge với trang học tập / GateActivity,
        // trong trang kiểm soát thì connectionAllowed là false, kiểm tra sẽ khiến sau khi mở khóa không khôi phục được màn hình.
        // Lời gọi này chỉ thu gọn trang kiểm soát và khôi phục ứng dụng bị kiểm soát đã ghi nhớ, không để lộ bất kỳ thông tin thiết bị nào.
        activity.runOnUiThread {
            GateService.hideGates()
            val target = GateService.rememberedActive()
            leaveLearningPage()
            if (target == null || target == activity.packageName || Foreground.isLauncher(target)) return@runOnUiThread
            val appContext = activity.applicationContext
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                val now = try { Foreground.current(appContext) } catch (_: Exception) { null }
                if (now == null || now == appContext.packageName || Foreground.isLauncher(now)) launchPackage(appContext, target)
            }, 700)
        }
    }

    private fun launchPackage(pkg: String): Boolean = launchPackage(activity, pkg)

    @JavascriptInterface
    fun backToQuiz() {
        activity.runOnUiThread {
            activity.startActivity(Intent(activity, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
            if (activity is ParentActivity) activity.finish()
        }
    }

    @JavascriptInterface
    fun updateInfo(): String {
        val info = Updater.newerThanCurrent(activity, Updater.cachedInfo(activity)) ?: return ""
        val autoDownload = Updater.resolveAutoDownloadSetting(Prefs.autoDownloadUpdate(activity), LocalOnlyGuard.enabled)
        val ready = Updater.isApkReady(activity, info)
        if (!Updater.shouldPromptOnDevice(autoDownload, ready, info.force)) return ""
        return Updater.toJson(info)
            .put("current", Updater.currentVersion(activity))
            .put("apkReady", ready)
            .toString()
    }

    @JavascriptInterface
    fun installUpdate(url: String, latest: String, notes: String) {
        val cached = Updater.newerThanCurrent(activity, Updater.cachedInfo(activity))
        val matched = cached != null && (cached.url == url || cached.latest == latest)
        val payload = if (matched) Updater.toJson(cached!!) else JSONObject()
            .put("latest", latest).put("notes", notes).put("url", url)
        payload.put("current", BuildConfig.VERSION_NAME)
        val ready = matched && Updater.isApkReady(activity, cached)
        activity.runOnUiThread {
            val intent = Intent(activity, UpdateActivity::class.java).putExtra("payload", payload.toString())
            if (ready) {
                intent.putExtra("apkPath", ApkInstaller.apkFile(activity).absolutePath)
                intent.putExtra("auto", true)
            }
            activity.startActivity(intent)
        }
    }

    @JavascriptInterface
    fun readAloud(text: String) = SpeechReader.read(activity, text, "", ::speechNotice)

    @JavascriptInterface
    fun readInLanguage(text: String, language: String) = SpeechReader.read(activity, text, language, ::speechNotice)

    /** Câu hỏi nghe: đọc theo tốc độ chỉ định của câu hỏi (listenRate), truyền rate = -1 nghĩa là theo tốc độ chung trong cài đặt đọc */
    @JavascriptInterface
    fun readWithRate(text: String, language: String, rate: Double) = SpeechReader.read(activity, text, language, ::speechNotice, rate)

    @JavascriptInterface
    fun stopReading() = SpeechReader.stop()

    @JavascriptInterface
    fun playAudio(url: String) = SpeechReader.playAudio(activity, url, ::speechNotice)

    /** Phát âm thanh hiệu ứng tức thì khi trả lời đúng/sai hoặc chuỗi đúng liên tiếp */
    @JavascriptInterface
    fun playSound(kind: String) = SoundEffects.play(activity, kind)

    /** Kết quả của lần đọc / phát âm thanh gần nhất; khi thất bại sẽ có giá trị reason/message/degraded (#87 không còn im lặng) */
    @JavascriptInterface
    fun speechStatus(): String = SpeechReader.status().toString()

    /** Đẩy thông báo lỗi sang trang web: trang nào gắn window.SOTV_SPEECH_NOTICE sẽ hiển thị được nhắc nhở (cùng quy ước với SOTV_INPUT/SOTV_UPDATE) */
    private fun speechNotice(payload: JSONObject) {
        val view = web ?: return
        view.post { try { view.evaluateJavascript("window.SOTV_SPEECH_NOTICE&&SOTV_SPEECH_NOTICE($payload)", null) } catch (_: Throwable) { } }
    }

    @JavascriptInterface
    fun watchLesson() { activity.runOnUiThread { VideoLessons.open(activity) } }

    @JavascriptInterface
    fun answerVoice(draft: String, prompt: String, language: String) {
        activity.runOnUiThread { web?.let { InputSupport.openVoice(activity, it, draft, prompt, SpeechReader.recognitionLanguage(language)) } }
    }

    @JavascriptInterface
    fun toggleInlineVoice(language: String) {
        activity.runOnUiThread { web?.let { InlineVoiceInput.toggle(activity, it, language) } }
    }

    @JavascriptInterface
    fun stopInlineVoice() { InlineVoiceInput.cancel() }

    companion object {
        /** Số phút mở khóa tạm thời sau khi phụ huynh xác minh trên trang khóa */
        const val QUIZ_UNLOCK_MINUTES = 30

        /**
         * Mở cài đặt hệ thống (#130). Nhiều TV / máy chiếu / máy tính bảng đã rút gọn menu cài đặt gốc,
         * phụ huynh không tìm thấy mục kiểu "Quản lý ứng dụng -> Quyền", ứng dụng cần một nút gọi được phần cài đặt đầy đủ lên.
         * Lùi dần từng cấp: Cài đặt hệ thống -> trang chi tiết của ứng dụng này; nếu đều không mở được thì trả về false để bên gọi thông báo.
         */
        fun openSystemSettings(context: Context): Boolean {
            try { GateService.openingSystemPage(parentAuthorized = true) } catch (_: Exception) { }
            val options = listOf(
                Intent(android.provider.Settings.ACTION_SETTINGS),
                Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:${context.packageName}"))
            )
            for (intent in options) try {
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                Diag.info("UI", "opened system settings ${intent.action}")
                return true
            } catch (_: Exception) { }
            Diag.warn("UI", "no system settings activity on this device")
            return false
        }
        /** Kéo ứng dụng bị kiểm soát đã ghi nhớ về lại foreground; nếu thất bại chỉ ghi log, không ảnh hưởng việc kiểm soát */
        fun launchPackage(context: android.content.Context, pkg: String): Boolean = try {
            val intent = context.packageManager.getLaunchIntentForPackage(pkg)
            if (intent == null) false else {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                context.startActivity(intent)
                Diag.info("UI", "resumed previous app $pkg")
                true
            }
        } catch (e: Exception) {
            Diag.warn("UI", "resume $pkg failed: ${e.message}")
            false
        }

        fun isTv(context: Context): Boolean = BuildConfig.FLAVOR == "tv"
    }
}
