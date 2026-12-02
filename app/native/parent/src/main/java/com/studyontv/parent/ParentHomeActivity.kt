package com.studyontv.parent

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Trang chủ ứng dụng phụ huynh:
 * 1. Tự động quét và ghi nhớ TV cùng máy tính bảng đang chạy "Học Trước Xem Sau" trong nhà (hỗ trợ tự cập nhật khi IP thay đổi theo deviceId);
 * 2. Mở nhanh trang quản trị phụ huynh `/admin/` của bất kỳ thiết bị nào chỉ với một chạm;
 * 3. Vào nhanh trình hướng dẫn "Cài TV / Sửa quyền một chạm qua ADB không dây";
 * 4. Hỗ trợ nhập thủ công IP mạng LAN để dò thiết bị và sao chép địa chỉ quản trị trên máy tính.
 */
class ParentHomeActivity : Activity() {
    private val io = Executors.newSingleThreadExecutor()
    private val scanning = AtomicBoolean(false)

    private lateinit var p: ParentUi.Palette
    private lateinit var subtitleView: TextView
    private lateinit var scanStatusView: TextView
    private lateinit var scanBtn: TextView
    private lateinit var updateBannerSlot: LinearLayout
    private lateinit var deviceListContainer: LinearLayout

    private var devices: List<DeviceStore.SavedDevice> = emptyList()
    private var onlineIds: Set<String> = emptySet()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ParentDiag.init(this)
        p = ParentUi.palette(this)
        ParentUi.applySystemBars(this, p)
        devices = DeviceStore.load(this)
        setContentView(buildContentView())
        renderDevices()
        triggerLanScan(silent = false)
        checkAppUpdate()
    }

    override fun onResume() {
        super.onResume()
        devices = DeviceStore.load(this)
        updateNetworkSubtitle()
        renderDevices()
    }

    override fun onDestroy() {
        io.shutdownNow()
        super.onDestroy()
    }

    private fun buildContentView(): View {
        val scroll = ScrollView(this).apply {
            setBackgroundColor(p.bg)
            isFillViewport = true
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = ParentUi.dp(this@ParentHomeActivity, 16)
            setPadding(pad, ParentUi.dp(this@ParentHomeActivity, 18), pad, ParentUi.dp(this@ParentHomeActivity, 28))
        }
        scroll.addView(root)

        // Thanh tiêu đề trên cùng
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleCol.addView(TextView(this).apply {
            text = "Học Trước Xem Sau · Phụ Huynh"
            textSize = 22f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(p.textPrimary)
        })
        subtitleView = TextView(this).apply {
            textSize = 12f
            setTextColor(p.textMuted)
            setPadding(0, ParentUi.dp(this@ParentHomeActivity, 3), 0, 0)
        }
        titleCol.addView(subtitleView)
        header.addView(titleCol)
        header.addView(ParentUi.badge(this, "v${BuildConfig.VERSION_NAME}", p.accentSoft, p.accentText).apply {
            isClickable = true
            setOnClickListener { ParentDiag.showMenuDialog(this@ParentHomeActivity) }
        })
        root.addView(header)
        updateNetworkSubtitle()

        updateBannerSlot = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, ParentUi.dp(this@ParentHomeActivity, 12), 0, 0)
        }
        root.addView(updateBannerSlot)

        root.addView(ParentUi.spacer(this, 14))

        // Thanh thao tác nhanh trên cùng: Quét / Thêm IP / Cài không dây; danh sách thiết bị hiển thị ngay bên dưới ở màn hình đầu tiên
        val actionsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        scanBtn = ParentUi.secondaryButton(this, p, "Quét thiết bị") {
            triggerLanScan(silent = false)
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        actionsRow.addView(scanBtn)
        actionsRow.addView(ParentUi.spacer(this, heightDp = 1, widthDp = 8))
        actionsRow.addView(ParentUi.secondaryButton(this, p, "Thêm thiết bị") {
            showManualAddDialog()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        actionsRow.addView(ParentUi.spacer(this, heightDp = 1, widthDp = 8))
        actionsRow.addView(ParentUi.tintedButton(this, p.accentSoft, p.accentText, "Cài không dây") {
            openAdbWizard(prefillIp = null, fixOnly = false)
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        root.addView(actionsRow)

        // Tiêu đề danh sách thiết bị & trạng thái quét
        val listHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ParentUi.dp(this@ParentHomeActivity, 2), ParentUi.dp(this@ParentHomeActivity, 16), 0, ParentUi.dp(this@ParentHomeActivity, 8))
        }
        listHeader.addView(TextView(this).apply {
            text = "Thiết bị"
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(p.textPrimary)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        scanStatusView = TextView(this).apply {
            textSize = 12f
            setTextColor(p.textMuted)
        }
        listHeader.addView(scanStatusView)
        root.addView(listHeader)

        deviceListContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        root.addView(deviceListContainer)

        return scroll
    }

    private fun updateNetworkSubtitle() {
        val ips = LanNet.localPrivateIpv4Addresses()
        subtitleView.text = if (ips.isNotEmpty()) "Máy này ${ips.first()}" else "Chưa kết nối Wi-Fi"
    }

    private fun checkAppUpdate() {
        ParentUpdater.check(this, forceRefresh = false) { info, _ ->
            if (info == null || ParentUpdater.isDismissed(this, info.version)) return@check
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                updateBannerSlot.removeAllViews()
                updateBannerSlot.addView(ParentUpdater.buildUpdateCard(this, p, info) {
                    updateBannerSlot.removeAllViews()
                    updateBannerSlot.visibility = View.GONE
                })
                updateBannerSlot.visibility = View.VISIBLE
            }
        }
    }

    private fun triggerLanScan(silent: Boolean) {
        if (!scanning.compareAndSet(false, true)) return
        runOnUiThread {
            scanBtn.text = "Đang quét…"
            scanBtn.isEnabled = false
            scanStatusView.text = "Đang quét…"
        }
        io.execute {
            try {
                // 1. Dò tìm qua broadcast UDP
                val udpFound = LanNet.discoverStudyOnTvDevices(timeoutMs = 1200L)
                val foundMap = LinkedHashMap<String, LanNet.DiscoveredDevice>()
                for (d in udpFound) foundMap[d.id] = d

                // 2. Thăm dò HTTP/HTTPS /api/hello một lần với các thiết bị đã lưu nhưng không phản hồi UDP (tương thích thiết bị khác AP hoặc thiết bị từ xa/tên miền thêm thủ công)
                val savedSnapshot = DeviceStore.load(this)
                for (saved in savedSnapshot) {
                    if (saved.id in foundMap) continue
                    val probed = LanNet.probeHello(saved.ip, saved.port, timeoutMs = 1500, scheme = saved.scheme)
                    if (probed != null) foundMap[probed.id] = probed
                }

                val merged = if (foundMap.isNotEmpty()) {
                    DeviceStore.recordDiscovered(this, foundMap.values.toList())
                } else {
                    savedSnapshot
                }
                val liveIds = foundMap.keys.toSet()
                ParentDiag.info("LanScan", "udp=${udpFound.size} live=${liveIds.size} saved=${savedSnapshot.size}")

                runOnUiThread {
                    devices = merged
                    onlineIds = liveIds
                    scanBtn.text = "Quét thiết bị"
                    scanBtn.isEnabled = true
                    scanStatusView.text = when {
                        liveIds.isNotEmpty() -> "Trực tuyến ${liveIds.size}"
                        merged.isNotEmpty() -> "Tổng ${merged.size}"
                        else -> ""
                    }
                    updateNetworkSubtitle()
                    renderDevices()
                    if (!silent && liveIds.isEmpty() && merged.isEmpty()) {
                        Toast.makeText(this, "Không tìm thấy thiết bị, bạn có thể thêm thủ công hoặc cài không dây", Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (e: Exception) {
                ParentDiag.warn("LanScan", "scan failed: ${e.javaClass.simpleName} ${e.message}")
                runOnUiThread {
                    scanBtn.text = "Quét thiết bị"
                    scanBtn.isEnabled = true
                    scanStatusView.text = "Quét bị gián đoạn"
                }
            } finally {
                scanning.set(false)
            }
        }
    }

    private fun renderDevices() {
        deviceListContainer.removeAllViews()
        if (devices.isEmpty()) {
            val emptyCard = ParentUi.card(this, p, paddingDp = 16)
            emptyCard.addView(TextView(this).apply {
                text = "Chưa có thiết bị"
                textSize = 15f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(p.textPrimary)
            })
            emptyCard.addView(TextView(this).apply {
                text = "Mở «Học Trước Xem Sau» trên thiết bị rồi nhấn «Quét thiết bị»"
                textSize = 13f
                setTextColor(p.textMuted)
                setPadding(0, ParentUi.dp(this@ParentHomeActivity, 6), 0, ParentUi.dp(this@ParentHomeActivity, 12))
            })
            emptyCard.addView(ParentUi.primaryButton(this, p, "Cài không dây / Sửa quyền") {
                openAdbWizard(prefillIp = null, fixOnly = false)
            })
            deviceListContainer.addView(emptyCard)
            return
        }

        for ((idx, dev) in devices.withIndex()) {
            if (idx > 0) deviceListContainer.addView(ParentUi.spacer(this, 10))
            deviceListContainer.addView(buildDeviceCard(dev))
        }
    }

    private fun buildDeviceCard(dev: DeviceStore.SavedDevice): View {
        val isOnline = dev.id in onlineIds
        val hasSession = DeviceStore.hasSessionToken(this, dev.id)
        val card = ParentUi.card(this, p, paddingDp = 15)

        // Dòng đầu tiên: tên + huy hiệu trạng thái + menu
        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleWrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val nameLine = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val prefix = if (dev.pinned) "★ " else ""
        val typeIcon = if (dev.isTv) "📺 " else "📱 "
        nameLine.addView(TextView(this).apply {
            text = "$prefix$typeIcon${dev.name}"
            textSize = 16f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(p.textPrimary)
        })
        nameLine.addView(ParentUi.spacer(this, 1, 8))
        nameLine.addView(
            ParentUi.badge(
                this,
                if (isOnline) "Trực tuyến" else "Ngoại tuyến",
                if (isOnline) p.greenSoft else p.surfaceAlt,
                if (isOnline) p.green else p.textMuted
            )
        )
        if (hasSession) {
            nameLine.addView(ParentUi.spacer(this, 1, 6))
            nameLine.addView(ParentUi.badge(this, "Đã đăng nhập", p.accentSoft, p.accentText))
        }
        titleWrap.addView(nameLine)

        val metaParts = ArrayList<String>()
        metaParts.add(dev.host)
        if (dev.version.isNotBlank()) metaParts.add("v${dev.version}")
        if (dev.questions > 0) metaParts.add("${dev.questions} câu")
        titleWrap.addView(TextView(this).apply {
            text = metaParts.joinToString(" · ")
            textSize = 12.5f
            setTextColor(p.textMuted)
            setPadding(0, ParentUi.dp(this@ParentHomeActivity, 4), 0, 0)
        })
        topRow.addView(titleWrap)

        val moreBtn = TextView(this).apply {
            text = "⋯"
            textSize = 20f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(p.textMuted)
            val ph = ParentUi.dp(this@ParentHomeActivity, 10)
            val pv = ParentUi.dp(this@ParentHomeActivity, 4)
            setPadding(ph, pv, ph, pv)
            isClickable = true
            isFocusable = true
            setOnClickListener { v -> showDeviceMenu(v, dev) }
        }
        topRow.addView(moreBtn)
        card.addView(topRow)

        card.addView(ParentUi.spacer(this, 12))

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        btnRow.addView(ParentUi.primaryButton(this, p, "Vào quản trị") {
            openDeviceConsole(dev)
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f)
        })
        btnRow.addView(ParentUi.spacer(this, 1, 8))
        btnRow.addView(ParentUi.secondaryButton(this, p, "Sửa quyền") {
            openAdbWizard(prefillIp = dev.ip, fixOnly = true)
        })
        btnRow.addView(ParentUi.spacer(this, 1, 8))
        btnRow.addView(ParentUi.secondaryButton(this, p, "Sao chép URL") {
            ParentUi.copyToClipboard(this, "StudyOnTV Admin URL", dev.adminUrl, "Đã sao chép ${dev.adminUrl}")
        })
        card.addView(btnRow)

        return card
    }

    private fun showDeviceMenu(anchor: View, dev: DeviceStore.SavedDevice) {
        val menu = PopupMenu(this, anchor)
        menu.menu.add(0, 1, 0, if (dev.pinned) "Bỏ ghim" else "Ghim lên đầu")
        menu.menu.add(0, 2, 1, "Làm mới trạng thái")
        menu.menu.add(0, 3, 2, "Cài lại / Nâng cấp")
        if (DeviceStore.hasSessionToken(this, dev.id)) menu.menu.add(0, 5, 3, "Đăng xuất")
        menu.menu.add(0, 4, 4, "Xóa")
        menu.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> {
                    devices = DeviceStore.togglePin(this, dev.id)
                    renderDevices()
                }
                2 -> probeSingleHost(dev.baseUrl, openOnSuccess = false)
                3 -> openAdbWizard(prefillIp = dev.ip, fixOnly = false)
                5 -> {
                    DeviceStore.saveSessionToken(this, dev.id, "")
                    renderDevices()
                    Toast.makeText(this, "Đã đăng xuất", Toast.LENGTH_SHORT).show()
                }
                4 -> {
                    devices = DeviceStore.remove(this, dev.id)
                    renderDevices()
                }
            }
            true
        }
        menu.show()
    }

    private fun showManualAddDialog() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = ParentUi.dp(this@ParentHomeActivity, 20)
            setPadding(pad, ParentUi.dp(this@ParentHomeActivity, 10), pad, 0)
        }
        val input = EditText(this).apply {
            hint = if (BuildConfig.LOCAL_ONLY) "192.168.1.88" else "IP hoặc tên miền, VD: 192.168.1.88"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            isSingleLine = true
        }
        container.addView(input)

        AlertDialog.Builder(this)
            .setTitle("Thêm thiết bị")
            .setView(container)
            .setNegativeButton("Hủy", null)
            .setPositiveButton("Kết nối") { _, _ ->
                val raw = input.text?.toString().orEmpty().trim()
                val parsed = LanNet.parseManualHost(raw, LanNet.DEFAULT_HTTP_PORT)
                if (parsed == null) {
                    val tip = if (BuildConfig.LOCAL_ONLY) "Chỉ hỗ trợ IP mạng LAN" else "Vui lòng nhập IP hoặc tên miền hợp lệ"
                    Toast.makeText(this, tip, Toast.LENGTH_SHORT).show()
                } else {
                    probeSingleHost(parsed.baseUrl, openOnSuccess = true)
                }
            }
            .show()
    }

    private fun probeSingleHost(rawHost: String, openOnSuccess: Boolean) {
        val parsed = LanNet.parseManualHost(rawHost, LanNet.DEFAULT_HTTP_PORT) ?: return
        Toast.makeText(this, "Đang kết nối tới ${parsed.host}…", Toast.LENGTH_SHORT).show()
        io.execute {
            val found = LanNet.probeHelloTarget(parsed, timeoutMs = 4000)
            runOnUiThread {
                if (found != null) {
                    devices = DeviceStore.recordDiscovered(this, listOf(found))
                    onlineIds = onlineIds + found.id
                    renderDevices()
                    Toast.makeText(this, "Đã kết nối tới «${found.name}»", Toast.LENGTH_SHORT).show()
                    if (openOnSuccess) {
                        devices.firstOrNull { it.id == found.id }?.let { openDeviceConsole(it) }
                    }
                } else {
                    Toast.makeText(
                        this,
                        "Không thể kết nối tới ${parsed.host}, vui lòng xác nhận thiết bị đã mở «Học Trước Xem Sau»",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    private fun openDeviceConsole(dev: DeviceStore.SavedDevice) {
        startActivity(
            Intent(this, DeviceConsoleActivity::class.java)
                .putExtra(DeviceConsoleActivity.EXTRA_DEVICE_ID, dev.id)
                .putExtra(DeviceConsoleActivity.EXTRA_DEVICE_NAME, dev.name)
                .putExtra(DeviceConsoleActivity.EXTRA_IP, dev.ip)
                .putExtra(DeviceConsoleActivity.EXTRA_PORT, dev.port)
                .putExtra(DeviceConsoleActivity.EXTRA_SCHEME, dev.scheme)
        )
    }

    private fun openAdbWizard(prefillIp: String?, fixOnly: Boolean) {
        startActivity(
            Intent(this, AdbWizardActivity::class.java)
                .putExtra(AdbWizardActivity.EXTRA_PREFILL_IP, prefillIp.orEmpty())
                .putExtra(AdbWizardActivity.EXTRA_FIX_ONLY, fixOnly)
        )
    }
}
