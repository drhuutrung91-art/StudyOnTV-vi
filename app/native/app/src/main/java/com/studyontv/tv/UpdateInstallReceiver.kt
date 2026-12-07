package com.studyontv.tv

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller

/**
 * Nhận kết quả cài đặt từ PackageInstaller của hệ thống.
 *
 * Khi cài đặt thành công, ứng dụng này sẽ bị hệ thống thay thế và tiến trình kết thúc ngay, nên nhánh thành công chỉ cần xóa "đang cài đặt / lý do thất bại lần trước";
 * nhánh thất bại ghi nguyên nhân gốc của hệ thống vào [Prefs] và nhật ký chẩn đoán để cả trang cập nhật lẫn bảng phụ huynh đều hiển thị trực tiếp,
 * không để phụ huynh phải đoán "có phải do lỗi mạng không".
 */
class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ApkInstaller.ACTION_INSTALL_RESULT) return
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, Int.MIN_VALUE)
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            // Hệ thống trả lại bước "xác nhận cài đặt" cho ứng dụng: bắt buộc phải mở trang xác nhận từ đây, nếu không phụ huynh chỉ thấy vòng xoay chờ
            val confirm = if (android.os.Build.VERSION.SDK_INT >= 33)
                intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
            else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_INTENT)
            GateService.allowInstallPage()
            val targetVer = Updater.cachedInfo(context)?.latest.orEmpty()
            if (confirm != null) {
                try {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(confirm)
                    Updater.onInstallPendingUserAction(version = targetVer)
                    val targetComp = confirm.component?.flattenToShortString() ?: confirm.action.orEmpty()
                    Diag.info("Install", "user confirm page started target=$targetComp")
                    return
                } catch (e: Exception) {
                    Diag.warn("Install", "cannot start confirm page: ${e.javaClass.simpleName}")
                }
            }
            // Không kéo được trang xác nhận lên (một số TV hạn chế mở giao diện từ nền): lùi về giao cho trình cài đặt hệ thống
            if (ApkInstaller.fallbackToView(context)) {
                Updater.onInstallPendingUserAction(version = targetVer)
                Diag.info("Install", "fallback installer started")
            } else {
                val err = ApkInstaller.lastError.ifEmpty { "Không thể mở trang xác nhận cài đặt" }
                Prefs.setUpdateInstallError(context, err)
                Prefs.setUpdateInProgress(context, false)
                Updater.onInstallResult(success = false, message = err)
            }
            return
        }
        if (status == PackageInstaller.STATUS_SUCCESS) {
            Diag.info("Install", "install succeeded")
            Prefs.setUpdateInstallError(context, "")
            Prefs.setUpdateInProgress(context, false)
            Updater.onInstallResult(success = true, message = "Cài đặt thành công")
            return
        }
        val detail = formatInstallFailure(status, message)
        Diag.error("Install", "install failed status=$status message=$message")
        val trimmed = detail.take(300)
        Prefs.setUpdateInstallError(context, trimmed)
        Prefs.setUpdateInProgress(context, false)
        Updater.onInstallResult(success = false, message = trimmed)
    }

    companion object {
        /**
         * Ánh xạ mã trạng thái PackageInstaller và message tầng dưới thành thông báo dễ hiểu cho phụ huynh.
         * ROM TV/điện thoại nội địa khi người dùng hủy hoặc chưa cấp quyền cài đặt thường báo nhầm STATUS_FAILURE_INCOMPATIBLE,
         * nhưng trong message lại có INSTALL_FAILED_USER_RESTRICTED / INSTALL_CANCELED_BY_USER,
         * phải ưu tiên phân loại theo nguyên nhân gốc trong message để tránh gây hiểu nhầm là "Hệ thống không tương thích".
         */
        internal fun formatInstallFailure(status: Int, message: String): String {
            val clean = message.trim()
            val upper = clean.uppercase(java.util.Locale.US)
            val text = when {
                upper.contains("INSTALL_CANCELED_BY_USER") || upper.contains("USER REJECTED") ->
                    "Đã hủy cài đặt hoặc chưa cấp quyền cài đặt"
                upper.contains("INSTALL_FAILED_USER_RESTRICTED") ->
                    "Hệ thống hạn chế cài đặt ứng dụng, vui lòng cho phép cài đặt ứng dụng không rõ nguồn gốc trong Cài đặt hệ thống"
                upper.contains("PERMISSION DENIED") ->
                    "Không có quyền cài đặt, vui lòng cho phép cài đặt ứng dụng không rõ nguồn gốc trong Cài đặt hệ thống trước"
                else -> when (status) {
                    PackageInstaller.STATUS_PENDING_USER_ACTION -> "Đang chờ người dùng xác nhận cài đặt"
                    PackageInstaller.STATUS_FAILURE_ABORTED -> "Cài đặt đã bị hủy"
                    PackageInstaller.STATUS_FAILURE_BLOCKED -> "Hệ thống chặn cài đặt ứng dụng này"
                    PackageInstaller.STATUS_FAILURE_CONFLICT -> "Gói cài đặt xung đột với phiên bản đã cài"
                    PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "Gói cài đặt không tương thích với hệ thống thiết bị hiện tại"
                    PackageInstaller.STATUS_FAILURE_INVALID -> "Gói cài đặt không hợp lệ hoặc đã bị hỏng"
                    PackageInstaller.STATUS_FAILURE_STORAGE -> "Dung lượng lưu trữ thiết bị không đủ"
                    else -> "Cài đặt thất bại (trạng thái $status)"
                }
            }
            return if (clean.isEmpty()) text else "$text: $clean"
        }
    }
}
