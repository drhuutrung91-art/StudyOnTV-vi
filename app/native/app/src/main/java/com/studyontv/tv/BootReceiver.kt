package com.studyontv.tv

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent


class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        // Sau khi khởi động máy, khởi động nhanh ở một số TV, và sau khi ứng dụng tự cập nhật cài đè, đều cần kéo dịch vụ quản lý chạy lại
        if (action in setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
                "android.intent.action.QUICKBOOT_POWERON", "com.htc.intent.action.QUICKBOOT_POWERON",
                "android.intent.action.LOCKED_BOOT_COMPLETED",
                "com.tcl.android.intent.action.BOOT_COMPLETED",
                "com.hisense.intent.action.BOOT_COMPLETED")) {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
                val um = context.getSystemService(Context.USER_SERVICE) as? android.os.UserManager
                if (um != null && !um.isUserUnlocked) return
            }
            UninstallGuard.restoreOwnerPolicy(context)
            Prefs.setUpdateInProgress(context, false)
            if (action != Intent.ACTION_MY_PACKAGE_REPLACED) Watchdog.bootBroadcast(context)
            // Một số TV khi đánh thức STR chỉ phát QUICKBOOT_POWERON mà boot_count không đổi: tăng thế hệ chờ (standby generation) để đảm bảo tùy chọn "đến lần tắt máy này" trên TV khôi phục đáng tin cậy
            if (action in setOf("android.intent.action.QUICKBOOT_POWERON", "com.htc.intent.action.QUICKBOOT_POWERON")) {
                try { DeviceRuntime.ensure(context); DeviceRuntime.learning.recordStandby() } catch (_: Exception) { }
            }
            // Tự phục hồi qua Sync Framework: đăng ký tài khoản phục hồi; khi có WRITE_SECURE_SETTINGS thì khôi phục lại dịch vụ trợ năng và kéo dịch vụ chạy lên
            GuardSync.ensure(context)
            GuardSync.heal(context)
            GateService.ensureRunning(context, if (action == Intent.ACTION_MY_PACKAGE_REPLACED) "update" else "boot")
            return
        }
        // Sáng màn hình / mở khóa người dùng / thay đổi mạng: lớp dự phòng để kéo chạy lại nhanh sau khi tiến trình bị kill
        // Chỉ kéo chạy lên khi đã có cấu hình kiểm soát, tránh ảnh hưởng thiết bị chưa ghép nối
        if (action in setOf(Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT,
                "android.net.conn.CONNECTIVITY_CHANGE", Watchdog.REVIVE_ACTION)) {
            if (GateService.running) return          // Đang chạy rồi, không cần thao tác
            if (!Prefs.onboarded(context)) return      // Chưa hoàn tất hướng dẫn ban đầu, không kéo chạy
            if (action == Intent.ACTION_SCREEN_ON) {
                // Khi tiến trình bị kill trong lúc tắt màn hình nên bỏ lỡ ACTION_SCREEN_OFF, màn hình sáng lên nghĩa là vừa trải qua một lần chờ tắt màn hình
                try { DeviceRuntime.ensure(context); DeviceRuntime.learning.recordStandby() } catch (_: Exception) { }
            }
            GuardSync.heal(context)
            GateService.ensureRunning(context, "revive")
        }
    }
}
