package com.studyontv.tv

import android.app.Activity
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/**
 * Hướng dẫn cấp quyền. Tham khảo mục "Cài đặt" của Apple TV: bên trái là giải thích và thao tác, bên phải là danh sách quyền có thể chọn theo cả dòng,
 * bên phải mỗi dòng hiển thị "Đã bật / Đi bật", tự động làm mới sau khi quay lại từ cài đặt hệ thống. Trên điện thoại hiển thị một cột.
 */
class OnboardingActivity : Activity() {
    private data class Item(val row: TvUi.Row, val enabled: () -> Boolean, val optional: Boolean)
    private val items = mutableListOf<Item>()
    private lateinit var modeTitle: TextView
    private lateinit var modeDescription: TextView
    private lateinit var modeDot: View
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private var notificationRequested = false
    private val refreshStatus = object : Runnable {
        override fun run() { refresh(); handler.postDelayed(this, 1000) }
    }
    private val tv get() = DeviceBridge.isTv(this)
    private fun dp(value: Int) = TvUi.dp(this, value)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!AdminAuth.configured(this)) {
            startActivity(Intent(this, ParentActivity::class.java)); finish(); return
        }
        DeviceRuntime.ensure(this)
        if (tv) requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        val p = TvUi.palette(this)
        window.decorView.setBackgroundColor(p.bg)

        // Bên trái: tiêu đề, trạng thái hiện tại, thao tác
        val intro = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        intro.addView(TvUi.text(this, "Quản lý thời gian sử dụng", if (tv) 15f else 13f, p.text2, true))
        intro.addView(TvUi.text(this, "Bật một vài quyền,\nđến giờ sẽ tự động nhắc học", if (tv) 34f else 26f, p.text, true).apply { setLineSpacing(0f, 1.15f) },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        intro.addView(TvUi.text(this, "Tất cả đều có thể điều chỉnh sau trong cài đặt phụ huynh. Chỉ cần quyền cửa sổ nổi là có thể bắt đầu sử dụng, các quyền còn lại giúp đếm giờ chính xác hơn.", if (tv) 16f else 14f, p.text2).apply { setLineSpacing(0f, 1.3f) },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })
        val status = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = GradientDrawable().apply { setColor(p.surface); cornerRadius = dp(14).toFloat() }
        }
        modeDot = View(this)
        status.addView(modeDot, LinearLayout.LayoutParams(dp(10), dp(10)).apply { rightMargin = dp(12) })
        val statusCopy = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        modeTitle = TvUi.text(this, "", if (tv) 16f else 14f, p.text, true)
        modeDescription = TvUi.text(this, "", if (tv) 13f else 12f, p.text2)
        statusCopy.addView(modeTitle); statusCopy.addView(modeDescription, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) })
        status.addView(statusCopy, LinearLayout.LayoutParams(0, -2, 1f))
        intro.addView(status, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(24) })
        val actions = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val manage = TvUi.button(this, "Hoàn tất, vào cài đặt phụ huynh", true) { complete(true) }.apply { minHeight = dp(52); minimumHeight = dp(52) }
        val learn = TvUi.button(this, "Bắt đầu học ngay") { complete(false) }.apply { minHeight = dp(52); minimumHeight = dp(52) }
        val studyOnly = TvUi.button(this, "Chỉ dùng để luyện đề & học thuộc (không cần quyền, vào thẳng)") { completeStudyOnly() }.apply { minHeight = dp(52); minimumHeight = dp(52) }
        actions.addView(manage, LinearLayout.LayoutParams(-1, -2))
        actions.addView(learn, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(if (tv) 12 else 10) })
        actions.addView(studyOnly, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(if (tv) 12 else 10) })

        // Bên phải: danh sách quyền
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun add(icon: Int, title: String, description: String, optional: Boolean, enabled: () -> Boolean, action: () -> Unit) {
            val row = TvUi.row(this, icon, title, description, action)
            items.add(Item(row, enabled, optional))
            list.addView(row.view, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(if (tv) 8 else 10) })
        }
        list.addView(TvUi.text(this, "Quyền", if (tv) 14f else 13f, p.text3, true), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10); leftMargin = dp(4) })
        add(android.R.drawable.ic_menu_view, "Cửa sổ nổi", "Hiển thị trang học phía trên các ứng dụng khác khi hết giờ", false, { GateOverlay.canDraw(this) }) {
            openSettings(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, true)
        }
        add(android.R.drawable.ic_menu_manage, "Dịch vụ trợ năng", if (tv) "Nhận biết kịp thời khi chuyển ứng dụng, một số TV không hỗ trợ" else "Nhận biết kịp thời khi chuyển ứng dụng", true, { WatchAccessibilityService.connected }) {
            openSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        }
        add(android.R.drawable.ic_menu_agenda, "Quyền truy cập thông báo", "Khởi động lại từ dịch vụ thông báo sau khi bị hệ thống dọn dẹp; không đọc nội dung thông báo", true, { RevivalListener.enabled(this) }) {
            openNotificationAccess()
        }
        add(android.R.drawable.ic_menu_recent_history, "Quyền truy cập sử dụng", "Chỉ thống kê thời lượng sử dụng của các ứng dụng khác", true, { Foreground.hasUsageAccess(this) }) {
            openSettings(Settings.ACTION_USAGE_ACCESS_SETTINGS)
        }
        add(android.R.drawable.ic_lock_idle_alarm, "Chạy nền", "Tắt tối ưu hóa pin để giảm nguy cơ bị hệ thống dọn dẹp", true, { KeepAlive.ignoringBattery(this) }) {
            if (Build.VERSION.SDK_INT >= 23 && !KeepAlive.ignoringBattery(this)) openSettings(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, true, Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            else openSettings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, true)
        }
        add(android.R.drawable.ic_lock_lock, "Chống gỡ cài đặt", "Trẻ không thể xóa trực tiếp ứng dụng, phụ huynh có thể tắt bất cứ lúc nào", true, { UninstallGuard.active(this) }) {
            if (UninstallGuard.active(this)) openSettings(Settings.ACTION_SECURITY_SETTINGS)
            else try { GateService.openingSystemPage(parentAuthorized = true); startActivity(UninstallGuard.requestIntent(this)) } catch (_: Exception) {
                Toast.makeText(this, "Thiết bị này không hỗ trợ ứng dụng quản trị thiết bị, không thể bật chống gỡ cài đặt", Toast.LENGTH_LONG).show()
            }
        }
        // TV thường không hiển thị thông báo, chỉ nhắc trên điện thoại / máy tính bảng
        if (!tv && Build.VERSION.SDK_INT >= 33) add(android.R.drawable.ic_dialog_info, "Thông báo", "Hiển thị thông báo thường trực «Đang quản lý thời gian sử dụng»", true,
            { checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED }) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 9)
        }
        // #130: Nhiều TV / máy chiếu / máy tính bảng giấu menu cài đặt gốc khiến phụ huynh không tìm thấy chỗ cấp quyền.
        // Dòng này không hiện "Đã bật / Chưa bật", chỉ mở thẳng phần cài đặt hệ thống đầy đủ.
        val systemSettings = TvUi.row(this, android.R.drawable.ic_menu_preferences, "Mở cài đặt hệ thống", "Mở cài đặt đầy đủ khi không tìm thấy mục quản lý ứng dụng hoặc cấp quyền", ::openSystemSettings)
        list.addView(systemSettings.view, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(if (tv) 8 else 10) })
        list.addView(TvUi.text(this, if (tv) "Một số TV không có «Tối ưu hóa pin», bạn có thể cho phép tự khởi động trong mục «Quản lý ứng dụng» của hệ thống." else "Một số điện thoại cũng cần cho phép «Tự khởi động» hoặc «Hoạt động nền» trong cài đặt hệ thống.", if (tv) 13f else 12f, p.text3),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6); leftMargin = dp(4) })
        // Đưa ra hướng dẫn tự khởi chạy cụ thể hơn cho các hãng phổ biến; nội dung dùng chung với trang phụ huynh
        val brandTip = KeepAlive.brandTip(tv)
        if (brandTip != null) list.addView(TvUi.text(this, brandTip, if (tv) 12f else 11f, p.text3),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4); leftMargin = dp(4) })

        // TV và máy tính bảng màn hình ngang (chiều rộng >= 840dp) dùng hai cột trái phải, điện thoại dùng một cột
        val wide = tv || resources.configuration.screenWidthDp >= 840
        val root: View = if (wide) {
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(64), dp(24), dp(64), dp(24))
                val left = LinearLayout(this@OnboardingActivity).apply { orientation = LinearLayout.VERTICAL; addView(intro); addView(actions, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(24) }) }
                addView(ScrollView(this@OnboardingActivity).apply { isVerticalScrollBarEnabled = false; clipToPadding = false; setPadding(dp(4), dp(8), dp(4), dp(8)); addView(left) },
                    LinearLayout.LayoutParams(0, -2, 0.42f))
                addView(ScrollView(this@OnboardingActivity).apply { isVerticalScrollBarEnabled = false; clipToPadding = false; setPadding(dp(12), dp(12), dp(12), dp(12)); addView(list) },
                    LinearLayout.LayoutParams(0, -2, 0.58f).apply { leftMargin = dp(48) })
            }
        } else {
            ScrollView(this).apply {
                isFillViewport = true
                addView(LinearLayout(this@OnboardingActivity).apply {
                    orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(32), dp(20), dp(24))
                    addView(intro); addView(list, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(24) })
                    addView(actions, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(20) })
                })
            }
        }
        setContentView(root)
        refresh()
        // Quyền đầu tiên chưa bật sẽ nhận tiêu điểm; nếu đã bật hết thì trỏ thẳng vào "Hoàn tất"
        (items.firstOrNull { !it.enabled() }?.row?.view ?: manage).requestFocus()
        maybeRequestNotifications()
    }

    private fun openSettings(action: String, packageSpecific: Boolean = false, fallback: String? = null) {
        GateService.openingSystemPage(parentAuthorized = true)
        val options = mutableListOf(Intent(action).apply { if (packageSpecific) data = Uri.parse("package:$packageName") })
        if (packageSpecific) options.add(Intent(action))
        if (fallback != null) options.add(Intent(fallback))
        options.add(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        options.add(Intent(Settings.ACTION_SETTINGS))
        for (intent in options) try { startActivity(intent); return } catch (_: Exception) { }
        Toast.makeText(this, "Vui lòng điều chỉnh quyền trong Cài đặt hệ thống", Toast.LENGTH_SHORT).show()
    }

    /** #130: Mở thẳng cài đặt hệ thống đầy đủ để phụ huynh vẫn tìm được trang cấp quyền khi TV ẩn menu */
    private fun openSystemSettings() {
        if (!DeviceBridge.openSystemSettings(this)) Toast.makeText(this, "Thiết bị này không có trang Cài đặt hệ thống có thể mở trực tiếp, bạn có thể cấp quyền qua ADB bằng máy tính", Toast.LENGTH_LONG).show()
    }

    /** Quyền truy cập thông báo: lối vào thường bị cắt bỏ trên TV, nếu không có trang cài đặt thì đưa trực tiếp lệnh ADB có thể sao chép. */
    private fun openNotificationAccess() {
        GateService.openingSystemPage(parentAuthorized = true)
        try { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)); return } catch (_: Exception) { }
        Toast.makeText(this, "Thiết bị này không có trang cài đặt «Quyền truy cập thông báo». Có thể bật bằng ADB:\n${RevivalListener.adbCommand(this)}", Toast.LENGTH_LONG).show()
    }

    private fun maybeRequestNotifications() {
        if (tv || Build.VERSION.SDK_INT < 33 || notificationRequested || Prefs.notificationAsked(this)) return
        if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED) return
        notificationRequested = true
        Prefs.setNotificationAsked(this, true)
        requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 9)
    }

    private fun complete(manage: Boolean) {
        DeviceRuntime.store.saveConfig(org.json.JSONObject().put("supervisionEnabled", true))
        DeviceRuntime.learning.status()
        Prefs.setOnboarded(this, true)
        try { GateService.start(this) } catch (_: RuntimeException) {
            Toast.makeText(this, "Quản lý nền tạm thời chưa khởi động, bạn vẫn có thể tiếp tục học", Toast.LENGTH_SHORT).show()
        }
        GateService.refreshNow()
        startActivity(Intent(this, if (manage) ParentActivity::class.java else MainActivity::class.java))
        finish()
    }

    /** Chế độ học thuần túy không cần cấp quyền: tắt khóa màn hình theo thời lượng chạy nền, dùng trực tiếp ứng dụng như công cụ luyện đề và ghi nhớ Ebbinghaus. */
    private fun completeStudyOnly() {
        DeviceRuntime.store.saveConfig(org.json.JSONObject().put("supervisionEnabled", false))
        DeviceRuntime.learning.status()
        Prefs.setOnboarded(this, true)
        GateService.hideGates()
        GateService.refreshNow()
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    private fun refresh() {
        if (!::modeTitle.isInitialized) return
        val p = TvUi.palette(this)
        items.forEach { val on = it.enabled(); it.row.setStatus(if (on) "Đã bật" else if (it.optional) "Chưa bật" else "Bật ngay", on) }
        val overlay = GateOverlay.canDraw(this)
        val usage = Foreground.hasUsageAccess(this)
        val supervisionEnabled = try { DeviceRuntime.store.config().optBoolean("supervisionEnabled", true) } catch (_: Throwable) { true }
        val (title, description, ready) = when {
            !supervisionEnabled -> Triple("Đang ở chế độ chỉ học", "Nhấn «Hoàn tất» hoặc «Bắt đầu học ngay» để khôi phục quản lý thời gian", false)
            overlay && (WatchAccessibilityService.connected || usage) -> Triple("Đã sẵn sàng", "Đến giờ sẽ tự động hiển thị trang học, đếm giờ chính xác", true)
            overlay -> Triple("Cơ bản sẵn sàng", "Sau khi rời trang học sẽ đếm giờ theo thời gian sáng màn hình", true)
            usage -> Triple("Có thể ghi nhận thời gian sử dụng", "Cần bật cửa sổ nổi để hiển thị trang học khi hết giờ", false)
            else -> Triple("Chưa bật", "Nên bật ít nhất quyền cửa sổ nổi", false)
        }
        modeTitle.text = title; modeDescription.text = description
        modeDot.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (ready) p.ok else p.warn) }
    }

    override fun onResume() {
        super.onResume()
        // Sau khi quay lại từ cài đặt hệ thống phải thăm dò lại cửa sổ nổi: trên các dòng như Changhong, Settings.canDrawOverlays luôn trả về false,
        // chỉ phép thăm dò addView thực tế mới xác nhận được, nếu không phụ huynh cấp quyền xong quay lại đây vẫn thấy "Chưa bật" (issue #92).
        OverlayAccess.invalidate()
        handler.removeCallbacks(refreshStatus)
        handler.post(refreshStatus)
    }

    override fun onPause() {
        handler.removeCallbacks(refreshStatus)
        super.onPause()
    }
}
