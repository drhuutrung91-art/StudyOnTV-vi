package com.studyontv.tv

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller

/**
 * 接收系统 PackageInstaller 的安装结果。
 *
 * 安装成功时本应用会被系统替换，进程随即结束，所以成功分支只需要清掉「安装中 / 上次失败原因」；
 * 失败分支把系统的原始原因记进 [Prefs] 和诊断日志，更新页和家长面板都能直接显示，
 * 不用再让家长去猜「是不是网络问题」。
 */
class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ApkInstaller.ACTION_INSTALL_RESULT) return
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, Int.MIN_VALUE)
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            // 系统把「安装确认」交回给我们：必须由这里把确认页拉起来，否则家长只看到转圈
            val confirm = if (android.os.Build.VERSION.SDK_INT >= 33)
                intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
            else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_INTENT)
            GateService.allowInstallPage()
            if (confirm != null) {
                try {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(confirm)
                    Updater.onInstallPendingUserAction()
                    Diag.info("Install", "user confirm page started")
                    return
                } catch (e: Exception) {
                    Diag.warn("Install", "cannot start confirm page: ${e.javaClass.simpleName}")
                }
            }
            // 拉不起确认页（部分电视限制后台启动界面）：退回交给系统安装器
            if (ApkInstaller.fallbackToView(context)) {
                Updater.onInstallPendingUserAction()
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
         * 将 PackageInstaller 状态码与底层 message 映射为家长可读的中文提示。
         * 国产电视/手机 ROM 在用户取消或未授权安装时常误报 STATUS_FAILURE_INCOMPATIBLE，
         * 但 message 里带 INSTALL_FAILED_USER_RESTRICTED / INSTALL_CANCELED_BY_USER，
         * 必须优先按 message 根因归类，避免误导成「系统不兼容」。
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
