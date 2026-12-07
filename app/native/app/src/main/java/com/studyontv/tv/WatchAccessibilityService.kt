package com.studyontv.tv

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.view.KeyEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent

class WatchAccessibilityService : AccessibilityService() {
    private var gate: GateOverlay? = null
    private val navigationKeys = NavigationKeyFilter { LearningNavigation.shouldBlockHome() }
    /** Trạng thái lọc phím hiện tại; chỉ bật khi cần chặn Home / phím Đa nhiệm (#162) */
    private var keyFilterOn = false
    private var keyFilterApplied = false
    private var lastWindowsCheckAt = 0L

    /**
     * Bật / tắt bộ lọc phím mức hệ thống.
     *
     * `FLAG_REQUEST_FILTER_KEY_EVENTS` là công tắc toàn cục cho mọi phím trên Android, không thể loại trừ phím âm lượng;
     * trên Hisense VIDAA chỉ cần bật cờ này là các phím (gồm cả phím âm lượng) sẽ đi qua luồng Trợ năng, khiến thanh âm lượng của hãng mất tác dụng và lùi về thẻ trắng AOSP (#162 / #209).
     * Vì vậy các máy thường chỉ bật khi trang học cần chặn phím Home, còn Hisense VIDAA giữ tắt hoàn toàn (chống thoát bằng lớp phủ thường trực và kéo lại ngay khi chuyển cửa sổ).
     */
    fun setKeyFilter(enabled: Boolean) {
        val effective = shouldRequestKeyFilter(enabled)
        if (keyFilterApplied && effective == keyFilterOn) return
        val info = try { serviceInfo } catch (_: Exception) { null } ?: return
        val flag = android.accessibilityservice.AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
        info.flags = if (effective) info.flags or flag else info.flags and flag.inv()
        try {
            setServiceInfo(info)
            keyFilterOn = effective
            keyFilterApplied = true
            Diag.info("A11y", if (effective) "Đã bật bộ lọc phím (trang học cần chặn phím Home / Đa nhiệm)" else "Đã tắt bộ lọc phím")
        } catch (e: Exception) {
            Diag.warn("A11y", "Chuyển bộ lọc phím thất bại ${e.javaClass.simpleName}: ${e.message.orEmpty().take(80)}")
        }
    }

    public override fun onKeyEvent(event: KeyEvent): Boolean {
        val consumed = navigationKeys.handle(event)
        if (consumed && event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_HOME -> blockedHomePresses++
                KeyEvent.KEYCODE_APP_SWITCH -> blockedAppSwitchPresses++
            }
            LearningNavigation.notifyBlocked(DeviceRuntime.appContext)
        }
        return consumed
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
            val now = android.os.SystemClock.elapsedRealtime()
            if (!DeviceBridge.isTv(this) && Foreground.learningActivity() != null && now - lastWindowsCheckAt >= 350L) {
                lastWindowsCheckAt = now
                GateService.onForegroundChanged(this, null)
            }
            return
        }
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val pkg = event.packageName?.toString()
            if (pkg != null && Foreground.isInputMethod(this, pkg)) return
            if (pkg != null && pkg.contains("packageinstaller", ignoreCase = true)) {
                val cls = event.className?.toString().orEmpty()
                val eventTexts = event.text?.mapNotNull { it?.toString()?.takeIf { s -> s.isNotBlank() } }.orEmpty()
                val labels = selfLabels()
                val matched = isSelfUninstallPrompt(cls, eventTexts, labels) ||
                    checkUninstallWithNode(cls, eventTexts, labels, try { event.source } catch (_: Exception) { null }) ||
                    checkUninstallWithNode(cls, eventTexts, labels, try { rootInActiveWindow } catch (_: Exception) { null })
                if (matched && SystemSettingsGuard.onPotentialTamper(this)) {
                    performGlobalAction(GLOBAL_ACTION_BACK)
                    return
                }
            }
            val rawCls = event.className?.toString()
            if (shouldIgnoreOverlayWindow(pkg, rawCls, SystemSettingsGuard.isVendorSecurityCenter(pkg))) return
            // Lớp phủ anchor / countdown / gate không đại diện cho Activity của ứng dụng đang ở tiền cảnh (#96).
            val ownOverlay = pkg == packageName && !Foreground.hasResumedActivity()
            if (!ownOverlay && (!GateService.hasGate() || pkg != packageName)) {
                val cls = rawCls?.takeIf { it.isNotBlank() }
                Foreground.update(pkg, cls)
                SystemSettingsGuard.onExternalWindowChanged(this, pkg)
            }
            // Dịch vụ Trợ năng được hệ thống giữ chạy thường trực nên kiêm luôn watchdog: nếu dịch vụ quản lý bị hệ thống dọn, kéo lại ngay ở lần chuyển ứng dụng tiếp theo
            if (!GateService.running) GateService.ensureRunning(this, "accessibility")
            if (!ownOverlay) GateService.onForegroundChanged(this, pkg)
        }
    }
    override fun onInterrupt() = Unit

    /**
     * Khi bị ngắt kết nối (người dùng/hệ thống tắt Trợ năng, hoặc dịch vụ tự lỗi bị hệ thống gỡ) sẽ đi qua đây trước,
     * để lại một bản ghi để trường hợp #120 "Trợ năng tự tắt" phân biệt được là bị unbind hay tiến trình bị kill (tiến trình bị kill sẽ không đi qua callback nào).
     */
    override fun onUnbind(intent: android.content.Intent?): Boolean {
        navigationKeys.reset()
        Diag.warn("A11y", "service unbound action=${intent?.action}")
        return super.onUnbind(intent)
    }
    override fun onServiceConnected() {
        instance = this
        connected = true
        Diag.info("A11y", "service connected")
        val overlayType = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.LOLLIPOP_MR1)
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_SYSTEM_ALERT
        gate = GateOverlay(this, overlayType) {
            performGlobalAction(GLOBAL_ACTION_HOME)
        }
        GateService.ensureRunning(this, "accessibility")
        // Khi kết nối đặt lại theo trạng thái hiện tại một lần: bộ lọc phím cố định trong XML trước khi nâng cấp cần được xóa ở đây (#162)
        keyFilterApplied = false
        setKeyFilter(LearningNavigation.shouldBlockHome())
    }
    override fun onDestroy() {
        navigationKeys.reset()
        Diag.info("A11y", "service destroyed connected=$connected")
        gate?.destroy(); gate = null
        instance = null
        connected = false
        Foreground.clearExternal()
        super.onDestroy()
    }

    private var cachedSelfLabels: Set<String>? = null

    private fun selfLabels(): Set<String> {
        cachedSelfLabels?.let { return it }
        val appLabel = try { applicationInfo.loadLabel(packageManager)?.toString()?.trim() } catch (_: Exception) { null }
        val labels = buildSet {
            addAll(DEFAULT_SELF_LABELS)
            if (!appLabel.isNullOrEmpty()) add(appLabel)
        }
        cachedSelfLabels = labels
        return labels
    }

    private fun checkUninstallWithNode(
        cls: String,
        baseTexts: List<String>,
        labels: Set<String>,
        root: android.view.accessibility.AccessibilityNodeInfo?
    ): Boolean {
        if (root == null) return false
        val merged = ArrayList<String>(baseTexts.size + 16)
        merged.addAll(baseTexts)
        collectNodeTexts(root, merged)
        return isSelfUninstallPrompt(cls, merged, labels)
    }

    /** Duyệt BFS có giới hạn để thu thập văn bản và contentDescription của node cửa sổ, tránh cây quá sâu làm nghẽn callback và tương thích việc recycle node trên API < 34 */
    @Suppress("DEPRECATION")
    private fun collectNodeTexts(
        root: android.view.accessibility.AccessibilityNodeInfo,
        out: MutableList<String>,
        maxNodes: Int = 32,
        maxDepth: Int = 6
    ) {
        val queue = ArrayDeque<Pair<android.view.accessibility.AccessibilityNodeInfo, Int>>()
        queue.addLast(root to 0)
        var visited = 0
        while (queue.isNotEmpty() && visited < maxNodes) {
            val (node, depth) = queue.removeFirst()
            visited++
            try {
                node.text?.toString()?.takeIf { it.isNotBlank() }?.let { out.add(it) }
                node.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let { out.add(it) }
                if (depth < maxDepth && visited < maxNodes) {
                    val count = try { node.childCount } catch (_: Exception) { 0 }
                    for (i in 0 until count) {
                        if (visited + queue.size >= maxNodes) break
                        val child = try { node.getChild(i) } catch (_: Exception) { null } ?: continue
                        queue.addLast(child to (depth + 1))
                    }
                }
            } finally {
                if (android.os.Build.VERSION.SDK_INT < 34) {
                    try { node.recycle() } catch (_: Exception) { }
                }
            }
        }
        while (queue.isNotEmpty()) {
            val (node, _) = queue.removeFirst()
            if (android.os.Build.VERSION.SDK_INT < 34) {
                try { node.recycle() } catch (_: Exception) { }
            }
        }
    }

    internal data class WindowSnapshot(
        val pkg: String?,
        val windowType: Int,
        val layer: Int,
        val inPictureInPicture: Boolean,
        val width: Int,
        val height: Int
    )

    companion object {
        private val DEFAULT_SELF_LABELS = setOf("Học Trước Xem Sau", "StudyOnTV")

        /**
         * Lọc cửa sổ nổi / toast không phải ứng dụng tiền cảnh (ST-001 / GitHub #187):
         * - Cửa sổ Toast / PopupWindow / bộ gõ IME không đại diện cho chuyển đổi ứng dụng tiền cảnh;
         * - Trung tâm bảo mật của các hãng nội địa (như com.miui.securitycenter) hay bật thanh nhắc quyền riêng tư,
         *   banner clipboard, tăng tốc trò chơi không phải Activity phía trên ứng dụng bình thường; nếu không chặn sẽ làm bẩn tiền cảnh và kích hoạt vòng lặp khóa reason=settings;
         *   khi thực sự vào trung tâm bảo mật / quản lý ứng dụng / cài đặt quyền thì className chứa Activity hoặc Dialog.
         */
        internal fun shouldIgnoreOverlayWindow(
            pkg: String?,
            className: String?,
            isVendorSecurityCenter: Boolean
        ): Boolean {
            if (pkg.isNullOrEmpty()) return true
            val cls = className.orEmpty()
            if (Foreground.isTransientClassName(cls)) return true
            if (cls.startsWith("android.inputmethodservice.") ||
                cls.endsWith("Toast", ignoreCase = true) ||
                cls.contains("PopupWindow", ignoreCase = true) ||
                cls.contains("PopupDecorView", ignoreCase = true)
            ) {
                return true
            }
            if (isVendorSecurityCenter) {
                if (cls.isBlank()) return true
                if (cls.startsWith("android.widget.") || cls.startsWith("android.view.")) return true
                val isRealPage = cls.contains("Activity", ignoreCase = true) ||
                    cls.contains("Dialog", ignoreCase = true)
                if (!isRealPage) return true
            }
            return false
        }

        /**
         * Kiểm tra cửa sổ packageinstaller có đang gỡ cài đặt ứng dụng này hay không (ST-106):
         * Tương thích đồng thời thông báo gỡ cài đặt tiếng Việt/Trung/Anh, tên lớp AlertDialog chung và tên ứng dụng đã bản địa hóa.
         */
        internal fun isSelfUninstallPrompt(
            className: String,
            texts: Collection<String>,
            selfLabels: Set<String> = DEFAULT_SELF_LABELS
        ): Boolean {
            val effectiveLabels = buildSet {
                addAll(DEFAULT_SELF_LABELS)
                selfLabels.forEach { if (it.isNotBlank()) add(it.trim()) }
            }
            val mentionsSelf = texts.any { t ->
                effectiveLabels.any { label -> t.contains(label, ignoreCase = true) }
            }
            if (!mentionsSelf) return false
            return className.contains("Uninstall", ignoreCase = true) ||
                className.contains("Delete", ignoreCase = true) ||
                texts.any {
                    it.contains("gỡ cài đặt", ignoreCase = true) ||
                        it.contains("xóa ứng dụng", ignoreCase = true) ||
                        it.contains("\u5378\u8f7d") ||
                        it.contains("uninstall", ignoreCase = true)
                }
        }
        @Volatile var blockedHomePresses = 0L
            private set
        @Volatile var blockedAppSwitchPresses = 0L
            private set
        @Volatile private var instance: WatchAccessibilityService? = null
        @Volatile var connected = false
            private set
        fun enabled(context: Context): Boolean = try {
            val manager = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as android.view.accessibility.AccessibilityManager
            manager.getEnabledAccessibilityServiceList(android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                .any { it.resolveInfo.serviceInfo.packageName == context.packageName }
        } catch (_: Exception) { false }
        fun hasGate(): Boolean = instance?.gate?.isShowing == true
        fun presentedGate(now: Long = android.os.SystemClock.elapsedRealtime()): Boolean = instance?.gate?.presenting(now) == true
        fun lastGateError(): String = instance?.gate?.let { g ->
            g.lastError.ifEmpty { "accessibility gate attached but not visible kind=${g.lastErrorKind}" }
        } ?: ""
        fun showNavigationBlocked(): Boolean = instance?.gate?.showNavigationBlocked() == true
        /** Chỉ yêu cầu lọc phím khi cần chặn Home / Đa nhiệm và không phải Hisense VIDAA (#162 / #209), được GateService đồng bộ mỗi tick */
        fun setHomeFilter(enabled: Boolean) { instance?.setKeyFilter(enabled) }
        internal fun isHisenseVendor(
            manufacturer: String = android.os.Build.MANUFACTURER.orEmpty(),
            brand: String = android.os.Build.BRAND.orEmpty(),
            model: String = android.os.Build.MODEL.orEmpty()
        ): Boolean {
            val combined = "$manufacturer $brand $model".lowercase(java.util.Locale.US)
            return "hisense" in combined || "vidaa" in combined || "vidda" in combined || "jamdeo" in combined
        }
        internal fun shouldRequestKeyFilter(
            shouldBlockHome: Boolean,
            manufacturer: String = android.os.Build.MANUFACTURER.orEmpty(),
            brand: String = android.os.Build.BRAND.orEmpty(),
            model: String = android.os.Build.MODEL.orEmpty()
        ): Boolean = shouldBlockHome && !isHisenseVendor(manufacturer, brand, model)
        fun keyFilterRequested(): Boolean = connected && ((instance?.serviceInfo?.flags ?: 0) and
            android.accessibilityservice.AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS) != 0
        fun showGate(reason: String): Boolean = instance?.gate?.show(reason) == true
        fun hideGate() { instance?.gate?.hide() }
        fun suspendGate() { instance?.gate?.suspend() }
        internal const val WINDOW_TYPE_APPLICATION = 1

        /**
         * Nhận diện cửa sổ PiP hoặc cửa sổ nổi tự do của bên thứ ba đang nổi phía trên [anchorPackage] (trang học hoặc màn hình chính):
         * - Chỉ khớp cửa sổ TYPE_APPLICATION kích thước > 0 của ứng dụng ngoài;
         * - Phải đang ở chế độ PiP hoặc có tầng hiển thị (layer) lớn hơn hẳn cửa sổ mốc;
         * - Loại trừ cửa sổ hệ thống tạm thời, bàn phím IME, trung tâm bảo mật, màn hình chính và whitelist.
         */
        internal fun findFloatingExternalPackage(
            windows: List<WindowSnapshot>,
            anchorPackage: String,
            selfPackage: String,
            isExcluded: (String) -> Boolean
        ): String? {
            val anchorLayer = windows
                .filter { it.windowType == WINDOW_TYPE_APPLICATION && it.pkg == anchorPackage && it.width > 0 && it.height > 0 }
                .maxOfOrNull { it.layer }
            return windows
                .filter { win ->
                    val pkg = win.pkg
                    win.windowType == WINDOW_TYPE_APPLICATION &&
                        win.width > 0 && win.height > 0 &&
                        !pkg.isNullOrEmpty() &&
                        pkg != selfPackage &&
                        pkg != anchorPackage &&
                        !isExcluded(pkg) &&
                        (win.inPictureInPicture || (anchorLayer != null && win.layer > anchorLayer))
                }
                .maxByOrNull { it.layer }
                ?.pkg
        }

        /** Đọc danh sách cửa sổ hiển thị cùng màn hình, kiểm tra có cửa sổ nổi / PiP bên thứ ba chưa được miễn trừ hay không */
        @Suppress("DEPRECATION")
        fun floatingExternalPackage(
            context: Context,
            anchorPackage: String,
            isExcluded: (String) -> Boolean
        ): String? {
            val svc = instance ?: return null
            if (!connected) return null
            val rawWindows = try { svc.windows } catch (_: Exception) { null } ?: return null
            val snapshots = ArrayList<WindowSnapshot>(rawWindows.size)
            val rect = android.graphics.Rect()
            for (win in rawWindows) {
                try {
                    val type = win.type
                    win.getBoundsInScreen(rect)
                    val w = rect.width()
                    val h = rect.height()
                    if (type != WINDOW_TYPE_APPLICATION || w <= 0 || h <= 0) continue
                    val root = try { win.root } catch (_: Exception) { null }
                    val pkg = try {
                        root?.packageName?.toString()
                    } finally {
                        if (root != null && android.os.Build.VERSION.SDK_INT < 34) {
                            try { root.recycle() } catch (_: Exception) { }
                        }
                    }
                    val inPip = if (android.os.Build.VERSION.SDK_INT >= 26) {
                        try { win.isInPictureInPictureMode } catch (_: Exception) { false }
                    } else false
                    snapshots.add(WindowSnapshot(pkg, type, win.layer, inPip, w, h))
                } catch (_: Exception) {
                } finally {
                    if (android.os.Build.VERSION.SDK_INT < 34) {
                        try { win.recycle() } catch (_: Exception) { }
                    }
                }
            }
            return findFloatingExternalPackage(snapshots, anchorPackage, context.packageName, isExcluded)
        }

        /**
         * Kiểm tra cửa sổ đọc được từ rootInActiveWindow có thể dùng làm ứng dụng tiền cảnh không (ST-109):
         * - Loại trừ chính ứng dụng này, cửa sổ tạm thời, bộ gõ IME và cửa sổ nổi hệ thống không phải TYPE_APPLICATION;
         * - Trung tâm bảo mật của các hãng nội địa bắt buộc phải là TYPE_APPLICATION rõ ràng, tránh banner riêng tư / lớp nổi bảo mật lọt qua làm sai lệch tiền cảnh.
         */
        internal fun isAcceptableActiveWindow(
            pkg: String?,
            selfPackage: String,
            isTransient: Boolean,
            isInputMethod: Boolean,
            isVendorSecurityCenter: Boolean,
            windowType: Int?
        ): Boolean {
            if (pkg.isNullOrEmpty() || pkg == selfPackage || isTransient || isInputMethod) return false
            if (windowType != null && windowType != WINDOW_TYPE_APPLICATION) return false
            if (isVendorSecurityCenter && windowType != WINDOW_TYPE_APPLICATION) return false
            return true
        }

        /** Đọc trực tiếp tên gói của cửa sổ đang hoạt động hiện tại: dùng để gia hạn khi ở một ứng dụng quá 30 phút không có sự kiện chuyển cửa sổ, tránh ứng dụng trong whitelist bị rơi về pkg=null */
        @Suppress("DEPRECATION")
        fun activeWindowPackage(context: Context): String? {
            val svc = instance ?: return null
            val root = try { svc.rootInActiveWindow } catch (_: Exception) { null } ?: return null
            var pkg: String? = null
            var windowType: Int? = null
            try {
                pkg = root.packageName?.toString()
                windowType = try {
                    val win = root.window
                    if (win != null) {
                        val type = win.type
                        if (android.os.Build.VERSION.SDK_INT < 34) {
                            try { win.recycle() } catch (_: Exception) { }
                        }
                        type
                    } else null
                } catch (_: Exception) { null }
            } finally {
                if (android.os.Build.VERSION.SDK_INT < 34) {
                    try { root.recycle() } catch (_: Exception) { }
                }
            }
            if (!isAcceptableActiveWindow(
                    pkg = pkg,
                    selfPackage = context.packageName,
                    isTransient = Foreground.isTransient(pkg),
                    isInputMethod = Foreground.isInputMethod(context, pkg),
                    isVendorSecurityCenter = SystemSettingsGuard.isVendorSecurityCenter(pkg),
                    windowType = windowType
                )
            ) return null
            return pkg
        }
    }
}
