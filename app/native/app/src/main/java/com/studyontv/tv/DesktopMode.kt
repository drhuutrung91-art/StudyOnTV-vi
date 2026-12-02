package com.studyontv.tv

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import org.json.JSONObject

/**
 * Tùy chọn "đặt Học Trước Xem Sau làm màn hình chính TV".
 *
 * [.HomeAlias] trong Manifest mặc định là `android:enabled="false"`: nếu không bật công tắc này,
 * trên TV sẽ hoàn toàn không thấy tùy chọn màn hình chính này, khóa màn hình vẫn dùng cửa sổ nổi + lớp phủ trợ năng như cũ.
 * Chỉ khi phụ huynh bật trong bảng điều khiển mới kích hoạt alias rồi đưa người dùng đến hộp thoại "Chọn ứng dụng màn hình chính" của hệ thống;
 * khi tắt thì vô hiệu hóa alias trở lại, TV quay về màn hình chính ban đầu.
 *
 * Lý do làm thành alias thay vì gắn cứng HomeActivity làm HOME:
 * bật và tắt chỉ tác động một component, tiến trình không bị khởi động lại (DONT_KILL_APP), việc kiểm soát không bị gián đoạn lần nào.
 */
object DesktopMode {
    private const val ALIAS_SUFFIX = ".HomeAlias"

    /** HomeActivity chỉ biên dịch trong src/desktop, ở đây chỉ có thể tra ngược bằng hằng số tên lớp, không thể tham chiếu trực tiếp lớp */
    private const val HOME_ACTIVITY = "com.studyontv.tv.HomeActivity"

    /**
     * Gói phát hành mặc định không khai báo component HOME (một số kho ứng dụng TV sẽ từ chối cài đặt vì điều này), nên chỉ gói desktop mới có tính năng này.
     * Bảng điều khiển dựa vào trường này để quyết định có hiển thị công tắc hay không.
     */
    val supported: Boolean get() = BuildConfig.DESKTOP

    /** Tên lớp của alias đi theo packageName trong Manifest (hậu tố .debug của bản debug không đi kèm), nên tra ngược theo Activity đích */
    private fun alias(context: Context): ComponentName {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(context.packageName)
        // Khi đã tắt thì alias ở trạng thái disabled, bắt buộc kèm GET_DISABLED_COMPONENTS mới tìm thấy, nếu không sẽ không bao giờ bật lại được
        val entries = pm.queryIntentActivities(intent, PackageManager.GET_DISABLED_COMPONENTS).map { it.activityInfo }
        val name = entries.firstOrNull { it.targetActivity == HOME_ACTIVITY }?.name
            ?: entries.firstOrNull { it.name.endsWith(ALIAS_SUFFIX) }?.name
            ?: throw IllegalStateException("Không tìm thấy lối vào màn hình chính TV")
        return ComponentName(context.packageName, name)
    }

    fun enabled(context: Context): Boolean = try {
        context.packageManager.getComponentEnabledSetting(alias(context)) ==
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
    } catch (_: Exception) { false }

    /** Màn hình chính mặc định hiện tại của hệ thống là ứng dụng nào */
    @Suppress("DEPRECATION")
    fun currentHome(context: Context): String? = try {
        context.packageManager.resolveActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY
        )?.activityInfo?.packageName
    } catch (_: Exception) { null }

    fun isDefault(context: Context): Boolean = currentHome(context) == context.packageName

    fun state(context: Context): JSONObject {
        val home = currentHome(context)
        val label = home?.let {
            try { context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(it, 0)).toString() }
            catch (_: Exception) { null }
        }
        return JSONObject()
            .put("supported", supported)
            .put("enabled", supported && enabled(context))
            .put("isDefault", home == context.packageName)
            .put("homePackage", home ?: "")
            .put("homeLabel", label ?: "")
    }

    /** Mở hộp thoại "Chọn màn hình chính" của hệ thống; một số TV không có hộp thoại này và sẽ chuyển thẳng sang màn hình chính mặc định hiện tại */
    fun openChooser(context: Context) {
        try {
            context.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            Diag.warn("Desktop", "open home chooser failed: ${e.javaClass.simpleName}")
        }
    }

    internal fun shouldOpenChooserAfterToggle(on: Boolean, wasDefault: Boolean): Boolean = on || wasDefault

    fun setEnabled(context: Context, on: Boolean): JSONObject {
        if (!supported) throw IllegalStateException("Gói cài đặt này không hỗ trợ màn hình chính TV")
        val wasDefault = isDefault(context)
        val pm = context.packageManager
        pm.setComponentEnabledSetting(alias(context),
            if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP)
        if (enabled(context) != on) throw IllegalStateException(if (on) "Bật màn hình chính TV thất bại" else "Tắt màn hình chính TV thất bại")
        Diag.info("Desktop", "desktop ${if (on) "enabled" else "disabled"} by parent")
        // Sau khi bật lập tức đưa người dùng tới màn hình chọn Home; khi tắt, nếu trước khi vô hiệu hóa chính mình đang giữ Home thì cũng phát một lần để hệ thống tiếp quản
        if (shouldOpenChooserAfterToggle(on, wasDefault)) openChooser(context)
        return state(context)
    }

    /** Dự phòng: khi màn hình chính của chính mình không khởi chạy được, tự vô hiệu hóa và trả TV về màn hình chính hệ thống để tránh tình trạng "TV không có màn hình chính" */
    fun failToSystemHome(context: Context, reason: String) {
        Diag.error("Desktop", "desktop failed, falling back to system home: $reason")
        try {
            context.packageManager.setComponentEnabledSetting(alias(context),
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
        } catch (_: Exception) { }
        openChooser(context)
    }
}
