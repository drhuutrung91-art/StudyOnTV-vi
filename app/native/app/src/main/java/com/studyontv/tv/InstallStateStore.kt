package com.studyontv.tv

import android.content.Context
import org.json.JSONObject

/**
 * Lưu trữ và đối soát trạng thái cài đặt cập nhật trực tuyến qua các lần khởi động lại (#220 / #225).
 *
 * TV Xiaomi v.v. sau khi bàn giao gói cài đặt cho trình cài đặt hệ thống thường tắt ứng dụng trong vài chục mili-giây;
 * nếu trạng thái chỉ nằm trong bộ nhớ, sau khi tiến trình khởi động lại bảng phụ huynh sẽ thấy `installState=idle`.
 * Chỉ lưu xuống đĩa 2 trạng thái `installing` và `error`, không ghi tiến độ tải xuống để tránh ghi đĩa liên tục.
 */
internal object InstallStateStore {
    @Volatile private var appContextRef: Context? = null

    /** Được DeviceRuntime / UpdateActivity truyền applicationContext khi khởi động tiến trình. */
    fun attach(ctx: Context) {
        appContextRef = ctx.applicationContext ?: ctx
    }

    private fun toJson(snap: Updater.InstallSnapshot): String = JSONObject()
        .put("state", snap.state)
        .put("progress", snap.progress)
        .put("message", snap.message)
        .put("version", snap.version)
        .put("updatedAtMs", snap.updatedAtMs)
        .put("waitingUser", snap.waitingUser)
        .toString()

    private fun parse(raw: String): Updater.InstallSnapshot? = try {
        val o = JSONObject(raw)
        val state = o.optString("state", "").trim()
        if (state.isEmpty()) null else Updater.InstallSnapshot(
            state = state,
            progress = o.optInt("progress", 0).coerceIn(0, 100),
            message = o.optString("message", ""),
            version = o.optString("version", ""),
            updatedAtMs = o.optLong("updatedAtMs", 0L),
            waitingUser = o.optBoolean("waitingUser", false)
        )
    } catch (_: Exception) {
        null
    }

    fun load(ctx: Context): Updater.InstallSnapshot? = parse(Prefs.installSnapshot(ctx))

    /** Kiểm tra ứng dụng có còn phiên cài đặt PackageInstaller nào chưa kết thúc không (#225 / #227). */
    fun hasActiveSession(ctx: Context): Boolean = try {
        val pkg = ctx.packageName
        ctx.packageManager.packageInstaller.mySessions.any { session ->
            session.appPackageName == null || session.appPackageName == pkg
        }
    } catch (_: Exception) {
        false
    }

    /** Chỉ lưu trạng thái đang bàn giao cài đặt / lỗi; các trạng thái khác bỏ qua. */
    fun persist(snap: Updater.InstallSnapshot) {
        val ctx = appContextRef ?: return
        when (snap.state) {
            "installing", "error" -> Prefs.setInstallSnapshot(ctx, toJson(snap))
            "idle" -> Prefs.setInstallSnapshot(ctx, "")
            else -> Unit
        }
    }

    fun clear() {
        appContextRef?.let { Prefs.setInstallSnapshot(it, "") }
    }

    /**
     * Đối soát ảnh chụp trạng thái cài đặt đã lưu với phiên bản hiện tại sau khi khởi động lại (#220 / #225):
     * - Phiên bản mục tiêu đã cài xong (hiện tại >= mục tiêu) -> trả về null để xóa trạng thái và gói sẵn sàng;
     * - Đang chờ người dùng xác nhận hoặc hệ thống vẫn còn phiên cài đặt (trong 15 phút) -> giữ installing(waitingUser=true);
     * - Vừa commit phiên đã bị ROM dừng cưỡng bức (trong 3 phút gia hạn) -> giữ installing;
     * - Quá cửa sổ chờ và không có phiên hoạt động -> chuyển sang trạng thái error để phụ huynh bấm thử lại.
     */
    fun reconcile(
        saved: Updater.InstallSnapshot,
        currentVersion: String,
        nowMs: Long,
        hasActiveSession: Boolean = false
    ): Updater.InstallSnapshot? {
        if (saved.state != "installing" && saved.state != "error") return null
        if (saved.version.isNotBlank() && !Updater.isNewer(saved.version, currentVersion)) return null
        if (saved.state == "error") return saved

        val ageMs = if (saved.updatedAtMs > 0L) (nowMs - saved.updatedAtMs).coerceAtLeast(0L) else 0L
        if ((saved.waitingUser || hasActiveSession) && ageMs < Updater.CONFIRM_TTL_MS) {
            return saved.copy(
                state = "installing",
                progress = 100,
                message = "Vui lòng chọn «Tiếp tục cập nhật» trên màn hình thiết bị để xác nhận cài đặt",
                waitingUser = true
            )
        }
        if (saved.updatedAtMs > 0L && ageMs < Updater.HANDOFF_RESTORE_GRACE_MS) {
            return saved.copy(
                state = "installing",
                progress = 100,
                message = saved.message.ifBlank { "Gói cài đặt đã gửi tới hệ thống, vui lòng chọn «Tiếp tục cập nhật» trên thiết bị" }
            )
        }
        val target = saved.version.trim()
        val message = if (target.isEmpty()) {
            "Lần cài đặt trước chưa hoàn tất: thiết bị đã khởi động lại trong lúc cài. Vui lòng xác nhận trên thiết bị hoặc nhấn «Thử lại cập nhật»."
        } else {
            "Lần cài đặt trước chưa hoàn tất: thiết bị đã khởi động lại khi cài v$target và chưa thấy bản mới. Vui lòng xác nhận trên thiết bị hoặc nhấn «Thử lại cập nhật»."
        }
        return Updater.InstallSnapshot(
            state = "error",
            progress = 100,
            message = message,
            version = saved.version,
            updatedAtMs = nowMs,
            waitingUser = false
        )
    }
}
