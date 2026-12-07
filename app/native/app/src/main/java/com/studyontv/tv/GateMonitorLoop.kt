package com.studyontv.tv

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import org.json.JSONObject

/** Tính thời gian thức thực tế trôi qua kể từ lần lấy mẫu trước (min(hiệu elapsed, hiệu uptime) tự nhiên loại trừ ngủ sâu và giữ lại thời lượng xem trong lúc OEM tiết lưu) */
internal fun GateService.sampleAwakeDelta(): Pair<Long, Long> {
    val nowElapsed = SystemClock.elapsedRealtime()
    val nowUptime = SystemClock.uptimeMillis()
    val deltaElapsed = (nowElapsed - lastTickElapsed).coerceAtLeast(0L)
    val deltaUptime = (nowUptime - lastTickUptime).coerceAtLeast(0L)
    lastTickElapsed = nowElapsed
    lastTickUptime = nowUptime
    return nowElapsed to minOf(deltaElapsed, deltaUptime)
}

internal fun GateService.checkForegroundImpl() {
    if (monitorStopped) return
    // 主线程只采样与渲染；运行中的采样合并为一次重查，不在后台线程积压 tick。
    if (monitorBusy) { monitorAgain = true; return }
    monitorAgain = false
    val (now, awakeDelta) = sampleAwakeDelta()
    val generation = monitorGeneration
    val counting = wasUsing
    val countingChild = monitorChild
    val power = getSystemService(Context.POWER_SERVICE) as PowerManager
    val interactive = power.isInteractive
    val locked = (getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).isKeyguardLocked
    val dispOn = displayOn()
    val awake = screenOn && dispOn && !shuttingDown && !locked &&
        (interactive || (DeviceBridge.isTv(this) && Playback.hasActive(this)))
    monitorBusy = true
    monitorHandler.post {
        try {
            val snapshot = synchronized(DeviceRuntime.learning) {
                val config = DeviceRuntime.store.config()
                val child = DeviceRuntime.store.activeChild()
                val supervision = config.optBoolean("supervisionEnabled", true)
                var status = when {
                    !supervision -> JSONObject()
                    counting && countingChild == child -> DeviceRuntime.learning.consumeAndStatus(awakeDelta)
                    else -> DeviceRuntime.learning.status()
                }
                if (supervision && lastAwake != awake) {
                    DeviceRuntime.learning.awake(awake)
                    lastAwake = awake
                    status = DeviceRuntime.learning.status()
                }
                GateMonitorSnapshot(config, status, child,
                    awake, interactive, locked, dispOn, DeviceRuntime.store.get("review_feedback").isNotEmpty())
            }
            handler.post {
                try {
                    if (!monitorStopped && generation == monitorGeneration) applyMonitorSnapshot(snapshot, awakeDelta)
                    else if (!monitorStopped) monitorAgain = true
                } catch (e: Exception) { Diag.error("Gate", "screen time rendering failed", e) }
                finally {
                    monitorBusy = false
                    if (monitorAgain && !monitorStopped) { monitorAgain = false; checkForegroundImpl() }
                }
            }
            // 这些周期任务也会读取 SQLite，不能放回 mediaTick 的界面线程。
            try { BankAutomation.tick(DeviceRuntime.store) } catch (_: Exception) { }
            try { DailyReportWebhook.tick(this, DeviceRuntime.store) } catch (_: Exception) { }
            if (now - lastTelemetryCheckAt >= 1_800_000L) {
                lastTelemetryCheckAt = now
                Diag.uploadRuntimeLogsIfDue(this)
                Updater.check(this) { }
            }
        } catch (e: Exception) {
            Diag.error("Gate", "screen time sampling failed", e)
            handler.post { monitorBusy = false }
        }
    }
}

internal data class GateMonitorSnapshot(
    val config: JSONObject, val status: JSONObject, val child: String, val awake: Boolean,
    val interactive: Boolean, val locked: Boolean, val displayOn: Boolean, val pendingFeedback: Boolean
)

private fun GateService.applyMonitorSnapshot(snapshot: GateMonitorSnapshot, awakeDelta: Long) {
    val now = SystemClock.elapsedRealtime()
    val config = snapshot.config
    monitorConfig = config
    monitorChild = snapshot.child
    if (!config.optBoolean("supervisionEnabled", true)) {
        // Ở chế độ chỉ luyện đề / học thuộc, không chặn ứng dụng khác, không khóa cài đặt hệ thống, không tắt tiếng và không nhắc thiếu quyền cửa sổ nổi
        wasUsing = false
        freeNow = true
        gateExpectedNow = false
        settingsBlockedNow = false
        beatWatchImpl(false)
        updateAnchorImpl(false)
        hideAllImpl()
        countdown.hide()
        if (MediaPause.active) MediaPause.releaseAll(this)
        AudioController.syncLearningActivity(true, false)
        try { WatchAccessibilityService.setHomeFilter(false) } catch (_: Exception) { }
        trackCapabilityImpl(true, now)
        return
    }
    if (wasUsing && awakeDelta > 5_000L) {
        Diag.warn("Gate", "tick delayed awake=${awakeDelta}ms")
    }
    val status = snapshot.status
    val canOverlay = OverlayAccess.canDraw(this)
    updateAnchorImpl(canOverlay && config.optBoolean("backgroundAnchorEnabled", true))
    if (!canOverlay) currentOverlay().hide()
    val free = status.optBoolean("free")
    val unlimited = status.optJSONObject("override")?.optString("mode") == "indefinite"
    if (InputSupport.active) {
        wasUsing = false
        beatWatchImpl(false)
        currentOverlay().suspend(); WatchAccessibilityService.suspendGate()
        countdown.hide()
        return
    }
    if (SystemSettingsGuard.active(now)) {
        settingsBlockedNow = false; freeNow = free; wasUsing = false; beatWatchImpl(false)
        hideAllImpl(); countdown.hide()
        if (MediaPause.active) releaseMuteWithoutGateImpl("settings")
        return
    }
    val interactive = snapshot.interactive
    val locked = snapshot.locked
    val dispOn = snapshot.displayOn
    val awake = snapshot.awake
    val monitoring = canOverlay || WatchAccessibilityService.connected || Foreground.hasUsageAccess(this)
    // #17 hạng mục phụ: khi máy mới cài chưa có quyền giám sát nào, không thể im lặng bỏ qua (liên tục 5 phút mới nhắc một lần)
    trackCapabilityImpl(monitoring, now)
    // Khi Activity của chính ứng dụng (trang học tập / cài đặt phụ huynh / trang hướng dẫn) đang ở foreground thì không đếm giờ và không chặn;
    // nhưng trên điện thoại/máy tính bảng nếu phát hiện cửa sổ PiP hoặc cửa sổ nổi tự do của bên thứ ba (TikTok/YouTube...) đang nổi trên trang học hoặc màn hình chính thì vẫn tính giờ và chặn bằng lớp phủ Trợ năng.
    val rawOwnForeground = Foreground.hasResumedActivity()
    whitelistNow = WatchWhitelist.of(config)
    val rawPkg = Foreground.current(this, whitelistNow)
    val rawMobileHome = !rawOwnForeground && rawPkg != null && !DeviceBridge.isTv(this) &&
        (rawPkg == launcherPackage() || Foreground.isLauncher(rawPkg)) && !launcherPlaying(rawPkg)
    val floatingPkg = if (!DeviceBridge.isTv(this) && awake && WatchAccessibilityService.connected) {
        val anchorPkg = when {
            rawOwnForeground && Foreground.learningActivity() != null -> packageName
            rawMobileHome -> rawPkg
            else -> null
        }
        anchorPkg?.let { anchor ->
            WatchAccessibilityService.floatingExternalPackage(this, anchor) { candidate ->
                Foreground.isTransient(candidate) ||
                    Foreground.isInputMethod(this, candidate) ||
                    SystemSettingsGuard.isVendorSecurityCenter(candidate) ||
                    exempt(candidate, includeLauncher = true)
            }
        }
    } else null
    val floatingCoexist = floatingPkg != null
    val ownForeground = rawOwnForeground && !floatingCoexist
    val pkg = floatingPkg ?: rawPkg
    foregroundPackage = pkg
    ownActivityForeground = ownForeground
    monitoringNow = monitoring
    // Danh sách trắng không đếm giờ: trình bảo vệ màn hình hệ thống, app học trực tuyến khi ở foreground sẽ không trừ thời lượng, cũng không bật câu hỏi / tắt tiếng.
    val whitelistedNow = pkg != null && whitelistNow.contains(pkg)
    // Ghi nhớ ứng dụng trẻ đang dùng để sau khi mở khóa dùng nó "quay lại màn hình cũ" (issue #68 / #74);
    // khi Gate đang trên màn hình thì không ghi đè, tránh việc trẻ bấm Home khiến tầng dưới quay về màn hình chính làm trôi mất app video gốc.
    if (!GateService.hasGate() && pkg != null && pkg != packageName && !exempt(pkg, false)) GateService.rememberActive(pkg)
    // #93 / #17 / #66: không nhận diện được ứng dụng foreground thì đếm giờ theo thời gian sáng màn hình; khi gói launcher đang phát video thì dùng media/lưu lượng mạng hỗ trợ dự phòng.
    val active = awake && monitoring && !ownForeground && !whitelistedNow && when {
        pkg == null -> true
        !exempt(pkg) -> true
        else -> launcherPlaying(pkg) || (pkg != packageName && (pkg == launcherPackage() || Foreground.isTransient(pkg)) &&
            config.optBoolean("trafficAssistEnabled") && PlaybackTraffic.playing(this))
    }
    if (SystemSettingsGuard.tamperActive()) SystemSettingsGuard.syncForeground(this, pkg, now)
    val settingsBlocked = SystemSettingsGuard.blocked(
        context = this,
        awake = awake,
        monitoring = monitoring,
        unlimited = unlimited,
        pkg = pkg,
        blockSettings = config.optBoolean("blockSettingsDuringControl", true),
        recentlyVerified = AdminAuth.recentlyVerified(),
        now = now
    )
    settingsBlockedNow = settingsBlocked
    val effectiveFree = free && !settingsBlocked
    freeNow = effectiveFree
    if (effectiveFree && MediaPause.active) MediaPause.releaseAll(this)
    // Màn hình chính của điện thoại / máy tính bảng không phải trang nội dung: khi hết giờ cho phép trẻ về màn hình chính chọn app trong danh sách trắng, nhưng tuyệt đối không cho qua cài đặt hệ thống.
    val mobileHome = !settingsBlocked && pkg != null && !DeviceBridge.isTv(this) &&
        (pkg == launcherPackage() || Foreground.isLauncher(pkg)) && !launcherPlaying(pkg)
    val exemptNonSettings = !settingsBlocked && pkg != null && exempt(pkg, false)
    val protecting = awake && monitoring && !ownForeground && !whitelistedNow && !mobileHome && !exemptNonSettings
    val reason = status.getString("reason")
    val gateReason = if (settingsBlocked) "settings" else reason
    val pendingFeedback = snapshot.pendingFeedback
    val practice = config.optString("playMode") == "practice"
    // Thống nhất một đầu mối trong một tick: trường hợp nào nên có Gate (tắt tiếng và bật màn hình chặn dùng chung phán đoán này)
    gateExpectedNow = settingsBlocked || (!free && !whitelistedNow && !mobileHome && !exemptNonSettings && (gateReason.isNotEmpty() || pendingFeedback || practice))
    val feedbackVisible = !free && GateService.hasGate() && pendingFeedback
    AudioController.syncLearningActivity(effectiveFree, gateExpectedNow)
    wasUsing = active && !free && reason.isEmpty() && !feedbackVisible
    beatWatchImpl(wasUsing)
    if (!awake || !monitoring || mobileHome || (!settingsBlocked && (ownForeground || (reason.isEmpty() && !feedbackVisible) || exemptNonSettings))) hideAllImpl()
    // Sau khi đồng bộ giờ lúc khởi động nguội và hạn mức miễn phí ngày mới về tài khoản, thu gọn trang toàn màn hình đã bật trước đó cho hạn mức cũ.
    if (awake && !gateExpectedNow && status.optBoolean("canExit") && status.optLong("freeQuotaSeconds") > 0) {
        val gateActivity = Foreground.learningActivity() as? GateActivity
        val launchReason = gateActivity?.intent?.getStringExtra("reason")
        if (!launchReason.isNullOrEmpty() && launchReason != "settings") gateActivity?.finish()
    }
    // #162: bộ lọc phím trợ năng chỉ bật khi trang học tập thực sự cần chặn phím Home / Đa nhiệm, tránh ảnh hưởng thanh âm lượng hệ thống của hãng
    try { WatchAccessibilityService.setHomeFilter(LearningNavigation.shouldBlockHome()) } catch (_: Exception) { }
    val diagnostic = "reason=$gateReason free=$free awake=$awake screen=$screenOn inter=$interactive lock=$locked disp=$dispOn monitoring=$monitoring own=$ownForeground pkg=$pkg cls=${pkg?.let { Foreground.currentClass(it) }} active=$active gate=${GateService.hasGate()} overlay=$canOverlay mute=${MediaPause.active} failures=$gateFailures${if (floatingCoexist) " float=true" else ""}"
    if (diagnostic != lastDiag) { lastDiag = diagnostic; Diag.info("Gate", diagnostic) }
    val state = GateTickState(now, free, awake, screenOn, monitoring, canOverlay, ownForeground, pkg,
        gateExpectedNow, gateReason, settingsBlocked, active, protecting, floatingCoexist)
    ensureGateVisibleImpl(state, config)
    // #110: việc tắt tiếng phải được bảo chứng bởi "thực sự đã bật lên màn hình" -- sau khi bật thất bại hoặc bị thu gọn phải lập tức bỏ tắt tiếng
    if (MediaPause.active && !muteBackedByVisibleGateImpl()) releaseMuteWithoutGateImpl("foreground")
    updateCountdownImpl(status, state, config)
}

/** Nhịp tim đếm giờ xem (#148): khi đang đếm giờ đồng bộ xuống đĩa mỗi 5 giây một lần, khi dừng lập tức ghi inactive. */
internal fun GateService.beatWatchImpl(counting: Boolean) {
    val now = SystemClock.elapsedRealtime()
    if (!WatchGap.beatDue(lastBeatAt, now, counting, alreadyInactive = !beatCounting && lastBeatAt > 0)) return
    lastBeatAt = now
    beatCounting = counting
    val beat = Prefs.WatchBeat(counting, System.currentTimeMillis(), now, SystemClock.uptimeMillis())
    monitorHandler.post {
        try { Prefs.setWatchBeat(this, beat) } catch (e: Exception) { Diag.error("Gate", "heartbeat failed", e) }
    }
}

/** Khi lần trước tiến trình không thoát bình thường, bù trừ thời gian còn thức trong lúc bị kill (#148). */
internal fun GateService.recoverWatchGapImpl() {
    val beat = Prefs.watchBeat(this) ?: return
    Prefs.clearWatchBeat(this)
    if (!beat.active) return
    val power = getSystemService(Context.POWER_SERVICE) as PowerManager
    if (!power.isInteractive) return
    val gap = WatchGap.recoverMs(beat.elapsed, beat.uptime, SystemClock.elapsedRealtime(), SystemClock.uptimeMillis())
    if (gap <= 0L) return
    DeviceRuntime.learning.consumeRecovered(gap)
    Diag.warn("Gate", "Đã tính bù ${gap / 1000} giây thời gian xem trong lúc tiến trình bị dừng (heartbeat cuối cách đây ${(System.currentTimeMillis() - beat.at) / 1000} giây)")
}

/** Đảm bảo Gate thực sự được bật lên (issue #110 / #122 / ST-002 / ST-101). */
internal fun GateService.ensureGateVisibleImpl(state: GateTickState, config: JSONObject) {
    val now = state.at
    val gateReason = state.gateReason
    val canOverlay = state.canOverlay
    val protecting = state.protecting
    val settingsBlocked = state.settingsBlocked
    val overlay = currentOverlay()
    // Đã attach nhưng mãi không hiển thị: coi là thất bại và thử lại; thất bại liên tiếp đạt ngưỡng thì hạ cấp thẳng sang Activity toàn màn hình
    if (overlay.isShowing && !overlay.presenting(now)) {
        lastGateError = overlay.lastError.ifEmpty { "overlay attached but not visible kind=${overlay.lastErrorKind}" }
        lastGateErrorAt = now
        gateFailures++
        Diag.warn("Gate", "overlay attached but never visible (attempt=$gateFailures) $lastGateError → hide and retry")
        // Dùng hide thay vì destroy: giữ lại WebView để tái sử dụng cho lần bật tiếp theo trong 60 giây
        overlay.hide()
        if (gateFailures >= 2 && (protecting || settingsBlocked) && gateReason.isNotEmpty()) {
            fallbackToActivityImpl(now, gateReason)
            return
        }
    }
    if (WatchAccessibilityService.hasGate() && !WatchAccessibilityService.presentedGate(now)) {
        lastGateError = WatchAccessibilityService.lastGateError()
        lastGateErrorAt = now
        gateFailures++
        Diag.warn("Gate", "accessibility gate attached but never visible (attempt=$gateFailures) $lastGateError → hide and retry")
        WatchAccessibilityService.hideGate()
        if (gateFailures >= 2 && (protecting || settingsBlocked) && gateReason.isNotEmpty()) {
            fallbackToActivityImpl(now, gateReason)
            return
        }
    }
    // Chỉ xóa bộ đếm lỗi sau khi thực sự kiểm chứng đã hiển thị
    val gateVerifiedVisible = (overlay.isShowing && overlay.verifiedVisible) ||
        (WatchAccessibilityService.hasGate() && WatchAccessibilityService.presentedGate(now) &&
            now - lastGate >= GatePresentation.VISIBILITY_GRACE_MS)
    if (gateVerifiedVisible && gateFailures > 0) {
        Diag.info("Gate", "gate verified visible after $gateFailures failed attempts reason=$gateReason")
        gateFailures = 0
        lastGateError = ""
        lastGateErrorAt = -1L
    }
    if (Foreground.learningActivity() != null && !state.floatingCoexist) {
        if (gateFailures > 0) Diag.info("Gate", "gate đã hiển thị bằng trang học toàn màn hình, đặt lại $gateFailures lần thất bại")
        gateFailures = 0
        lastGateError = ""
        lastGateErrorAt = -1L
        return
    }
    // Trong trạng thái tắt máy hoặc thời gian nhường khi bấm nút nguồn điều khiển từ xa, cấm kéo trang toàn màn hình hoặc lớp phủ lên (ST-002 / #143)
    val power = getSystemService(Context.POWER_SERVICE) as PowerManager
    if (!GatePresentation.fullscreenLaunchAllowed(power.isInteractive, screenOn, shuttingDown, now, powerExitUntil)) {
        return
    }
    val shouldShow = (protecting || settingsBlocked) && gateReason.isNotEmpty()
    val forcedFullscreen = config.optBoolean("forceFullscreenGate", false)
    val preferFullscreen = !state.floatingCoexist && GatePresentation.preferFullscreen(
        forcedFullscreen, OverlayAccess.probeOnly(this), MediaPause.lastPauseHadAudio)
    when (GatePresentation.fullscreenDecision(preferFullscreen, shouldShow, now, lastGate, lastFullscreenAt)) {
        GatePresentation.FullscreenDecision.WAIT_COOLDOWN -> return
        GatePresentation.FullscreenDecision.LAUNCH_FULLSCREEN -> {
            if (openFullscreenGateImpl(gateReason, forcedFullscreen)) {
                lastFullscreenAt = now
                lastGate = now
                hideAllImpl()
                return
            }
        }
        GatePresentation.FullscreenDecision.USE_OVERLAY -> Unit
    }
    if (!shouldShow || GateService.hasGate()) return
    val delay = if (gateFailures > 0) GatePresentation.failureRetryDelayMs(gateFailures) else GatePresentation.VISIBLE_RETRY_MS
    if (now - lastGate <= delay) return
    lastGate = now
    // Đầu thu cũ SDK < 26 dùng WebView nổi dễ bị màn hình đen nên ưu tiên Activity toàn màn hình; các máy còn lại theo thứ tự lớp phủ trợ năng -> WebView nổi.
    // Khi trang học ở lớp dưới và phát hiện cửa sổ nổi/PiP bên thứ ba cùng hiện, chỉ dùng lớp phủ Trợ năng tầng cao nhất để tránh xung đột với setHideOverlayWindows.
    val shown = try {
        if (Build.VERSION.SDK_INT < 26) false
        else if (state.floatingCoexist && Foreground.learningActivity() != null) WatchAccessibilityService.showGate(gateReason)
        else if (canOverlay) WatchAccessibilityService.showGate(gateReason) || overlay.show(gateReason)
        else WatchAccessibilityService.showGate(gateReason)
    } catch (e: Exception) {
        lastGateError = "showGate ${e.javaClass.simpleName}: ${e.message ?: ""}"
        Diag.error("Gate", "gate show crashed", e)
        false
    }
    if (shown) return
    gateFailures++
    lastGateErrorAt = now
    lastGateError = GatePresentation.describeShowFailure(
        canDraw = canOverlay,
        accessibility = WatchAccessibilityService.connected,
        windowType = GateOverlay.applicationWindowType(),
        overlayError = overlay.lastError.ifEmpty { "kind=${overlay.lastErrorKind}" },
        api = Build.VERSION.SDK_INT)
    Diag.warn("Gate", "cannot show gate attempt=$gateFailures reason=$gateReason retry=${GatePresentation.failureRetryDelayMs(gateFailures)}ms $lastGateError")
    if (MediaPause.active && Foreground.learningActivity() == null) {
        Diag.warn("Audio", "gate not shown → release mute (owners=${MediaPause.ownerCount})")
        MediaPause.releaseAll(this)
    }
    if (Foreground.learningActivity() == null) fallbackToActivityImpl(now, gateReason)
}

/** Chủ động chuyển sang trang học tập toàn màn hình để hiển thị Gate (#122 Hisense VIDAA). */
internal fun GateService.openFullscreenGateImpl(gateReason: String, forced: Boolean): Boolean = try {
    val now = SystemClock.elapsedRealtime()
    val power = getSystemService(Context.POWER_SERVICE) as PowerManager
    if (!GatePresentation.fullscreenLaunchAllowed(power.isInteractive, screenOn, shuttingDown, now, powerExitUntil)) {
        Diag.info("Gate", "Bỏ qua mở trang học toàn màn hình (đang tắt máy hoặc chờ phím nguồn interactive=${power.isInteractive} screenOn=$screenOn shuttingDown=$shuttingDown)")
        false
    } else {
        lastFallbackActivityAt = now
        startActivity(Intent(this, GateActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra("reason", gateReason))
        Diag.info("Gate", if (forced) "Phụ huynh đã bật bắt buộc trang học toàn màn hình, bỏ qua cửa sổ nổi reason=$gateReason"
        else "Cửa sổ nổi có thể bị lớp video đè (quyền thăm dò + đang phát video), chuyển sang trang học toàn màn hình reason=$gateReason")
        true
    }
} catch (e: Exception) {
    lastGateError = "fullscreen startActivity=${e.javaClass.simpleName}: ${e.message ?: ""}"
    Diag.warn("Gate", "cannot open fullscreen gate: $lastGateError")
    false
}

/** Phương án cuối cùng khi cả lớp phủ nổi / lớp phủ trợ năng đều thất bại: trang học tập toàn màn hình + thông báo có thể bấm */
internal fun GateService.fallbackToActivityImpl(now: Long, gateReason: String) {
    if (Foreground.learningActivity() == null) {
        lastFallbackActivityAt = now
        try {
            startActivity(Intent(this, GateActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra("reason", gateReason))
            Diag.info("Gate", "gate fallback activity started reason=$gateReason")
        } catch (e: Exception) {
            lastGateError += " startActivity=${e.javaClass.simpleName}: ${e.message ?: ""}"
            Diag.error("Gate", "cannot open gate activity", e)
        }
    }
    if (now - lastFallbackNotify > 10_000) {
        lastFallbackNotify = now
        notifyGateFallbackImpl(gateReason)
    }
}

internal fun GateService.gateShownImpl(): Boolean = GatePresentation.gateVisible(
    accessibilityGate = WatchAccessibilityService.presentedGate(),
    overlayPresenting = currentOverlay().presenting(),
    learningActivity = Foreground.learningActivity() != null,
    gateExpected = gateExpectedNow,
    fallbackPending = lastFallbackActivityAt > 0 && SystemClock.elapsedRealtime() - lastFallbackActivityAt < GatePresentation.FALLBACK_GRACE_MS)

internal fun GateService.muteBackedByVisibleGateImpl(): Boolean = AudioController.allowed(gateShownImpl(), freeNow)

internal fun GateService.releaseMuteWithoutGateImpl(source: String) =
    AudioController.releaseWithoutGate(this, source, gate = GateService.hasGate(), visible = currentOverlay().verifiedVisible,
        gateFailures = gateFailures, lastGateError = lastGateError)

/** Trong lúc xem TV hiển thị số phút còn lại ở góc trên bên phải màn hình; ẩn khi không xem TV / đang chặn / khung giờ tự do / phụ huynh đang mở khóa */
internal fun GateService.updateCountdownImpl(status: JSONObject, state: GateTickState, cfg: JSONObject) {
    val active = state.active
    val free = state.free
    val canOverlay = state.canOverlay
    val awake = state.awake
    val monitoring = state.monitoring
    val ownForeground = state.ownForeground
    val settingsBlocked = state.settingsBlocked
    val pkg = state.foregroundPackage
    val now = SystemClock.elapsedRealtime()
    if (active) { countdownActiveAt = now; countdownPackage = pkg }
    // Giữ lại huy hiệu đếm ngược khi cùng trình phát đang nạp đệm ngắn, nhưng vẫn ẩn ngay khi chuyển ứng dụng, tắt màn hình hoặc vào trang kiểm soát.
    val recentlyActive = countdownActiveAt >= 0 && now - countdownActiveAt < 12_000 && pkg == countdownPackage
    val seconds = status.optLong("remainingSeconds") + status.optLong("freeQuotaSeconds")
    val show = cfg.optBoolean("showCountdown", true) && canOverlay && awake &&
        monitoring && !ownForeground && !settingsBlocked && (pkg == null || !exempt(pkg, false)) &&
        (active || recentlyActive) && !free && status.optString("reason").isEmpty() &&
        status.optJSONObject("override") == null && seconds > 0 && !GateService.hasGate()
    if (show) countdown.update(seconds, cfg.optString("countdownPosition", "top-right")) else {
        countdown.hide()
        countdownActiveAt = -1L
        countdownPackage = null
    }
}

internal fun GateService.updateAnchorImpl(allowed: Boolean) {
    val manager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
    if (!allowed) {
        anchor?.let { try { manager.removeViewImmediate(it) } catch (_: Exception) { } }
        anchor = null
    } else if (anchor == null) {
        val view = View(this).apply { setBackgroundColor(Color.argb(1, 0, 0, 0)); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
        val params = WindowManager.LayoutParams(1, 1, GateOverlay.applicationWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT)
        params.gravity = Gravity.TOP or Gravity.START
        params.title = "StudyOnTV anchor"
        params.alpha = 0.01f
        try { manager.addView(view, params); anchor = view } catch (_: Exception) { }
    }
}

// Chỉ thu gọn Gate (lớp phủ nổi / lớp phủ trợ năng), huy hiệu đếm ngược do updateCountdownImpl quản lý riêng để tránh nhấp nháy mỗi giây
internal fun GateService.hideAllImpl() { currentOverlay().hide(); WatchAccessibilityService.hideGate() }

internal fun GateService.runMediaTickImpl() {
    try { checkOverlayPermissionImpl() } catch (e: Exception) { Diag.error("Gate", "overlay self-check failed", e) }
    try { checkAccessibilityLostImpl() } catch (e: Exception) { Diag.error("Gate", "accessibility self-check failed", e) }
    // #110: chỉ khi Gate thực sự đang trên màn hình mới duy trì tắt tiếng; nếu không lập tức bỏ tắt tiếng, không để kẹt trạng thái "đã tắt tiếng nhưng không có cửa sổ chặn".
    if (MediaPause.active && !InputSupport.active) {
        if (muteBackedByVisibleGateImpl()) MediaPause.enforce(this)
        else releaseMuteWithoutGateImpl("media")
    } else if (!MediaPause.active) {
        // Khi lần khôi phục trước chưa có hiệu lực do hạn chế quyền / foreground thì giữ bản ghi, ở đây thử lại mỗi giây một lần.
        MediaPause.recover(this)
    }
}
