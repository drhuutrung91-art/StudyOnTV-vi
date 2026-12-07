package com.studyontv.tv

import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.View

class GateService : Service() {
    internal val handler = Handler(Looper.getMainLooper())
    internal lateinit var monitorHandler: Handler
    private lateinit var monitorThread: HandlerThread
    @Volatile internal var monitorStopped = false
    internal var monitorBusy = false
    internal var monitorAgain = false
    internal var monitorGeneration = 0L
    internal var monitorConfig: org.json.JSONObject? = null
    internal var monitorChild: String? = null
    internal var lastTickElapsed = SystemClock.elapsedRealtime()
    internal var lastTickUptime = SystemClock.uptimeMillis()
    @Volatile internal var wasUsing = false
    internal var lastGate = 0L
    internal var lastFallbackNotify = 0L
    internal var lastFallbackActivityAt = 0L
    /** Thời điểm lần gần nhất chủ động chuyển sang trang học tập toàn màn hình (#122), tránh gọi startActivity lặp lại trong khoảng chống rung 1.8 giây */
    @Volatile internal var lastFullscreenAt = 0L
    @Volatile internal var gateFailures = 0
    @Volatile internal var lastGateError = ""
    @Volatile internal var lastGateErrorAt = -1L
    /** Trạng thái của vòng tick trước: mediaTick / diagnostics dùng nó để phán đoán thuần túy "việc tắt tiếng có đồng nguồn không" */
    @Volatile internal var freeNow = false
    @Volatile internal var gateExpectedNow = false
    @Volatile internal var settingsBlockedNow = false
    internal var lastDiag = ""
    internal var lastAccessibilityCheckAt = -1L
    internal var lastOverlayCheckAt = -1L
    internal var lastTelemetryCheckAt = 0L
    internal var countdownActiveAt = -1L
    internal var countdownPackage: String? = null
    internal var lastAwake: Boolean? = null
    /** Thời điểm bắt đầu "không có bất kỳ năng lực giám sát nào" / đã nhắc nhở hay chưa (#17: không được mất tác dụng âm thầm) */
    internal var capabilityMissingSince = -1L
    internal var capabilityMissingNotified = false
    @Volatile internal var foregroundPackage: String? = null
    @Volatile internal var ownActivityForeground = false
    @Volatile internal var monitoringNow = false
    /** Danh sách trắng "ứng dụng không đếm giờ" đọc được trong vòng tick này (trình bảo vệ màn hình / app học trực tuyến) */
    internal var whitelistNow: Set<String> = emptySet()
    /** Nhịp tim đếm giờ xem: thời điểm bật máy khi ghi đĩa lần trước, và lần trước có ghi là "đang đếm giờ" không (#148) */
    internal var lastBeatAt = 0L
    internal var beatCounting = false
    /** Màn hình có đang sáng không: khi TCL TV "tắt máy chưa ngắt điện" thì PowerManager vẫn báo interactive, phải kết hợp broadcast và trạng thái hiển thị */
    @Volatile internal var screenOn = true
    /** Sau khi nhận broadcast tắt máy của hệ thống thì cấm kéo trang học tập toàn màn hình hoặc lớp phủ lên làm sáng màn hình nữa (ST-002 / GitHub #143) */
    @Volatile internal var shuttingDown = false
    /** Mốc thời gian hết hạn nhường sau khi bấm nút nguồn điều khiển từ xa thoát trang học tập toàn màn hình (elapsedRealtime), tránh tick tiếp theo kéo lại ngay */
    @Volatile internal var powerExitUntil = 0L
    internal var screenReceiverRegistered = false
    internal var accessibilityObserver: ContentObserver? = null
    internal var foregroundChannelCreated = false
    internal var launcherPkgCache: String? = null
    internal var launcherClassCache: String? = null
    internal var launcherPkgAt = -1L
    internal var anchor: View? = null
    // Tên trường dùng cho HomeNavigationUiRegression đọc bằng reflection, cấm đổi tên
    private lateinit var overlay: GateOverlay
    internal val countdown by lazy { CountdownOverlay(this) }

    internal fun currentOverlay(): GateOverlay = overlay
    internal fun overlayOrNull(): GateOverlay? = if (::overlay.isInitialized) overlay else null

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val pending = goAsync()
            val finished = java.util.concurrent.atomic.AtomicBoolean(false)
            val settle = { if (finished.compareAndSet(false, true)) pending.finish() }
            try { handleScreenBroadcast(intent, settle) }
            catch (e: Exception) { settle(); Diag.error("Gate", "screen state failed", e) }
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            try { checkForegroundImpl() } catch (e: Exception) { android.util.Log.e("StudyOnTV", "Screen time check failed", e) }
            handler.postDelayed(this, 1000)
        }
    }

    private val mediaTick = object : Runnable {
        override fun run() {
            runMediaTickImpl()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate() {
        super.onCreate()
        // #166: TV RAM 2GB khởi động lại chậm về IO sau khi bị buộc dừng, tranh thủ gọi startForeground trước mọi thao tác cơ sở dữ liệu/đĩa để tránh crash quá hạn 5 giây
        enterForegroundNotification()
        DeviceRuntime.ensure(this)
        PeerDiscovery.start(this, DeviceRuntime.store)
        UninstallGuard.restoreOwnerPolicy(this)
        overlay = GateOverlay(this, GateOverlay.applicationWindowType())
        instance = this
        // Tạo lại dịch vụ = một lượt mới, bộ đếm thời gian lệch nguồn giữa tắt tiếng / bật Gate bắt đầu lại từ 0
        AudioController.reset()
        Prefs.setServiceRunning(this, true)
        // Broadcast bật/tắt màn hình và tắt máy: dùng để nhận diện TCL "tắt máy chưa ngắt điện" và kìm việc kéo lại khi bấm nút nguồn tắt máy trên Skyworth v.v. (ST-002 / ST-112)
        try {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SHUTDOWN)
                addAction("android.intent.action.QUICKBOOT_POWEROFF")
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(screenReceiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                registerReceiver(screenReceiver, filter)
            }
            screenReceiverRegistered = true
        } catch (e: Exception) { Diag.warn("Gate", "cannot register screen receiver: ${e.message}") }
        registerAccessibilityObserver()
        MediaPause.recover(this)
        checkOverlayPermissionImpl()
        checkAccessibilityLostImpl()   // Khởi động lại sau khi tiến trình bị kill, kiểm tra dịch vụ trợ năng có bị hệ thống xóa mất không
        Diag.info("Service", "GateService started via=$startVia")
        Watchdog.serviceStarted(this, startVia)
        Watchdog.schedule(this)
        Watchdog.scheduleAlarm(this)
        // Tiến trình lần trước đã bị firmware kill trực tiếp: bù trừ lại thời lượng xem trong khoảng thời gian bị chết trước khi bắt đầu tick bình thường
        monitorThread = HandlerThread("sotv-gate-state").apply { start() }
        monitorHandler = Handler(monitorThread.looper)
        monitorHandler.post { try { recoverWatchGapImpl() } catch (e: Exception) { Diag.error("Gate", "usage recovery failed", e) } }
        handler.post(tick)
        handler.postDelayed(mediaTick, 1000)
    }

    /**
     * Theo dõi cài đặt Trợ năng: khi firmware như Xiaomi tự tắt dịch vụ trợ năng, chỉ ghi vào Settings.Secure
     * mà không phát broadcast. Lắng nghe 2 khóa này giúp tự phục hồi trong vài mili-giây thay vì chờ vòng quét 5 giây.
     */
    private fun registerAccessibilityObserver() {
        if (accessibilityObserver != null) return
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                GuardSync.onAccessibilitySettingsChanged(this@GateService)
            }
        }
        try {
            contentResolver.registerContentObserver(
                Settings.Secure.getUriFor(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES), false, observer)
            contentResolver.registerContentObserver(
                Settings.Secure.getUriFor(Settings.Secure.ACCESSIBILITY_ENABLED), false, observer)
            accessibilityObserver = observer
        } catch (e: Exception) {
            Diag.warn("Gate", "cannot register accessibility observer: ${e.javaClass.simpleName}")
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        enterForegroundNotification()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /** Khi vuốt đóng ứng dụng từ "Ứng dụng gần đây" trên điện thoại, một số hệ thống sẽ dừng lây dịch vụ; tự động kéo chạy lại sau 2 giây */
    override fun onTaskRemoved(rootIntent: Intent?) {
        scheduleRestart(this, 2000)
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        monitorStopped = true
        if (::monitorHandler.isInitialized) {
            val clearBeat = !wasUsing
            monitorHandler.post {
                try { DeviceRuntime.learning.flushUsage() } catch (_: Exception) { }
                if (clearBeat) Prefs.clearWatchBeat(this)
            }
            monitorThread.quitSafely()
        }
        try { PeerDiscovery.stop() } catch (_: Exception) { }
        if (Prefs.onboarded(this)) scheduleRestart(this, 5000)
        handler.removeCallbacks(tick); handler.removeCallbacks(mediaTick)
        if (screenReceiverRegistered) {
            try { unregisterReceiver(screenReceiver) } catch (_: Exception) { }
            screenReceiverRegistered = false
        }
        accessibilityObserver?.let {
            try { contentResolver.unregisterContentObserver(it) } catch (_: Exception) { }
            accessibilityObserver = null
        }
        if (::overlay.isInitialized) overlay.destroy()
        WatchAccessibilityService.hideGate(); countdown.destroy(); updateAnchorImpl(false)
        if (GatePresentation.shouldReleaseAllMuteOnDestroy(Foreground.learningActivity() != null)) {
            MediaPause.releaseAll(this)
        } else {
            MediaPause.release(this)
        }
        instance = null
        Prefs.setServiceRunning(this, false)
        Diag.warn("Service", "GateService destroyed at uptime=${SystemClock.uptimeMillis() / 1000}s")
        super.onDestroy()
    }

    companion object {
        /** Khi không có năng lực giám sát nào, kéo dài bao lâu mới nhắc phụ huynh (tránh vừa bật máy / vừa cài xong đã bật nhắc) */
        internal const val CAPABILITY_GRACE_MS = 300_000L
        // Tên trường dùng cho HomeNavigationUiRegression đọc bằng reflection, cấm đổi tên
        @Volatile private var instance: GateService? = null
        @Volatile private var startVia = "app"

        /** Ứng dụng bị kiểm soát mà trẻ thực sự dùng gần nhất: dùng để khôi phục màn hình sau khi trả lời mở khóa (#68 / #74) */
        @Volatile private var lastActivePackage: String? = null
        fun rememberActive(pkg: String) { lastActivePackage = pkg }
        fun rememberedActive(): String? = lastActivePackage
        val running: Boolean get() = instance != null

        fun start(context: Context) {
            val intent = Intent(context, GateService::class.java)
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent) else context.startService(intent)
        }

        /** Khởi chạy không ném ngoại lệ: khởi chạy foreground service từ nền trên Android 12+ có thể bị từ chối (thường được phép khi có quyền cửa sổ nổi / trợ năng) */
        fun ensureRunning(context: Context, via: String = "") {
            if (instance != null || !Prefs.onboarded(context)) return
            if (via.isNotEmpty()) startVia = via
            try { start(context) } catch (e: Exception) { android.util.Log.w("StudyOnTV", "GateService restart refused", e) }
        }

        fun scheduleRestart(context: Context, delayMs: Long) {
            try {
                val intent = Intent(context, GateService::class.java)
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                val pending = if (Build.VERSION.SDK_INT >= 26) PendingIntent.getForegroundService(context, 7, intent, flags)
                    else PendingIntent.getService(context, 7, intent, flags)
                val alarm = context.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
                alarm.set(android.app.AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + delayMs, pending)
            } catch (e: Exception) { android.util.Log.w("StudyOnTV", "Cannot schedule restart", e) }
        }

        fun hasGate(): Boolean = WatchAccessibilityService.hasGate() || instance?.overlay?.isShowing == true
        fun presentedOverlay(): Boolean = instance?.overlay?.presenting() == true
        fun showNavigationBlocked(): Boolean = instance?.overlay?.showNavigationBlocked() == true

        /** Tự kiểm tra năng lực trong bảng điều khiển phụ huynh; không phụ thuộc dịch vụ có đang chạy hay không */
        fun diagnostics(context: Context): org.json.JSONObject = buildGateDiagnostics(context, instance)

        fun hideGates() {
            Handler(Looper.getMainLooper()).post { instance?.overlay?.hide(); WatchAccessibilityService.hideGate() }
        }

        fun onOwnActivityResumed() {
            SystemSettingsGuard.revoke()
            Handler(Looper.getMainLooper()).post {
                if (InputSupport.active) { instance?.overlay?.suspend(); WatchAccessibilityService.suspendGate() }
                else { instance?.overlay?.hide(); WatchAccessibilityService.hideGate() }
            }
        }

        /** Khi cài đặt bản cập nhật thì cho qua trang xác nhận cài đặt hệ thống trong 2 phút, tránh cổng kiểm soát che mất nút cài đặt */
        fun allowInstallPage() {
            instance?.let { service ->
                SystemSettingsGuard.grant()
                service.wasUsing = false
            }
            hideGates()
        }

        fun openingSystemPage(parentAuthorized: Boolean = false) {
            if (parentAuthorized) AdminAuth.markVerified()
            instance?.let { service ->
                val canIdentify = WatchAccessibilityService.connected || Foreground.hasUsageAccess(service)
                val status = DeviceRuntime.learning.status()
                val unlimited = status.optJSONObject("override")?.optString("mode") == "indefinite"
                val config = DeviceRuntime.store.config()
                val settingsLocked = config.optBoolean("supervisionEnabled", true) && !unlimited &&
                    config.optBoolean("blockSettingsDuringControl", true)
                if (!parentAuthorized && !AdminAuth.recentlyVerified() && canIdentify && settingsLocked) return
                SystemSettingsGuard.grant()
                service.wasUsing = false
            }
            hideGates()
        }

        /** Khi bấm phím nguồn/ngủ trên điều khiển từ xa để thoát trang học tập toàn màn hình, báo cho Gate vào giai đoạn nhường ngắn (ST-002 / #143) */
        fun onPowerKeyExit(graceMs: Long = GatePresentation.POWER_EXIT_GRACE_MS) {
            instance?.let { service ->
                service.powerExitUntil = SystemClock.elapsedRealtime() + graceMs.coerceAtLeast(0L)
                service.wasUsing = false
            }
            hideGates()
        }

        /** Sau thao tác từ điều khiển từ xa thì kiểm tra lại ngay, không đợi giây tiếp theo; khi khóa thì bỏ khoảng chống rung 1.8 giây */
        fun refreshNow() {
            instance?.let { service -> service.handler.post {
                service.lastGate = 0L
                service.monitorGeneration++
                service.checkForegroundImpl()
            } }
        }

        fun onForegroundChanged(context: Context, pkg: String?) {
            instance?.handler?.post { instance?.checkForegroundImpl() }
        }
    }
}
