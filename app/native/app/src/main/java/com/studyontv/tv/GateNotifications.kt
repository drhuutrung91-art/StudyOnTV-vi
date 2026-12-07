package com.studyontv.tv

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock

/** Vào foreground service sớm nhất có thể: Android 8+ yêu cầu phải gọi startForeground trong vòng 5 giây sau startForegroundService, tuyệt đối không được đặt sau bước khởi tạo cơ sở dữ liệu (#166) */
internal fun GateService.enterForegroundNotification() {
    val channelId = "sotv_gate"
    if (Build.VERSION.SDK_INT >= 26 && !foregroundChannelCreated) {
        runCatching {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            manager?.createNotificationChannel(NotificationChannel(channelId, "Quản lý thời gian sử dụng", NotificationManager.IMPORTANCE_LOW))
            foregroundChannelCreated = true
        }
    }
    val pi = runCatching {
        PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }.getOrNull()
    val notification = runCatching {
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, channelId) else Notification.Builder(this)
        builder.setContentTitle("Học Trước Xem Sau · Đang quản lý thời gian sử dụng").setContentText("Nhấn để mở nhiệm vụ học tập")
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .apply { if (pi != null) setContentIntent(pi) }
            .setOngoing(true).build()
    }.getOrElse {
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, channelId) else Notification.Builder(this)
        builder.setSmallIcon(android.R.drawable.ic_lock_idle_alarm).setOngoing(true).build()
    }
    try {
        if (Build.VERSION.SDK_INT >= 34) startForeground(1001, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1001, notification)
    } catch (e: Exception) {
        runCatching { Diag.warn("Service", "startForeground failed: ${e.javaClass.simpleName} ${e.message ?: ""}") }
    }
}

/**
 * Mục phụ #17: Khi thiếu toàn bộ quyền cửa sổ nổi / Trợ năng / Truy cập sử dụng, việc tính giờ và chặn đều không hoạt động.
 * Chỉ nhắc một lần sau khi mất hoàn toàn khả năng giám sát liên tục CAPABILITY_GRACE_MS, xóa thông báo sau khi khôi phục quyền.
 */
internal fun GateService.trackCapabilityImpl(monitoring: Boolean, now: Long) {
    if (monitoring) {
        capabilityMissingSince = -1L
        if (capabilityMissingNotified) {
            capabilityMissingNotified = false
            try { (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(1006) } catch (_: Exception) { }
            Diag.info("Gate", "Quyền giám sát đã được khôi phục, xóa thông báo thiếu quyền")
        }
        return
    }
    if (capabilityMissingSince < 0) { capabilityMissingSince = now; return }
    if (capabilityMissingNotified || now - capabilityMissingSince < GateService.CAPABILITY_GRACE_MS) return
    if (!Prefs.onboarded(this)) return
    capabilityMissingNotified = true
    Diag.warn("Gate", "no capability: thiếu cả Cửa sổ nổi / Trợ năng / Truy cập sử dụng -> tính giờ và chặn đều không hoạt động, đã thông báo phụ huynh")
    try {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "sotv_gate_alert"
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(
            NotificationChannel(channelId, "Nhắc nhở học tập", NotificationManager.IMPORTANCE_HIGH))
        val pi = PendingIntent.getActivity(this, 6, Intent(this, OnboardingActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, channelId) else Notification.Builder(this)
        manager.notify(1006, builder.setContentTitle("Quản lý thời gian sử dụng chưa hoạt động")
            .setContentText("Thiếu quyền cửa sổ nổi, tính giờ và chặn làm bài sẽ không hoạt động, nhấn vào đây để bật")
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm).setContentIntent(pi)
            .setAutoCancel(true).setOnlyAlertOnce(true).build())
    } catch (e: Exception) { Diag.error("Gate", "cannot notify missing capability", e) }
}

internal fun GateService.checkOverlayPermissionImpl() {
    val supervisionEnabled = monitorConfig?.optBoolean("supervisionEnabled", true) ?: return
    val now = SystemClock.elapsedRealtime()
    if (lastOverlayCheckAt >= 0 && now - lastOverlayCheckAt < 60_000L) return
    lastOverlayCheckAt = now
    val p = getSharedPreferences("sotv", Context.MODE_PRIVATE)
    val wasGranted = p.getBoolean("overlay_was_granted", false)
    val granted = GateOverlay.canDraw(this)
    if (granted && !wasGranted) {
        p.edit().putBoolean("overlay_was_granted", true).apply()
    }
    when (GatePresentation.overlayPermissionAlertAction(supervisionEnabled, wasGranted, granted)) {
        GatePresentation.OverlayAlertAction.CANCEL_ALERT -> {
            try { (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(1003) } catch (_: Exception) { }
            return
        }
        GatePresentation.OverlayAlertAction.NONE -> return
        GatePresentation.OverlayAlertAction.NOTIFY_REVOKED -> {
            p.edit().putBoolean("overlay_was_granted", false).apply()
            Diag.warn("Gate", "overlay permission was revoked by system")
            try {
                val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                val channelId = "sotv_gate_alert"
                if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(
                    NotificationChannel(channelId, "Nhắc nhở học tập", NotificationManager.IMPORTANCE_HIGH))
                val pi = PendingIntent.getActivity(this, 2, Intent(this, OnboardingActivity::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, channelId) else Notification.Builder(this)
                manager.notify(1003, builder.setContentTitle("Thiếu quyền cửa sổ nổi, chặn làm bài có thể đã dừng")
                    .setContentText("Trẻ có thể đã vượt giới hạn thời gian, nhấn vào đây để cấp lại quyền cửa sổ nổi")
                    .setSmallIcon(android.R.drawable.ic_lock_idle_alarm).setContentIntent(pi)
                    .setAutoCancel(true).setOnlyAlertOnce(true).build())
            } catch (e: Exception) { Diag.error("Gate", "cannot notify overlay revoked", e) }
        }
    }
}

internal fun GateService.checkAccessibilityLostImpl() {
    val now = SystemClock.elapsedRealtime()
    // Kiểm tra mỗi 5 giây để tự khôi phục nhanh khi bị mất quyền; thông báo vẫn chỉ gửi một lần khi chuyển từ có sang mất
    if (lastAccessibilityCheckAt >= 0 && now - lastAccessibilityCheckAt < 5_000L) return
    lastAccessibilityCheckAt = now
    val p = getSharedPreferences("sotv", Context.MODE_PRIVATE)
    val wasEnabled = p.getBoolean("accessibility_was_enabled", false)
    val nowEnabled = WatchAccessibilityService.enabled(this)
    val lost = !nowEnabled && (wasEnabled || p.getBoolean("accessibility_lost", false))
    p.edit().putBoolean("accessibility_was_enabled", nowEnabled).putBoolean("accessibility_lost", lost).apply()
    if (nowEnabled) (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(1005)
    if (nowEnabled) return
    // Khi đang mất quyền thì thử ghi lại định kỳ mỗi 4 giây (tránh bị bỏ trống nếu lần ghi đầu chạy trước khi hệ thống ổn định)
    if (lost && GuardSync.canAttemptSecureWrite(GuardSync.hasWriteSecureSettings(this))) {
        GuardSync.healThrottled(this, GuardSync.LOST_RETRY_MS)
    }
    if (!wasEnabled) return
    try {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "sotv_gate_alert"
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(
            NotificationChannel(channelId, "Nhắc nhở học tập", NotificationManager.IMPORTANCE_HIGH))
        val pi = PendingIntent.getActivity(this, 5, Intent(this, OnboardingActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, channelId) else Notification.Builder(this)
        manager.notify(1005, builder
            .setContentTitle("Thiếu quyền Trợ năng, chặn làm bài có thể đã dừng")
            .setContentText("Trẻ có thể đã vượt giới hạn thời gian, nhấn vào đây để bật lại dịch vụ Trợ năng")
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentIntent(pi).setAutoCancel(true).setOnlyAlertOnce(false).build())
        val lostCount = Prefs.accessibilityLostCount(this) + 1
        Prefs.setAccessibilityLostCount(this, lostCount)
        Prefs.setAccessibilityLostAt(this, System.currentTimeMillis())
        Diag.warn("Gate", "accessibility permission lost, notified parent count=$lostCount")
    } catch (e: Exception) { Diag.error("Gate", "cannot notify accessibility lost", e) }
}

internal fun GateService.notifyGateFallbackImpl(reason: String) {
    try {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "sotv_gate_alert"
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(
            NotificationChannel(channelId, "Nhắc nhở học tập", NotificationManager.IMPORTANCE_HIGH))
        val intent = Intent(this, GateActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra("reason", reason)
        val pi = PendingIntent.getActivity(this, 1, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, channelId) else Notification.Builder(this)
        // Đưa lời giải thích nguyên nhân thất bại dễ hiểu vào nội dung thông báo để phụ huynh thấy được vì sao chưa bật trang học mà không cần xuất nhật ký chẩn đoán
        val why = GatePresentation.failureSummary(OverlayAccess.canDraw(this), WatchAccessibilityService.connected, Build.VERSION.SDK_INT)
        manager.notify(1002, builder.setContentTitle("Đã đến giờ học rồi")
            .setContentText("Chưa tự động mở trang học ($why), nhấn vào đây để bắt đầu làm bài")
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm).setContentIntent(pi)
            .setAutoCancel(true).setOnlyAlertOnce(gateFailures < 3).build())
        Diag.warn("Gate", "fallback notification posted reason=$reason why=$why failures=$gateFailures")
    } catch (e: Exception) { android.util.Log.w("StudyOnTV", "Cannot post fallback notification", e) }
}
