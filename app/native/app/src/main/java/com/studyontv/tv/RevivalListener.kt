package com.studyontv.tv

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.UserManager
import android.provider.Settings
import android.service.notification.NotificationListenerService

/**
 * Kênh hồi sinh qua NotificationListener.
 *
 * Hệ thống sẽ giữ quyền "Truy cập thông báo" và tự bind lại dịch vụ này sau khi tiến trình bị dừng cưỡng bức: dọn dẹp chế độ chờ trên Xiaomi,
 * hoặc một số firmware bấm Home để buộc dừng, đều sẽ ngắt bind trước rồi kéo dịch vụ trở lại sau khoảng 0,5 giây. Tận dụng lần bind này
 * để khởi động lại [GateService], giúp việc tính giờ và chặn tiếp tục hoạt động. Dịch vụ không đọc, không lưu, không tải lên bất kỳ nội dung thông báo nào,
 * và cũng không phụ thuộc vào bản thân thông báo - chỉ dùng vòng đời bind của hệ thống.
 *
 * Cần cấp quyền một lần (trong Cài đặt hệ thống của TV có thể không có mục này):
 *   adb shell cmd notification allow_listener com.studyontv.tv/com.studyontv.tv.RevivalListener
 *
 * Kênh này chỉ có nhiệm vụ "kéo tiến trình trở lại". Nếu firmware đồng thời xóa dịch vụ trợ năng khỏi
 * enabled_accessibility_services, ứng dụng không có WRITE_SECURE_SETTINGS nên không thể tự ghi lại,
 * vẫn cần phụ huynh bật lại hoặc cho phép trong danh sách tự khởi chạy / chạy nền của hệ thống.
 */
class RevivalListener : NotificationListenerService() {
    private val handler = Handler(Looper.getMainLooper())
    private var checking = false
    private var attempt = 0
    private var watchingUnlock = false
    private val check = Runnable { checkGate() }
    private val unlocked = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) = startRecovery("user unlocked")
    }

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                val filter = IntentFilter(Intent.ACTION_USER_UNLOCKED)
                if (Build.VERSION.SDK_INT >= 33) registerReceiver(unlocked, filter, Context.RECEIVER_NOT_EXPORTED)
                else registerReceiver(unlocked, filter)
                watchingUnlock = true
            } catch (_: Exception) { }
        }
        log("created")
        startRecovery("service created")
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        connected = true
        log("connected")
        // Khi tiến trình bị firmware buộc dừng và được NotificationListener kéo lên trước (#219), tranh thủ tự phục hồi Trợ năng + ADB
        if (Prefs.onboarded(this)) GuardSync.healThrottled(this)
        startRecovery("listener connected")
    }

    override fun onListenerDisconnected() {
        connected = false
        log("disconnected")
        super.onListenerDisconnected()
    }

    private fun startRecovery(reason: String) {
        if (checking) {
            if (reason == "user unlocked" || reason == "listener connected") {
                handler.removeCallbacks(check)
                attempt = 0
                log("recovery accelerated: $reason")
                handler.post(check)
            }
            return
        }
        checking = true
        attempt = 0
        log("recovery start: $reason")
        handler.post(check)
    }

    private fun checkGate() {
        if (!checking) return
        // Khi bộ nhớ thông tin xác thực chưa mở khóa thì không đọc được onboarded; chờ broadcast mở khóa trước, đừng lãng phí cửa sổ thời gian vào các lần thử lại vô ích.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
            !(getSystemService(Context.USER_SERVICE) as UserManager).isUserUnlocked) {
            if (attempt < DELAYS.size) handler.postDelayed(check, DELAYS[attempt++])
            else finish("still locked")
            return
        }
        if (GateService.running) { finish("gate running"); return }
        if (!Prefs.onboarded(this)) { finish("not onboarded"); return }
        GateService.ensureRunning(this, "listener")
        if (attempt >= DELAYS.size) { finish("retry window exhausted"); return }
        handler.postDelayed(check, DELAYS[attempt++])
    }

    private fun finish(result: String) {
        checking = false
        handler.removeCallbacks(check)
        log("recovery done: $result (gate=${GateService.running})")
    }

    /** Quá trình hồi sinh thường xảy ra trước khi DeviceRuntime khởi tạo, Diag chưa ghi được; cần ghi thêm một dòng vào logcat. */
    private fun log(message: String) {
        android.util.Log.i("StudyOnTV-Revival", message)
        Diag.info("Service", "RevivalListener: $message")
    }

    override fun onDestroy() {
        checking = false
        connected = false
        handler.removeCallbacks(check)
        if (watchingUnlock) try { unregisterReceiver(unlocked) } catch (_: Exception) { }
        watchingUnlock = false
        super.onDestroy()
    }

    companion object {
        /** Lần đầu kiểm tra ngay, sau đó giãn dần khoảng cách, chốt trong khoảng 2 phút (cùng bậc với cửa sổ hồi sinh của Aerial). */
        private val DELAYS = longArrayOf(2_000, 5_000, 10_000, 20_000, 40_000, 60_000)

        @Volatile var connected = false
            private set

        /** Đã nằm trong danh sách "Truy cập thông báo" của hệ thống hay chưa (không đồng nghĩa hiện đang kết nối). */
        fun enabled(context: Context): Boolean = try {
            val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
            val me = ComponentName(context, RevivalListener::class.java)
            flat?.split(':')?.any { entry ->
                val parsed = ComponentName.unflattenFromString(entry) ?: return@any false
                parsed.packageName == me.packageName && parsed.className == me.className
            } == true
        } catch (_: Exception) { false }

        fun component(context: Context): String =
            ComponentName(context, RevivalListener::class.java).flattenToString()

        fun adbCommand(context: Context): String =
            "adb shell cmd notification allow_listener ${component(context)}"
    }
}
