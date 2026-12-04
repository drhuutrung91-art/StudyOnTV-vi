package com.studyontv.tv

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import org.json.JSONObject

internal fun GateService.handleScreenBroadcast(intent: Intent?, settled: () -> Unit = {}) {
    monitorGeneration++
    when (intent?.action) {
        Intent.ACTION_SCREEN_ON -> {
            screenOn = true
            shuttingDown = false
            powerExitUntil = 0L
            checkForegroundImpl()
            settled()
        }
        Intent.ACTION_SCREEN_OFF, Intent.ACTION_SHUTDOWN, "android.intent.action.QUICKBOOT_POWEROFF" -> {
            shuttingDown = intent.action != Intent.ACTION_SCREEN_OFF
            screenOn = false
            val countingChild = monitorChild
            val awakeDelta = if (wasUsing) sampleAwakeDelta().second else 0L
            wasUsing = false
            lastBeatAt = SystemClock.elapsedRealtime()
            beatCounting = false
            val beat = Prefs.WatchBeat(false, System.currentTimeMillis(), lastBeatAt, SystemClock.uptimeMillis())
            // 与正在执行的 tick 顺序结算；goAsync 持有广播到 SQLite、日志和心跳落盘完成。
            val posted = monitorHandler.post {
                try {
                    synchronized(DeviceRuntime.learning) {
                        if (awakeDelta > 0 && countingChild == DeviceRuntime.store.activeChild()) DeviceRuntime.learning.consume(awakeDelta)
                        if (lastAwake != false) { DeviceRuntime.learning.awake(false); lastAwake = false }
                        DeviceRuntime.learning.flushUsage()
                    }
                } catch (e: Exception) { Diag.error("Gate", "screen-off settlement failed", e) }
                finally {
                    try { Prefs.setWatchBeat(this, beat) }
                    catch (e: Exception) { Diag.error("Gate", "screen-off heartbeat failed", e) }
                    finally { settled() }
                }
            }
            if (!posted) settled()
            hideAllImpl(); countdown.hide()
        }
        else -> settled()
    }
}

/**
 * Gói HOME được hệ thống phân giải ra: chỉ lưu đệm ngắn 10 giây, tránh mất hiệu lực khi người dùng đổi màn hình chính mặc định hoặc nâng cấp firmware (issue #66).
 */
internal fun GateService.launcherPackage(): String? {
    val now = SystemClock.elapsedRealtime()
    if (launcherPkgAt >= 0 && now - launcherPkgAt < 10_000) return launcherPkgCache
    val home = try {
        packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)?.activityInfo
    } catch (_: Exception) { null }
    launcherPkgCache = home?.packageName
    launcherClassCache = home?.name
    launcherPkgAt = now
    return launcherPkgCache
}

/**
 * Trường hợp "hãng nhét trình phát vào trong gói HOME": bản thân màn hình chính không tính là đang sử dụng, nhưng khi bên trong màn hình chính đang phát âm thanh/video thì tính (#99 / TCL).
 */
internal fun GateService.launcherPlaying(pkg: String): Boolean {
    if (pkg != launcherPackage() && !Foreground.isLauncher(pkg)) return false
    val cls = Foreground.currentClass(pkg)
    if (cls != null && cls != launcherClassCache && !cls.contains("launcher", true) &&
        !cls.startsWith("android.") && !cls.startsWith("androidx.")) return true
    return Playback.hasActive(this)
}

/** Màn hình có đang sáng không; một số TV khi "tắt máy" thì PowerManager vẫn báo interactive, cần xác nhận lại một lần nữa */
internal fun GateService.displayOn(): Boolean = try {
    val manager = getSystemService(Context.DISPLAY_SERVICE) as android.hardware.display.DisplayManager
    @Suppress("DEPRECATION")
    val state = manager.getDisplay(android.view.Display.DEFAULT_DISPLAY)?.state
    // Khi không lấy được trạng thái hiển thị thì xử lý như đang sáng, tránh dừng đếm giờ nhầm
    state == null || state != android.view.Display.STATE_OFF
} catch (_: Exception) { true }

internal fun GateService.exempt(pkg: String, includeLauncher: Boolean = true): Boolean {
    if (pkg == packageName || pkg == "com.android.systemui" || pkg == "android" || pkg.contains("packageinstaller")) return true
    if (pkg.contains("permissioncontroller") || pkg.contains("inputmethod") || pkg.contains("keyboard")) return true
    if (SystemSettingsGuard.isSettings(this, pkg) || pkg in setOf("com.google.android.dialer", "com.android.dialer", "com.android.phone", "com.android.server.telecom", "com.android.emergency")) return true
    // Ứng dụng do phụ huynh chỉ định không đếm giờ (bảo vệ màn hình / học trực tuyến): không trừ thời lượng, không bật câu hỏi, cũng không tắt tiếng
    if (pkg in whitelistNow) return true
    if (!includeLauncher) return false
    val launcher = launcherPackage()
    return pkg == launcher || Foreground.isLauncher(pkg)
}

/** Trạng thái học tập có thể chưa được khởi tạo (khi chỉ xem năng lực thiết bị), chẩn đoán không được báo lỗi vì điều này */
private fun gateFreeState(): Boolean = try { DeviceRuntime.learning.status().optBoolean("free") } catch (_: Throwable) { false }

/** Tự kiểm tra năng lực trong bảng điều khiển phụ huynh; không phụ thuộc dịch vụ có đang chạy hay không */
internal fun buildGateDiagnostics(context: Context, service: GateService?): JSONObject {
    val now = SystemClock.elapsedRealtime()
    val overlay = service?.overlayOrNull()
    val accessibilityGate = WatchAccessibilityService.presentedGate(now)
    val overlayPresenting = overlay?.presenting(now) == true
    val learningActivity = Foreground.learningActivity() != null
    val gateExpected = service?.gateExpectedNow == true
    val free = gateFreeState() && service?.settingsBlockedNow != true
    val mute = MediaPause.active
    val gateVisible = GatePresentation.gateVisible(accessibilityGate, overlayPresenting, learningActivity, gateExpected)
    val mismatch = GatePresentation.inconsistentMute(mute, gateVisible, InputSupport.active, free)
    val mismatchSince = AudioController.mismatchSince
    val lastMismatchAt = AudioController.lastMismatchAt
    val lastErrorAt = service?.lastGateErrorAt ?: -1L
    return JSONObject()
        .put("service", GateService.running)
        .put("homeBlockedPresses", WatchAccessibilityService.blockedHomePresses)
        .put("appSwitchBlockedPresses", WatchAccessibilityService.blockedAppSwitchPresses)
        .put("homePolicyExitAllowed", LearningNavigation.snapshot?.canExit ?: false)
        .put("homePolicyFresh", LearningNavigation.snapshot?.let { now - it.publishedAt <= 2000 } ?: false)
        .put("homeBlocking", LearningNavigation.shouldBlockHome())
        .put("homeFilterRequested", WatchAccessibilityService.keyFilterRequested())
        .put("muteWrites", MediaPause.writeCount)
        .put("overlay", OverlayAccess.canDraw(context))
        .put("usage", Foreground.hasUsageAccess(context))
        .put("accessibility", WatchAccessibilityService.connected)
        .put("accessibilityEnabled", WatchAccessibilityService.enabled(context))
        .put("accessibilityLost", !WatchAccessibilityService.enabled(context) && context.getSharedPreferences("sotv", Context.MODE_PRIVATE).getBoolean("accessibility_lost", false))
        .put("notificationListener", RevivalListener.enabled(context))
        .put("notificationListenerConnected", RevivalListener.connected)
        // === #120 Redmi TV: trợ năng bị hệ thống dọn dẹp tắt lây, tiến trình bị kill lặp đi lặp lại, đưa ra bằng chứng đếm được ===
        .put("accessibilityLostCount", Prefs.accessibilityLostCount(context))
        .put("uncleanRestarts", ProcessHealth.uncleanRestarts(context))
        .put("gate", GateService.hasGate())
        .put("lastTickSeconds", if (service == null) -1 else ((SystemClock.elapsedRealtime() - service.lastTickElapsed) / 1000))
        .put("lastError", service?.lastGateError ?: "")
        // === #110 Chẩn đoán dễ đọc cho tình huống "đã tắt tiếng nhưng không bật lên được" (chỉ thêm mới, không xóa trường cũ) ===
        .put("gateExpected", gateExpected)
        .put("gateVisible", gateVisible)
        .put("gateFailures", service?.gateFailures ?: 0)
        .put("lastGateErrorAt", lastErrorAt)
        .put("lastGateErrorAgeSeconds", if (lastErrorAt > 0) (now - lastErrorAt) / 1000 else -1)
        .put("overlayAttached", overlay?.isShowing ?: false)
        .put("overlayVisible", overlay?.verifiedVisible ?: false)
        .put("overlayPageReady", overlay?.pageReady ?: false)
        .put("overlayErrorKind", overlay?.lastErrorKind ?: "")
        .put("overlayWindowType", GateOverlay.windowTypeName(GateOverlay.applicationWindowType()))
        .put("overlayLastError", overlay?.lastError ?: "")
        .put("overlayProbeOk", OverlayAccess.probeSucceeded)
        .put("overlayProbeError", OverlayAccess.lastProbeError)
        .put("overlayProbeErrorKind", OverlayAccess.lastProbeErrorKind)
        .put("overlayProbeAgeSeconds", if (OverlayAccess.lastProbeAt < 0) -1 else (now - OverlayAccess.lastProbeAt) / 1000)
        // === #122 Chẩn đoán cửa sổ nổi "tồn tại nhưng bị lớp video đè lên" ===
        .put("overlayProbeOnly", OverlayAccess.probeOnly(context))
        // Trong kiểm thử hồi quy, DeviceRuntime có thể chưa được khởi tạo, ở đây không được ném ngoại lệ
        .put("forceFullscreenGate", try { DeviceRuntime.store.config().optBoolean("forceFullscreenGate", false) } catch (_: Exception) { false })
        .put("lastPauseHadAudio", MediaPause.lastPauseHadAudio)
        .put("fullscreenGateAgeSeconds", if (service == null || service.lastFullscreenAt <= 0) -1 else (now - service.lastFullscreenAt) / 1000)
        .put("foregroundPackage", service?.foregroundPackage ?: "")
        .put("foregroundClass", service?.foregroundPackage?.let { Foreground.currentClass(it) } ?: "")
        .put("foregroundIdentified", service?.foregroundPackage != null)
        .put("screenOn", service?.screenOn ?: true)
        .put("ownActivityForeground", service?.ownActivityForeground ?: false)
        .put("monitoringCapability", service?.monitoringNow ?: false)
        .put("mute", mute)
        .put("muteOwners", MediaPause.ownerCount)
        .put("muteStreamMuted", MediaPause.levelMuted)
        .put("muteForSeconds", if (!mute || MediaPause.lastPauseAt <= 0) 0L else (now - MediaPause.lastPauseAt) / 1000)
        .put("muteWithoutGate", mismatch)
        .put("muteWithoutGateSeconds", if (mismatch && mismatchSince > 0) (now - mismatchSince) / 1000 else -1)
        .put("lastMuteWithoutGateAgeSeconds", if (lastMismatchAt > 0) (now - lastMismatchAt) / 1000 else -1)
}
