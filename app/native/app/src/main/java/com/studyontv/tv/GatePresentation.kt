package com.studyontv.tv

/**
 * Logic phán đoán thuần túy xem "tắt tiếng" và "bật Gate" có đồng nguồn hay không (issue #110).
 *
 * Ở đây không đụng bất kỳ API cửa sổ / âm thanh nào, chỉ tính toán logic boolean để xác minh trực tiếp trong instrumentation;
 * GateService, GateOverlay và diagnostics() dùng chung một bản phán đoán này, tránh lệch chuẩn giữa các bên.
 */
object GatePresentation {
    /** Cửa sổ chống rung (debounce) của nhánh thành công: chỉ khi không còn Gate hiển thị mới cần kiểm tra lại */
    const val VISIBLE_RETRY_MS = 1800L
    /** Thời gian ân hạn khi addView thành công nhưng cửa sổ chưa hoàn tất một lần kiểm tra hiển thị (3 lần kiểm tra: 1.0s / 1.9s / 2.8s) */
    const val VISIBILITY_GRACE_MS = 3200L
    /** Thời gian ân hạn khởi chạy cho Activity toàn màn hình dự phòng sau khi được kéo lên (tránh vừa startActivity đã phán đoán "không có Gate" rồi bỏ tắt tiếng) */
    const val FALLBACK_GRACE_MS = 5000L
    /** Khoảng thời gian chờ tối thiểu giữa các lần chủ động chuyển sang trang học tập toàn màn hình */
    const val FULLSCREEN_COOLDOWN_MS = 5_000L
    /** Thời gian ân hạn nhường khi tắt máy / tắt màn hình sau khi bấm nút nguồn trên điều khiển từ xa thoát trang học tập toàn màn hình (ST-002 / #143) */
    const val POWER_EXIT_GRACE_MS = 8_000L
    /** Giới hạn trên của khoảng thời gian thử lại sau các lần thất bại liên tiếp */
    const val MAX_FAILURE_RETRY_MS = 10_000L

    /** Có cho phép kéo trang học tập toàn màn hình hoặc lớp phủ lên hay không: không tương tác, tắt màn hình, đang tắt máy hoặc đang trong thời gian ân hạn nhường nút nguồn thì cấm toàn bộ (ST-002 / #143) */
    fun fullscreenLaunchAllowed(
        interactive: Boolean,
        screenOn: Boolean,
        shuttingDown: Boolean,
        now: Long,
        powerExitUntil: Long
    ): Boolean = interactive && screenOn && !shuttingDown && (powerExitUntil <= 0L || now >= powerExitUntil)

    enum class FullscreenDecision {
        /** Không đi theo chiến lược ưu tiên toàn màn hình, tiếp tục đi đường cửa sổ nổi / lớp phủ trợ năng */
        USE_OVERLAY,
        /** Đang trong thời gian chờ của trang học tập toàn màn hình, đợi trang toàn màn hình mở lên, cấm xuyên qua đường cửa sổ nổi/lớp phủ trợ năng */
        WAIT_COOLDOWN,
        /** Kéo ngay trang học tập toàn màn hình lên (chỉ khi việc kéo lên thất bại rõ ràng mới cho phép hạ cấp đi đường cửa sổ nổi) */
        LAUNCH_FULLSCREEN
    }

    /**
     * Máy trạng thái phán đoán cho chiến lược ưu tiên toàn màn hình và cửa sổ chờ (ST-101):
     * - Khi `preferFullscreen && shouldShow`, trong thời gian chờ bắt buộc trả về [FullscreenDecision.WAIT_COOLDOWN],
     *   nghiêm cấm xuyên qua đường cửa sổ nổi/lớp phủ trợ năng;
     * - Chỉ khi hết thời gian chờ mới trả về [FullscreenDecision.LAUNCH_FULLSCREEN], và chỉ được hạ cấp khi kéo Activity lên thất bại rõ ràng.
     */
    fun fullscreenDecision(
        preferFullscreen: Boolean,
        shouldShow: Boolean,
        now: Long,
        lastGateAt: Long,
        lastFullscreenAt: Long
    ): FullscreenDecision {
        if (!preferFullscreen || !shouldShow) return FullscreenDecision.USE_OVERLAY
        val gateReady = lastGateAt <= 0L || now - lastGateAt > VISIBLE_RETRY_MS
        val fullscreenReady = lastFullscreenAt <= 0L || now - lastFullscreenAt > FULLSCREEN_COOLDOWN_MS
        return if (gateReady && fullscreenReady) FullscreenDecision.LAUNCH_FULLSCREEN
        else FullscreenDecision.WAIT_COOLDOWN
    }

    /** Khi GateService bị hủy, nếu ở foreground không có trang học tập toàn màn hình đang hoạt động thì bắt buộc giải phóng toàn bộ bên giữ tắt tiếng, tránh sót tắt tiếng (ST-103) */
    fun shouldReleaseAllMuteOnDestroy(hasLearningActivity: Boolean): Boolean = !hasLearningActivity

    enum class OverlayAlertAction {
        /** Lần đầu chưa được cấp quyền, không cần gửi thông báo cũng không cần hủy */
        NONE,
        /** Quyền bình thường hoặc đã tắt kiểm soát tổng, hủy thông báo cảnh báo 1003 còn sót */
        CANCEL_ALERT,
        /** Quyền từng được cấp nhưng bị thu hồi trong lúc đang bật kiểm soát, phát thông báo cảnh báo 1003 */
        NOTIFY_REVOKED
    }

    /** Phán đoán chuyển trạng thái cảnh báo mất kết nối quyền cửa sổ nổi (ST-110) */
    fun overlayPermissionAlertAction(
        supervisionEnabled: Boolean,
        wasGranted: Boolean,
        nowGranted: Boolean
    ): OverlayAlertAction = when {
        !supervisionEnabled || nowGranted -> OverlayAlertAction.CANCEL_ALERT
        wasGranted -> OverlayAlertAction.NOTIFY_REVOKED
        else -> OverlayAlertAction.NONE
    }

    /**
     * Khoảng thời gian thử lại sau khi thất bại: 2s -> 3s -> 5s -> 10s (tối đa).
     * Nhánh thất bại không bị dính chống rung 1.8s của nhánh thành công, cũng không tạo lại WebView ở tần suất cao vô hạn.
     */
    fun failureRetryDelayMs(failures: Int): Long = when {
        failures <= 1 -> 2_000L
        failures <= 3 -> 3_000L
        failures <= 6 -> 5_000L
        else -> MAX_FAILURE_RETRY_MS
    }

    /**
     * #122: Có nên bỏ qua cửa sổ nổi để dùng thẳng trang học tập toàn màn hình hay không.
     *
     * Hisense VIDAA sẽ đè cửa sổ nổi toàn màn hình của ứng dụng thường xuống dưới lớp video phần cứng: addView thành công, SurfaceFlinger có buffer,
     * `View.isShown` cũng là true, nhưng trên màn hình vẫn là video, mọi tự kiểm tra đều không phát hiện được. Chuyển sang Activity trong hai trường hợp:
     * 1. Phụ huynh bật tường minh "Bắt buộc dùng trang học tập toàn màn hình";
     * 2. Quyền cửa sổ nổi chỉ đạt qua phép thăm dò addView (AppOps của firmware không trung thực), và khi tạm dừng thực sự đang có âm thanh phát.
     */
    fun preferFullscreen(forced: Boolean, overlayProbeOnly: Boolean, hadAudioAtPause: Boolean): Boolean =
        forced || (overlayProbeOnly && hadAudioAtPause)

    /** Cửa sổ đã attach không đồng nghĩa với hiển thị: trong thời gian ân hạn tính là "đang bật lên", quá thời hạn mà vẫn chưa kiểm tra đạt là thất bại */
    fun presenting(attached: Boolean, verifiedVisible: Boolean, attachedForMs: Long): Boolean =
        attached && (verifiedVisible || attachedForMs < VISIBILITY_GRACE_MS)

    /** Gate có thực sự đang hiện trên màn hình hay không (lớp phủ nổi / lớp phủ trợ năng / trang học tập toàn màn hình / Activity dự phòng vừa kéo lên) */
    fun gateVisible(
        accessibilityGate: Boolean,
        overlayPresenting: Boolean,
        learningActivity: Boolean,
        gateExpected: Boolean,
        fallbackPending: Boolean = false
    ): Boolean = accessibilityGate || overlayPresenting || fallbackPending || (learningActivity && gateExpected)

    /** Có cho phép tắt tiếng hay không: không cho phép vào khung giờ tự do; phải có trang nhập trả lời câu hỏi hoặc Gate đang hiển thị mới tính là có bảo chứng */
    fun muteAllowed(gateVisible: Boolean, inputActive: Boolean, free: Boolean): Boolean =
        !free && (inputActive || gateVisible)

    /** Trạng thái bất nhất "đã tắt tiếng nhưng không có Gate": cả chẩn đoán lẫn khôi phục đều bắt buộc phải nhìn thấy được nó */
    fun inconsistentMute(muteActive: Boolean, gateVisible: Boolean, inputActive: Boolean, free: Boolean): Boolean =
        muteActive && !muteAllowed(gateVisible, inputActive, free)

    /** Lý do bật cửa sổ thất bại (chi tiết kỹ thuật, đưa vào Diag / diagnostics) */
    fun describeShowFailure(canDraw: Boolean, accessibility: Boolean, windowType: Int, overlayError: String, api: Int): String {
        val window = try { GateOverlay.windowTypeName(windowType) } catch (_: Throwable) { "TYPE_$windowType" }
        val detail = overlayError.ifEmpty { "no-error-recorded" }
        return "window=$window api=$api canDraw=$canDraw accessibility=$accessibility overlayError=$detail"
    }

    /** Lý do bật cửa sổ thất bại (ngôn ngữ dễ hiểu, đưa vào thông báo dự phòng mà phụ huynh thấy được) */
    fun failureSummary(canDraw: Boolean, accessibility: Boolean, api: Int): String = when {
        !canDraw && !accessibility -> "Thiếu quyền cửa sổ nổi và Trợ năng"
        api < 26 -> "Phiên bản hệ thống quá thấp, không thể hiển thị cửa sổ nổi"
        canDraw -> "Cửa sổ nổi bị hệ thống từ chối"
        else -> "Lớp phủ Trợ năng không khả dụng"
    }
}
