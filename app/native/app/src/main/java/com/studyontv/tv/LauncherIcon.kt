package com.studyontv.tv

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

/**
 * Ẩn biểu tượng ngoài màn hình chính: lối vào trong danh sách ứng dụng màn hình chính / TV là activity-alias ([.Launcher]) trong Manifest,
 * tắt nó đi chỉ là không hiển thị biểu tượng nữa, còn MainActivity, foreground service, dịch vụ trợ năng và broadcast khởi động đều không bị ảnh hưởng,
 * cũng không giống tính năng "ẩn ứng dụng" của hãng làm giấu hẳn app trong hệ thống dẫn tới bị dọn nền.
 *
 * Lối vào khôi phục: nhấn vào thông báo "Quản lý thời gian sử dụng" trên thanh thông báo để mở app, hoặc vào "Cài đặt -> Thiết bị" trên trang phụ huynh để khôi phục một chạm.
 */
object LauncherIcon {
    /**
     * Tên lớp của alias đi theo package name trong Manifest chứ không theo applicationId (hậu tố .debug của bản debug sẽ không đi kèm),
     * nên cần tìm từ thông tin đã cài đặt theo tiêu chí "alias có đích là MainActivity".
     * Bắt buộc phải truyền GET_DISABLED_COMPONENTS: sau khi ẩn thì bản thân alias ở trạng thái disabled, mặc định không truy vấn được,
     * nếu không sẽ không bao giờ khôi phục lại được biểu tượng nữa.
     */
    @Suppress("DEPRECATION")
    private fun alias(context: Context): ComponentName {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(context.packageName)
        val entries = pm.queryIntentActivities(intent, PackageManager.GET_DISABLED_COMPONENTS).map { it.activityInfo }
        val name = entries.firstOrNull { it.targetActivity == MainActivity::class.java.name }?.name
            ?: entries.firstOrNull { it.name.endsWith(".Launcher") }?.name
            ?: throw IllegalStateException("Không tìm thấy lối vào màn hình chính")
        return ComponentName(context.packageName, name)
    }

    fun hidden(context: Context): Boolean = try {
        context.packageManager.getComponentEnabledSetting(alias(context)) ==
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
    } catch (_: Exception) { false }

    /** DONT_KILL_APP: sau khi đổi không được khởi động lại tiến trình, nếu không việc kiểm soát sẽ bị gián đoạn một lần */
    fun setHidden(context: Context, hidden: Boolean): Boolean {
        context.packageManager.setComponentEnabledSetting(
            alias(context),
            if (hidden) PackageManager.COMPONENT_ENABLED_STATE_DISABLED else PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP
        )
        val now = hidden(context)
        if (now != hidden) throw IllegalStateException(if (hidden) "Ẩn biểu tượng màn hình chính thất bại" else "Khôi phục biểu tượng màn hình chính thất bại")
        return now
    }
}
