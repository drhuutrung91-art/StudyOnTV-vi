package com.studyontv.tv

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Kiểm thử hồi quy Issue #110 "Đến giờ làm bài, đã tắt tiếng nhưng hộp thoại làm bài không bật lên được".
 *
 * Chỉ kiểm chứng những thứ thực sự kiểm chứng được trên thiết bị:
 * 1. Các trường chẩn đoán mà `GateService.diagnostics()` công khai (bảng phụ huynh / `/api/device` đọc chính nó);
 * 2. Hàm phán đoán thuần túy "tắt tiếng có đồng nguồn với hộp thoại không" (GatePresentation);
 * 3. Gọi thật một lần `GateOverlay.show()`, khẳng định khi thất bại sẽ không để sót người giữ MediaPause.
 *
 * Không giả mạo cửa sổ, không mock UI: trên thiết bị chưa có quyền cửa sổ nổi thì bước 3 đi nhánh thất bại,
 * trên thiết bị có quyền thì đi nhánh thành công và khẳng định "tắt tắt tiếng sau khi thu gọn trang học".
 *
 * Điểm vào: do RegressionInstrumentation gọi `GatePresentationRegression.run(targetContext)`.
 */
object GatePresentationRegression {
    fun run(context: Context) {
        diagnosticsFields(context)
        pureDecisions()
        overlayFailureLeavesNoMute(context)
        systemSettingsGuard(context)
    }

    /**
     * SystemSettingsGuard / AudioController được tách từ GateService:
     * tiêu chí nhận diện, cửa sổ cho phép sau khi phụ huynh xác minh, và bộ đếm thời gian tắt tiếng sau khi khởi tạo lại dịch vụ đều phải giữ nguyên như cũ.
     */
    private fun systemSettingsGuard(context: Context) {
        for (pkg in listOf(
            "com.android.settings",
            "com.miui.securitycenter",
            "com.oplus.safecenter",
            "com.vivo.permissionmanager",
            "com.huawei.systemmanager",
            "com.zui.safecenter"
        )) {
            check(SystemSettingsGuard.isSettings(context, pkg)) { "Phải nhận diện được cài đặt hệ thống và tên gói quản lý ứng dụng của hãng: $pkg" }
        }
        check(!SystemSettingsGuard.isSettings(context, "com.example.player")) { "Trình phát thông thường không được tính là cài đặt hệ thống" }
        SystemSettingsGuard.revoke()
        check(!SystemSettingsGuard.active()) { "Khi chưa cho phép thì trang cài đặt phải bị chặn" }
        // Khung giờ tự do / mở khóa tạm thời (unlimited=false) cũng chặn cài đặt hệ thống và quản lý ứng dụng; chỉ tắt quản lý vô thời hạn (unlimited=true) mới cho qua
        check(SystemSettingsGuard.blocked(context, awake = true, monitoring = true, unlimited = false,
            pkg = "com.miui.securitycenter", blockSettings = true, recentlyVerified = false)) {
            "Trong khung giờ tự do hoặc thời gian mở khóa tạm thời cũng phải chặn quản lý ứng dụng của hãng"
        }
        check(!SystemSettingsGuard.blocked(context, awake = true, monitoring = true, unlimited = true,
            pkg = "com.android.settings", blockSettings = true, recentlyVerified = false)) {
            "Sau khi phụ huynh tắt quản lý vô thời hạn thì không được chặn cài đặt hệ thống nữa"
        }
        // Khi quản trị viên thiết bị nhận yêu cầu hủy kích hoạt (kể cả pkg==null khi chưa bật trợ năng/quyền truy cập sử dụng) cũng phải kích hoạt chặn ngay
        SystemSettingsGuard.flagTamperAttempt(now = 10_000L)
        check(SystemSettingsGuard.blocked(context, awake = true, monitoring = true, unlimited = false,
            pkg = null, blockSettings = true, recentlyVerified = false, now = 10_500L)) {
            "Khi có hành vi thử hủy kích hoạt quản trị viên thiết bị, kể cả pkg==null cũng phải kích hoạt chặn"
        }
        SystemSettingsGuard.onExternalWindowChanged(context, "com.android.launcher3", now = 12_500L)
        check(!SystemSettingsGuard.tamperActive()) { "Sau khi chuyển về màn hình chính quá cửa sổ bảo vệ phải xóa cờ chống giả mạo tạm thời" }

        SystemSettingsGuard.grant()
        check(SystemSettingsGuard.active()) { "Sau khi phụ huynh xác minh phải cho phép mở trang cài đặt" }
        check(!SystemSettingsGuard.blocked(context, awake = true, monitoring = true, unlimited = false,
            pkg = "com.android.settings", blockSettings = true, recentlyVerified = false)) {
            "Trong cửa sổ cho phép sau khi phụ huynh xác minh mật khẩu không được chặn trang cài đặt"
        }
        SystemSettingsGuard.revoke()
        check(!SystemSettingsGuard.active()) { "Quay lại trang của chính ứng dụng phải thu hồi quyền cho phép ngay" }
        AudioController.reset()
        check(AudioController.mismatchSince == -1L && AudioController.lastMismatchAt == -1L) { "Sau khi khởi tạo lại dịch vụ, bộ đếm thời gian tắt tiếng phải về 0" }
    }

    /** 1. Trường chẩn đoán: các trường hiện có không được mất, các trường mới của #110 phải tồn tại và đúng kiểu */
    private fun diagnosticsFields(context: Context) {
        val diag = GateService.diagnostics(context)
        for (key in listOf("service", "overlay", "usage", "accessibility", "accessibilityEnabled",
            "accessibilityLost", "gate", "lastTickSeconds", "lastError")) {
            check(diag.has(key)) { "#110: Trường chẩn đoán hiện có đã bị xóa: $key" }
        }
        for (key in listOf("gateExpected", "gateVisible", "overlayAttached", "overlayVisible",
            "overlayPageReady", "mute", "muteStreamMuted", "muteWithoutGate",
            "overlayProbeOnly", "forceFullscreenGate", "lastPauseHadAudio")) {
            check(diag.has(key)) { "#110: Chẩn đoán thiếu trường $key ($diag)" }
            check(diag.get(key) is Boolean) { "#110: Trường chẩn đoán $key phải là boolean, thực tế ${diag.get(key)?.javaClass}" }
        }
        for (key in listOf("gateFailures", "lastGateErrorAt", "lastGateErrorAgeSeconds",
            "muteOwners", "muteForSeconds", "muteWithoutGateSeconds",
            // #120 TV Redmi: số lần bị hệ thống dọn dẹp và số lần trợ năng bị tắt phải đếm được từ chẩn đoán
            "accessibilityLostCount", "uncleanRestarts")) {
            check(diag.has(key)) { "#110: Chẩn đoán thiếu trường $key ($diag)" }
            check(diag.get(key) is Number) { "#110: Trường chẩn đoán $key phải là số, thực tế ${diag.get(key)?.javaClass}" }
        }
        for (key in listOf("overlayErrorKind", "overlayWindowType", "overlayLastError")) {
            check(diag.has(key)) { "#110: Chẩn đoán thiếu trường $key ($diag)" }
            check(diag.get(key) is String) { "#110: Trường chẩn đoán $key phải là chuỗi, thực tế ${diag.get(key)?.javaClass}" }
        }
        // Nguyên nhân lỗi phải nhìn ra ngay đang dùng loại cửa sổ nào (nếu không sẽ không tra được khác biệt giữa các hãng)
        check(diag.getString("overlayWindowType").startsWith("TYPE_")) { diag.getString("overlayWindowType") }
        if (Build.VERSION.SDK_INT >= 26) {
            check(diag.getString("overlayWindowType") == "TYPE_APPLICATION_OVERLAY") { "SDK>=26 phải dùng TYPE_APPLICATION_OVERLAY" }
        }
        // Thời gian từ lần lỗi trước: chưa từng lỗi thì là -1, đã từng lỗi thì >= 0
        val age = diag.getLong("lastGateErrorAgeSeconds")
        check(age >= -1) { "lastGateErrorAgeSeconds không được nhỏ hơn -1: $age" }
        check(diag.getInt("gateFailures") >= 0)
        // "Tắt tiếng nhưng không có Gate" phải đọc trực tiếp được từ chẩn đoán, không phải đoán:
        // một khi là true thì phải thực sự "đang tắt tiếng + không có Gate hiển thị + không ở trang nhập liệu".
        if (diag.getBoolean("muteWithoutGate")) {
            check(diag.getBoolean("mute")) { "muteWithoutGate=true nhưng mute=false: $diag" }
            check(!diag.getBoolean("gateVisible")) { "muteWithoutGate=true nhưng gateVisible=true: $diag" }
            check(!InputSupport.active) { "Khi trang nhập liệu ở tiền cảnh không tính là \"tắt tiếng nhưng không có Gate\"" }
        }
    }

    /** 2. Phán đoán thuần túy: tắt tiếng đồng nguồn với hộp thoại, khoảng thời gian thử lại khi lỗi có giới hạn trên */
    private fun pureDecisions() {
        // Hộp thoại chưa bật lên mà đã tắt tiếng = không nhất quán (trạng thái cốt lõi của issue #110)
        check(GatePresentation.inconsistentMute(muteActive = true, gateVisible = false, inputActive = false, free = false))
        check(!GatePresentation.inconsistentMute(muteActive = true, gateVisible = true, inputActive = false, free = false))
        // Trang nhập liệu làm bài thuộc quy trình làm bài, không tính là không nhất quán
        check(!GatePresentation.inconsistentMute(muteActive = true, gateVisible = false, inputActive = true, free = false))
        // #122 Hisense VIDAA: cửa sổ nổi bị lớp video phần cứng đè lên, khi bật công tắc ép của phụ huynh hoặc "chỉ có quyền thăm dò + đang phát video" thì chuyển sang trang học toàn màn hình
        check(GatePresentation.preferFullscreen(forced = true, overlayProbeOnly = false, hadAudioAtPause = false))
        check(GatePresentation.preferFullscreen(forced = false, overlayProbeOnly = true, hadAudioAtPause = true))
        check(!GatePresentation.preferFullscreen(forced = false, overlayProbeOnly = true, hadAudioAtPause = false))
        check(!GatePresentation.preferFullscreen(forced = false, overlayProbeOnly = false, hadAudioAtPause = true))
        // Khung giờ tự do vốn không được tắt tiếng (mỗi tick GateService đều releaseAll): nếu thật sự tắt tiếng là bất thường,
        // phải nhìn ra được qua chẩn đoán (giữ đồng nhất tiêu chí với muteAllowed(free = true) == false bên dưới).
        check(GatePresentation.inconsistentMute(muteActive = true, gateVisible = false, inputActive = false, free = true))
        check(!GatePresentation.inconsistentMute(muteActive = false, gateVisible = false, inputActive = false, free = false))

        check(!GatePresentation.muteAllowed(gateVisible = false, inputActive = false, free = false)) { "Không có Gate hiển thị thì không được phép tắt tiếng" }
        check(GatePresentation.muteAllowed(gateVisible = true, inputActive = false, free = false))
        check(GatePresentation.muteAllowed(gateVisible = false, inputActive = true, free = false))
        check(!GatePresentation.muteAllowed(gateVisible = true, inputActive = false, free = true)) { "Khung giờ tự do không tắt tiếng" }

        // addView thành công chưa chắc đã hiển thị: trong thời gian ân hạn tính là "đang bật lên", quá thời gian ân hạn vẫn chưa xác nhận hiển thị tức là chưa bật lên được
        check(GatePresentation.presenting(attached = true, verifiedVisible = false, attachedForMs = 0))
        check(GatePresentation.presenting(attached = true, verifiedVisible = false, attachedForMs = GatePresentation.VISIBILITY_GRACE_MS - 1))
        check(!GatePresentation.presenting(attached = true, verifiedVisible = false, attachedForMs = GatePresentation.VISIBILITY_GRACE_MS + 1))
        check(GatePresentation.presenting(attached = true, verifiedVisible = true, attachedForMs = GatePresentation.VISIBILITY_GRACE_MS + 1))
        check(GatePresentation.presenting(attached = true, verifiedVisible = true, attachedForMs = 60_000))
        check(!GatePresentation.presenting(attached = false, verifiedVisible = true, attachedForMs = 0))

        // Trang học tập ở tiền cảnh nhưng hiện không cần Gate (phụ huynh đang ở trang chủ) không tính là "đã bật lên"
        check(!GatePresentation.gateVisible(accessibilityGate = false, overlayPresenting = false, learningActivity = true, gateExpected = false))
        check(GatePresentation.gateVisible(accessibilityGate = false, overlayPresenting = false, learningActivity = true, gateExpected = true))
        check(GatePresentation.gateVisible(accessibilityGate = true, overlayPresenting = false, learningActivity = false, gateExpected = true))
        // Activity dự phòng vừa được kéo lên có thời gian ân hạn, không được vì chưa resume mà phán đoán "không có Gate" rồi bỏ tắt tiếng
        check(GatePresentation.gateVisible(accessibilityGate = false, overlayPresenting = false, learningActivity = false, gateExpected = true, fallbackPending = true))

        // Thử lại khi lỗi: bắt đầu từ 2s, không thoái lui, không lặp tần suất cao vô hạn, trần 10s
        val delays = (1..40).map { GatePresentation.failureRetryDelayMs(it) }
        check(delays.first() == 2_000L) { "Sau lần lỗi đầu tiên thử lại sau 2 giây, thực tế ${delays.first()}" }
        check(delays.all { it in 2_000L..GatePresentation.MAX_FAILURE_RETRY_MS }) { "Khoảng thời gian thử lại phải nằm trong 2s..10s: $delays" }
        check(delays.zipWithNext().all { (a, b) -> b >= a }) { "Khoảng thời gian thử lại phải lùi đơn điệu, không được thử càng lúc càng nhanh: $delays" }
        check(delays.last() == GatePresentation.MAX_FAILURE_RETRY_MS) { "Trần phải là 10 giây, thực tế ${delays.last()}" }
        // Nhánh thử lại khi lỗi không được bị nuốt bởi debounce 1.8s của nhánh thành công, cũng không được chậm ngược đến mức không chấp nhận được
        check(GatePresentation.failureRetryDelayMs(1) >= GatePresentation.VISIBLE_RETRY_MS)

        // Nguyên nhân lỗi vừa đọc được cho người vừa cho máy
        val summary = GatePresentation.failureSummary(canDraw = true, accessibility = false, api = 30)
        check(summary.isNotEmpty())
        check(GatePresentation.failureSummary(canDraw = false, accessibility = false, api = 30) != summary)
        val detail = GatePresentation.describeShowFailure(canDraw = true, accessibility = false, windowType = 2038, overlayError = "BadTokenException: nope", api = 30)
        check(detail.contains("BadTokenException")) { detail }
        check(detail.contains("canDraw=true")) { detail }
        check(detail.contains("TYPE_")) { detail }
        check(GateOverlay.windowTypeName(GateOverlay.applicationWindowType()).startsWith("TYPE_"))
    }

    /**
     * 3. Gọi thật một lần GateOverlay.show():
     *    - Khi thất bại (không có quyền cửa sổ nổi / cửa sổ bị hệ thống từ chối) không được phép để lại người giữ tắt tiếng;
     *    - Khi thành công "bật lên" = tắt tiếng, sau khi thu gọn phải bỏ tắt tiếng.
     */
    private fun overlayFailureLeavesNoMute(context: Context) {
        val overlay = GateOverlay(context, GateOverlay.applicationWindowType())
        val ownersBefore = MediaPause.ownerCount
        var shown = false
        try {
            shown = onMain { overlay.show("timeup") }
            if (!shown) {
                check(!overlay.isShowing) { "show() thất bại nhưng lại báo attached" }
                check(!overlay.presenting()) { "show() thất bại không được tính Gate hiển thị" }
                check(overlay.lastError.isNotEmpty()) { "#110: Hộp thoại thất bại phải để lại nguyên nhân lỗi đọc được" }
                check(overlay.lastErrorKind in setOf("permission", "window", "layout")) {
                    "#110: Phân loại lỗi phải đọc được, thực tế ${overlay.lastErrorKind}"
                }
                check(MediaPause.ownerCount <= ownersBefore) {
                    "#110: Sau khi hộp thoại thất bại không được để sót người giữ tắt tiếng ($ownersBefore -> ${MediaPause.ownerCount})"
                }
                check(!GateService.diagnostics(context).getBoolean("muteWithoutGate")) {
                    "#110: Sau khi hộp thoại thất bại, trong chẩn đoán không được xuất hiện \"tắt tiếng nhưng không có Gate\""
                }
            } else {
                check(overlay.isShowing) { "show() thành công phải báo attached" }
                check(overlay.presenting()) { "Sau khi show() thành công trong thời gian ân hạn tính là đang bật lên" }
                check(MediaPause.ownerCount == ownersBefore + 1) {
                    "Khi bật lên thành công, tắt tiếng phải do trang nổi giữ (owners=$ownersBefore -> ${MediaPause.ownerCount})"
                }
                // Thu gọn trang nổi = Gate không còn hiển thị -> phải bỏ tắt tiếng, không để trẻ "chịu tắt tiếng mà xem tiếp"
                onMain { overlay.hide() }
                check(!overlay.isShowing)
                check(!overlay.presenting()) { "Sau khi ẩn không được tiếp tục tính là hiển thị" }
                check(MediaPause.ownerCount <= ownersBefore) {
                    "#110: Sau khi thu gọn trang học phải bỏ tắt tiếng (owners=${MediaPause.ownerCount})"
                }
            }
        } finally {
            onMain { overlay.destroy() }
        }
    }

    private fun <T> onMain(block: () -> T): T {
        if (Looper.myLooper() == Looper.getMainLooper()) return block()
        var result: T? = null
        var failure: Throwable? = null
        // started=true nghĩa là tác vụ đã bắt đầu chạy (chứng tỏ luồng chính không bị kẹt vòng lặp, mà bị kẹt bên trong block)
        val started = java.util.concurrent.atomic.AtomicBoolean(false)
        val done = CountDownLatch(1)
        Handler(Looper.getMainLooper()).post {
            started.set(true)
            try { result = block() } catch (t: Throwable) { failure = t } finally { done.countDown() }
        }
        // Khởi động nguội WebView trên luồng chính ở thiết bị ít RAM có thể vượt xa 10 giây; trong lúc chờ in stack của luồng chính vào
        // logcat để khi có sự cố nhìn thẳng nhật ký `am instrument` biết là "chậm" hay "khóa chết".
        watchMainThread(done)
        if (!done.await(MAIN_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
            // Quá thời gian phải xác định được "luồng chính đang làm gì", nếu không chỉ biết thử lại mù quáng
            throw IllegalStateException("Chờ thực thi trên luồng chính quá thời gian(started=${started.get()}, ${MAIN_TIMEOUT_SECONDS}s):\n" + mainThreadDump())
        }
        failure?.let { throw it }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }

    private const val MAIN_TIMEOUT_SECONDS = 30L

    /** Khi chờ luồng chính mỗi 5 giây in stack một lần (chỉ chẩn đoán, không đổi ngữ nghĩa chờ). */
    private fun watchMainThread(done: CountDownLatch) {
        val watcher = Thread {
            try {
                repeat(5) { i ->
                    Thread.sleep(5_000)
                    if (done.count == 0L) return@Thread
                    android.util.Log.w("SOTVRegression", "onMain vẫn đang chờ luồng chính (${(i + 1) * 5}s):\n${mainThreadDump()}")
                }
            } catch (_: InterruptedException) { }
        }
        watcher.isDaemon = true
        watcher.start()
    }

    /** Stack hiện tại của luồng chính: khi `started=true` thì đây chính là vị trí bị kẹt. */
    private fun mainThreadDump(): String {
        val thread = Looper.getMainLooper().thread
        val frames = thread.stackTrace
        val head = "main thread state=${thread.state} stackDepth=${frames.size}"
        if (frames.isEmpty()) return head
        return head + "\n" + frames.joinToString("\n") { "    at $it" }
    }
}
