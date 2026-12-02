package com.studyontv.tv

import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent

/**
 * Chống gỡ cài đặt (Issue #4): sau khi kích hoạt làm "Ứng dụng quản trị thiết bị", hệ thống không cho phép gỡ trực tiếp; trẻ xóa trong "Ứng dụng của tôi" sẽ thất bại.
 * Phụ huynh cần tắt trước trong mục "Ứng dụng quản trị thiết bị" của Cài đặt hệ thống mới gỡ được. Không xin bất kỳ chính sách quản trị nào.
 */
class UninstallGuard : DeviceAdminReceiver() {
    override fun onEnabled(context: Context, intent: Intent) {
        context.getSharedPreferences("sotv", Context.MODE_PRIVATE).edit().putBoolean("uninstall_guard_enabled", true).apply()
        restoreOwnerPolicy(context)
    }

    override fun onDisableRequested(context: Context, intent: Intent): CharSequence {
        SystemSettingsGuard.onPotentialTamper(context)
        return "Sau khi tắt, \"Học Trước Xem Sau\" có thể bị gỡ cài đặt và quản lý thời gian sử dụng cũng sẽ hết hiệu lực. Vui lòng xác nhận phụ huynh đang thao tác."
    }

    companion object {
        fun component(context: Context) = ComponentName(context, UninstallGuard::class.java)
        fun owner(context: Context): Boolean = try {
            (context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager).isDeviceOwnerApp(context.packageName)
        } catch (_: Exception) { false }
        fun restoreOwnerPolicy(context: Context) {
            if (!owner(context)) return
            try {
                val enabled = context.getSharedPreferences("sotv", Context.MODE_PRIVATE).getBoolean("uninstall_guard_enabled", true)
                (context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager).setUninstallBlocked(component(context), context.packageName, enabled)
            } catch (e: Exception) { Diag.warn("Guard", "cannot restore device owner uninstall policy") }
        }
        fun setEnabled(context: Context, enabled: Boolean) {
            val manager = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
            if (owner(context)) manager.setUninstallBlocked(component(context), context.packageName, enabled)
            else {
                require(!enabled) { "Vui lòng cấp quyền quản trị thiết bị trên thiết bị được quản lý" }
                manager.removeActiveAdmin(component(context))
            }
            context.getSharedPreferences("sotv", Context.MODE_PRIVATE).edit().putBoolean("uninstall_guard_enabled", enabled).apply()
        }
        fun active(context: Context): Boolean = try {
            val manager = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
            if (manager.isDeviceOwnerApp(context.packageName)) manager.isUninstallBlocked(component(context), context.packageName)
            else manager.isAdminActive(component(context))
        } catch (_: Exception) { false }
        fun requestIntent(context: Context): Intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
            .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, component(context))
            .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, "Sau khi bật, trẻ sẽ không thể gỡ cài đặt trực tiếp \"Học Trước Xem Sau\". Phụ huynh cần tắt tại đây trước khi gỡ cài đặt.")
    }
}
