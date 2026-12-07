package com.studyontv.tv

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.media.AudioManager
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.webkit.WebView

open class MainActivity : Activity() {
    protected var web: WebView? = null
    private var webReleased = false
    private var page = "quiz"
    private val mainHandler by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }
    private val remote = RemoteKeys { startActivity(Intent(this, ParentActivity::class.java)) }

    private fun handleWatchdogRevive(intent: Intent?): Boolean {
        if (this is GateActivity) return false
        if (intent?.getBooleanExtra(EXTRA_WATCHDOG_REVIVE, false) != true) return false
        // Watchdog kéo sống lại chỉ khôi phục dịch vụ giám sát, tuyệt đối không đẩy trang học toàn màn hình đè lên video đang được mở khóa (#207)
        DeviceRuntime.ensure(this)
        GateService.ensureRunning(this, "watchdog")
        GateService.refreshNow()
        moveTaskToBack(true)
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
        return true
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Trang làm bài và trang học toàn màn hình cố định dùng luồng media để phản hồi phím âm lượng, tránh việc khi đọc chuyển sang luồng dự phòng hệ thống lại điều chỉnh âm lượng trợ năng/báo thức (#209)
        volumeControlStream = AudioManager.STREAM_MUSIC
        // Sau khi tiến trình bị kill / nâng cấp, khôi phục ngay trạng thái tắt tiếng luồng media còn sót từ lần trước để tránh TV bị mất tiếng luôn (issue #116).
        // Đặt trước bước kiểm tra cấu hình: kể cả khi chưa thiết lập xong cũng không nên để cả máy bị tắt tiếng.
        MediaPause.recover(this)
        if (!AdminAuth.configured(this)) {
            startActivity(Intent(this, ParentActivity::class.java)); finish(); return
        }
        if (!Prefs.onboarded(this)) {
            startActivity(Intent(this, OnboardingActivity::class.java)); finish(); return
        }
        if (handleWatchdogRevive(intent)) return
        DeviceRuntime.ensure(this)
        syncHideOverlayWindows()
        BankAutoUpdater.syncIfNeeded(this)
        checkCrashReport()   // Kiểm tra dấu vết crash lần trước, nếu có thì hiện hộp thoại
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (DeviceBridge.isTv(this)) requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        val reason = intent.getStringExtra("reason")
        page = if (this is GateActivity && reason != null) gateLearningPage(reason) else "quiz"
        createWeb()
        GateService.ensureRunning(this, "app")
        // #166: Khi tiến trình trên TV 2GB được dựng lại, nếu lần đầu kéo foreground service bị hệ thống trì hoãn/từ chối thì thử lại sau 3 giây
        mainHandler.postDelayed({ if (!isFinishing && !isDestroyed && Prefs.onboarded(this)) GateService.ensureRunning(this, "app-retry") }, 3000)
    }

    /**
     * Kiểm tra dấu vết crash lần trước, hiện hộp thoại xin phép người dùng rồi tự động tải lên.
     * Người dùng đã đồng ý và có cấu hình endpoint sẽ không hiện hộp thoại nữa - DeviceRuntime.ensure() đã tự động kích hoạt tải lên.
     */
    private var crashDialog: AlertDialog? = null

    private fun checkCrashReport() {
        if (!CrashDetector.hasPending(this)) return

        // Phiên bản riêng tư chỉ cục bộ EU: không hiện hộp thoại xin phép tải ra ngoài, dọn thẳng dấu vết crash còn sót
        if (LocalOnlyGuard.enabled) {
            CrashDetector.readAndClear(this)
            return
        }

        // Màn hình khóa học tập toàn màn hình hướng tới bé, không hiện hộp thoại cấp quyền riêng tư mức phụ huynh
        if (this is GateActivity) return

        // Đã đồng ý: DeviceRuntime.ensure() đã tự động kích hoạt tải lên, không cần thao tác thêm
        if (Prefs.crashUploadConsent(this)) return

        // Đã từ chối rõ ràng trước đó: dọn sạch dấu vết crash còn sót, không làm phiền lại
        if (Prefs.crashUploadConsentAsked(this)) {
            CrashDetector.readAndClear(this)
            return
        }

        // Chưa đồng ý: hiện hộp thoại xin phép đồng ý
        val summary = CrashDetector.readAndClear(this)
        crashDialog?.dismiss()
        crashDialog = AlertDialog.Builder(this)
            .setTitle("🚨 Đã xảy ra sự cố ở lần chạy trước")
            .setMessage(
                "Bạn có cho phép tải lên nhật ký lỗi để giúp khắc phục sự cố không?\n\n" +
                "Bao gồm: dấu vết ngăn xếp lỗi, kiểu thiết bị, phiên bản Android, số phiên bản ứng dụng\n" +
                "Không bao gồm: nội dung ngân hàng câu hỏi, mật khẩu quản lý, lịch sử trả lời, IP mạng LAN\n\n" +
                "Nhật ký sẽ được tải lên máy chủ do nhà phát triển tự lưu trữ và có thể tắt bất cứ lúc nào trong «Cài đặt → Báo cáo sự cố»."
            )
            .setPositiveButton("Đồng ý và tải lên") { _, _ ->
                Prefs.setCrashUploadConsent(this, true)
                Prefs.setCrashUploadConsentAsked(this, true)
                val endpoint = Prefs.crashEndpoint(this)
                val token = Prefs.crashToken(this)
                // Ghi lại dấu vết: nếu đã cấu hình endpoint thì luồng tải lên sẽ đọc, nếu chưa cấu hình thì giữ lại để lần khởi động sau tải bù
                CrashDetector.writePending(this, summary)
                if (endpoint.isNotBlank()) {
                    Diag.uploadPendingCrash(this, endpoint, token)
                    android.widget.Toast.makeText(this, "Đang tải lên nhật ký lỗi, cảm ơn phản hồi của bạn!", android.widget.Toast.LENGTH_SHORT).show()
                } else {
                    android.widget.Toast.makeText(this, "Đã ghi nhận sự đồng ý, vui lòng điền địa chỉ tải lên trong trang cài đặt để có hiệu lực.", android.widget.Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton("Không") { _, _ ->
                Prefs.setCrashUploadConsentAsked(this, true)
            }
            .setCancelable(false)
            .show()
    }

    private val onApkReady: (Updater.Info) -> Unit = { info ->
        if (this !is GateActivity) {
            val newer = Updater.newerThanCurrent(this, info)
            if (newer != null) pushUpdatePrompt(newer)
        }
    }

    private fun pushUpdatePrompt(newer: Updater.Info) {
        val autoDownload = Updater.resolveAutoDownloadSetting(Prefs.autoDownloadUpdate(this), LocalOnlyGuard.enabled)
        val ready = Updater.isApkReady(this, newer)
        if (!Updater.shouldPromptOnDevice(autoDownload, ready, newer.force)) return
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            val raw = DeviceBridge(this).updateInfo()
            if (raw.isEmpty()) return@runOnUiThread
            if (newer.force) {
                val intent = Intent(this, UpdateActivity::class.java).putExtra("payload", raw)
                if (ready) intent.putExtra("apkPath", ApkInstaller.apkFile(this).absolutePath)
                startActivity(intent)
            } else {
                val view = if (!webReleased) web else null
                view?.evaluateJavascript("window.SOTV_UPDATE&&SOTV_UPDATE($raw)", null)
            }
        }
    }

    private fun checkUpdate() {
        if (this is GateActivity) return
        Updater.check(this) { info ->
            val newer = Updater.newerThanCurrent(this, info) ?: return@check
            pushUpdatePrompt(newer)
        }
    }

    private fun createWeb() {
        val created = WebShell(this).createOrNull(Prefs.localBase(this) + "#/$page")
        if (created == null) {
            web = null
            webReleased = true
            setContentView(WebShell.buildUnavailableView(
                context = this,
                title = "Thiết bị này thiếu WebView hệ thống",
                onRetry = { createWeb() },
                onExit = { finish() }
            ))
            return
        }
        web = created
        created.addJavascriptInterface(DeviceBridge(this, false, created), "SOTVNative")
        setContentView(created)
        created.requestFocus()
        webReleased = false
    }

    override fun onStop() {
        super.onStop()
        MediaPause.release(this)
        SpeechReader.stop()
        // Không được hủy WebView khi đang chờ màn hình nhập liệu native (câu điền khuyết) trả đáp án về:
        // TvTextInputActivity / InputSupport sẽ ghi kết quả về WebView hiện tại; sau khi destroy() ngữ cảnh JS biến mất,
        // toàn bộ dữ liệu gửi lại rơi vào instance đã chết, biểu hiện là "nhấn xác nhận quay lại câu hỏi vẫn trống trơn" (#64 / #77 / #80 / #84).
        val awaitingInput = InputSupport.active || AnswerInput.active
        val current = web
        if (DeviceBridge.isTv(this) && current != null && !webReleased && !awaitingInput) {
            (current.parent as? android.view.ViewGroup)?.removeView(current)
            current.destroy()
            web = null
            webReleased = true
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (handleWatchdogRevive(intent)) return
        val reason = intent?.getStringExtra("reason")
        page = if (this is GateActivity && reason != null) gateLearningPage(reason) else "quiz"
        val current = if (!webReleased) web else null
        if (current != null) {
            current.loadUrl(Prefs.localBase(this) + "#/$page")
            current.evaluateJavascript("window.SOTV_RESUME&&SOTV_RESUME()", null)
        }
    }

    override fun onPause() {
        super.onPause()
        InlineVoiceInput.cancel()
        Updater.removeApkReadyListener(onApkReady)
        if (!webReleased) {
            web?.evaluateJavascript("window.SOTV_PAUSE&&SOTV_PAUSE()", null)
            web?.onPause()
        }
    }

    /** Android 12+ tự động ẩn cửa sổ nổi TYPE_APPLICATION_OVERLAY của bên thứ ba (TikTok/YouTube...) khi đang làm bài */
    private fun syncHideOverlayWindows() {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.S) return
        val shouldHide = try {
            val cfg = DeviceRuntime.store.config()
            cfg.optBoolean("supervisionEnabled", true) && !DeviceRuntime.learning.status().optBoolean("free")
        } catch (_: Exception) {
            this is GateActivity
        }
        try { window.setHideOverlayWindows(shouldHide) } catch (_: Exception) { }
    }

    override fun onResume() {
        super.onResume()
        syncHideOverlayWindows()
        if (!webReleased) web?.onResume()
        // Thử lại một lần khôi phục tắt tiếng còn sót khi ở foreground (khi không ở foreground hệ thống có thể chặn ghi âm lượng).
        MediaPause.recover(this)
        if (Prefs.onboarded(this)) GateService.ensureRunning(this, "app")
        if (this is GateActivity && !DeviceRuntime.learning.status().optBoolean("free")) MediaPause.pause(this)
        if (webReleased) createWeb()
        if (this !is GateActivity) Updater.addApkReadyListener(onApkReady)
        checkUpdate()
        if (!webReleased) web?.evaluateJavascript("window.SOTV_RESUME&&SOTV_RESUME()", null)
    }

    fun showNavigationBlocked(): Boolean {
        val current = if (!webReleased) web else null
        return if (current != null) LearningNavigation.showBlockedNotice(current) else false
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // #143: Trên Skyworth A5D Pro / Coocaa sau khi bật "Bắt buộc dùng trang học toàn màn hình", phím nguồn trên điều khiển bị trang toàn màn hình nuốt mất.
        // Không trang nào xử lý phím nguồn / ngủ, trả nguyên vẹn lại cho hệ thống; trang học toàn màn hình tự thoát trước để nhường luồng tắt máy bình thường cho firmware.
        if (isPowerKey(event.keyCode)) {
            if (event.action == KeyEvent.ACTION_DOWN && this is GateActivity) {
                Diag.info("Gate", "Phím nguồn điều khiển: thoát trang học toàn màn hình, giao lại cho hệ thống xử lý")
                GateService.onPowerKeyExit()
                finish()
            }
            return super.dispatchKeyEvent(event)
        }
        // Điện thoại / máy tính bảng nhường phím điều hướng và Enter cho ô nhập trên trang web, chỉ chặn phím Quay lại để gọi window.TV.back()
        if (!DeviceBridge.isTv(this) && event.keyCode != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(event)
        val view = if (!webReleased) web else null
        return remote.handle(view, event) || super.dispatchKeyEvent(event)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (InlineVoiceInput.onPermissionResult(this, requestCode, grantResults)) return
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
    }

    override fun onDestroy() {
        InlineVoiceInput.cancel()
        crashDialog?.dismiss()
        crashDialog = null
        val current = web
        if (current != null && !webReleased) {
            (current.parent as? android.view.ViewGroup)?.removeView(current)
            current.destroy()
            web = null
            webReleased = true
        }
        super.onDestroy()
    }

    companion object {
        const val EXTRA_WATCHDOG_REVIVE = "watchdog_revive"

        /** Phím nguồn / ngủ / chờ: không trang nào được phép chặn, nếu không TV sẽ không tắt được máy (#143) */
        fun isPowerKey(code: Int): Boolean = code == KeyEvent.KEYCODE_POWER || code == KeyEvent.KEYCODE_SLEEP ||
            code == KeyEvent.KEYCODE_SOFT_SLEEP
    }
}
