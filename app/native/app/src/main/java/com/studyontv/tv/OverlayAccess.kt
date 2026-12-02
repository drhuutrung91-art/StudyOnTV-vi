package com.studyontv.tv

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.WindowManager

/**
 * Đánh giá khả năng dùng cửa sổ nổi (issue #92 Changhong: đã bật cửa sổ nổi nhưng vẫn báo chưa bật).
 *
 * `Settings.canDrawOverlays()` chỉ đọc SYSTEM_ALERT_WINDOW của AppOps; một số firmware hãng ánh xạ công tắc sang
 * op khác / uid khác (nhiều người dùng, không gian kép), nên hệ thống thực sự cho phép nhưng ta luôn đọc ra false; còn mã cũ
 * đã bỏ cuộc trước khi gọi `addView` thật, khiến "bật quyền rồi vẫn không có tác dụng".
 *
 * Ở đây đánh giá theo ba cấp mà không xin thêm quyền mới: API cài đặt -> AppOps -> một lần thăm dò `addView` thực tế.
 * Kết quả thăm dò (thành công / nguyên nhân thất bại) được lưu đệm trong phiên hiện tại, sau khi thất bại không thăm dò lại trong 60 giây (không chạy mỗi giây).
 */
object OverlayAccess {
    /** Khoảng thời gian thử lại sau khi thăm dò thất bại: không được thử thêm cửa sổ mỗi giây */
    const val RETRY_MS = 60_000L
    /** Khoảng thời gian kiểm tra lại sau khi thăm dò thành công: dù hãng cho phép addView cũng không nên mỗi phút lại tạo cửa sổ một lần */
    const val SUCCESS_RECHECK_MS = 5 * 60_000L

    @Volatile private var probed = false
    @Volatile private var probeOk = false
    @Volatile var lastProbeAt: Long = -1L
        private set
    /** Mô tả gốc của nguyên nhân thăm dò thất bại: gồm tên lớp ngoại lệ và loại cửa sổ để tiện tra cứu theo từng dòng máy */
    @Volatile var lastProbeError: String = ""
        private set
    /** Phân loại: permission / bad-token / invalid-display / illegal-argument / window / no-window-service */
    @Volatile var lastProbeErrorKind: String = ""
        private set
    /** Dấu vân tay nhật ký thăm dò đã ghi ra đĩa gần nhất: không ghi lặp khi trạng thái chưa đổi để tránh làm đầy sotv.log */
    @Volatile private var lastLoggedProbeKey: String = ""
    /** Lần thăm dò gần nhất có thành công hay không (là true khi Settings=false nhưng hãng thực tế cho phép) */
    val probeSucceeded: Boolean get() = probeOk && probed

    /** Gọi sau khi người dùng quay lại từ cài đặt hệ thống: để lần canDraw() tiếp theo thực hiện lại một lần thăm dò thực tế */
    fun invalidate() {
        probed = false
        lastLoggedProbeKey = ""
    }

    internal fun shouldLogProbeOutcome(key: String): Boolean {
        if (key == lastLoggedProbeKey) return false
        lastLoggedProbeKey = key
        return true
    }

    fun canDraw(context: Context): Boolean = settingsCanDraw(context) || appOpsAllows(context) || probe(context)

    /**
     * Quyền chỉ được xác nhận qua phép thăm dò addView: cả Settings lẫn AppOps đều báo không có.
     *
     * Hisense VIDAA (#122) chính là dòng máy này: phép thăm dò thêm được cửa sổ, nhưng cửa sổ nổi thông thường bị lớp video phần cứng đè lên,
     * hình ảnh thực tế vẫn là video; các thiết bị loại này khi đang phát chuyển sang dùng trang học toàn màn hình sẽ đáng tin cậy hơn.
     */
    fun probeOnly(context: Context): Boolean =
        !settingsCanDraw(context) && !appOpsAllows(context) && probe(context)

    /** Giá trị chân lý duy nhất trước đây: Settings.canDrawOverlays (luôn là false khi hãng báo không chuẩn) */
    @Suppress("DEPRECATION")
    fun settingsCanDraw(context: Context): Boolean = try {
        if (Build.VERSION.SDK_INT >= 23) {
            android.provider.Settings.canDrawOverlays(context)
        } else {
            context.checkCallingOrSelfPermission(android.Manifest.permission.SYSTEM_ALERT_WINDOW) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
        }
    } catch (_: Exception) { false }

    private fun appOpsAllows(context: Context): Boolean = try {
        val ops = context.getSystemService(Context.APP_OPS_SERVICE) as android.app.AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= 29)
            ops.unsafeCheckOpNoThrow(android.app.AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW, android.os.Process.myUid(), context.packageName)
        else @Suppress("DEPRECATION")
            ops.checkOpNoThrow(android.app.AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW, android.os.Process.myUid(), context.packageName)
        mode == android.app.AppOpsManager.MODE_ALLOWED
    } catch (_: Throwable) { false }

    /** Thăm dò thực tế: nếu gọi addView thành công một cửa sổ trong suốt 1x1 nghĩa là hệ thống thực sự cho phép (cửa sổ sẽ bị gỡ bỏ ngay lập tức) */
    private fun probe(context: Context): Boolean {
        val now = SystemClock.elapsedRealtime()
        val interval = if (probeOk) SUCCESS_RECHECK_MS else RETRY_MS
        if (probed && now - lastProbeAt < interval) return probeOk
        probed = true
        lastProbeAt = now
        if (Looper.myLooper() == Looper.getMainLooper()) return probeOnMain(context)
        // WindowManager.addView yêu cầu luồng hiện tại phải có Looper, khi gọi từ luồng phụ thì chuyển sang main thread để thực thi
        val latch = java.util.concurrent.CountDownLatch(1)
        var result = false
        val posted = try {
            Handler(Looper.getMainLooper()).post { result = probeOnMain(context); latch.countDown() }
        } catch (_: Throwable) { false }
        if (!posted) return false.also { record("no-main-looper", "cannot post probe to main thread") }
        return if (latch.await(3, java.util.concurrent.TimeUnit.SECONDS)) result else false.also {
            record("window", "probe timed out after 3000ms")
        }
    }

    private fun probeOnMain(context: Context): Boolean {
        val type = GateOverlay.applicationWindowType()
        val name = GateOverlay.windowTypeName(type)
        val manager = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        if (manager == null) return false.also { record("no-window-service", "WindowManager unavailable type=$name") }
        val view = View(context)
        val params = WindowManager.LayoutParams(1, 1, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT)
        params.gravity = Gravity.TOP or Gravity.START
        params.title = "StudyOnTV overlay probe"
        params.alpha = 0.01f
        return try {
            manager.addView(view, params)
            var removed = true
            try { manager.removeViewImmediate(view) } catch (_: Throwable) { removed = false }
            probeOk = true
            lastProbeErrorKind = ""
            lastProbeError = ""
            if (shouldLogProbeOutcome("ok:$removed:$name")) {
                Diag.warn("Gate", "Settings.canDrawOverlays=false nhưng đầu dò 1×1 addView thành công (removed=$removed type=$name) → AppOps của hãng không đồng bộ, phiên này xử lý như có quyền")
            }
            true
        } catch (e: Throwable) {
            probeOk = false
            record(classify(e), "${e.javaClass.name}: ${e.message ?: ""} type=$name")
            // Khi thăm dò thất bại phải dọn dẹp sạch sẽ, không được để sót lại một cửa sổ 1x1
            try { manager.removeViewImmediate(view) } catch (_: Throwable) { }
            false
        }
    }

    private fun record(kind: String, detail: String) {
        lastProbeErrorKind = kind
        lastProbeError = detail.ifEmpty { kind }
        // Khử trùng theo loại ngoại lệ và loại cửa sổ (bỏ qua thay đổi địa chỉ instance ViewRootImpl$W@xxxx), chỉ ghi ra đĩa khi trạng thái thay đổi
        val normalized = lastProbeError.replace(Regex("@[0-9a-fA-F]+"), "@_")
        if (shouldLogProbeOutcome("fail:$kind:$normalized")) {
            Diag.warn("Gate", "overlay probe failed kind=$kind $lastProbeError")
        }
    }

    private fun classify(e: Throwable): String = when (e) {
        is WindowManager.BadTokenException -> "bad-token"
        is WindowManager.InvalidDisplayException -> "invalid-display"
        is SecurityException -> "permission"
        is IllegalArgumentException -> "illegal-argument"
        else -> "window"
    }
}
