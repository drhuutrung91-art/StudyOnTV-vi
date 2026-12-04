package com.studyontv.tv

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Build
import android.os.SystemClock

object Foreground {
    /** Bộ nhớ đệm quá thời gian này sẽ không tin dùng trực tiếp nữa: sự kiện trợ năng có thể đã dừng từ lâu, gói trong bộ đệm đã không còn ở foreground (#93) */
    const val STALE_MS = 30 * 60 * 1000L

    @Volatile var lastPackage: String? = null
        private set
    @Volatile private var lastPackageAt = 0L
    @Volatile private var lastClass: String? = null
    @Volatile private var lastRealClass: String? = null
    /** Ứng dụng foreground "thực sự" gần nhất (lọc bỏ cửa sổ tạm của hệ thống), dùng dự phòng khi giao diện hệ thống chiếm foreground */
    @Volatile private var lastRealPackage: String? = null
    @Volatile private var lastRealAt = 0L

    /**
     * Tên gói của chính ứng dụng này. Mọi "phán đoán foreground" đều không được coi "chính mình" là ứng dụng trẻ đang dùng:
     * một khi trả về tên gói của chính mình, exempt() trong GateService sẽ luôn đúng => không đếm giờ và không bật trang chặn (issue #93).
     */
    @Volatile private var selfPackage: String? = null

    private var ownActivity: java.lang.ref.WeakReference<android.app.Activity>? = null

    /**
     * Các gói này sẽ chiếm foreground dưới dạng TYPE_WINDOW_STATE_CHANGED (thanh âm lượng, bảng thông báo, hộp thoại cấp quyền, thanh kéo xuống...),
     * nhưng chúng không phải "ứng dụng trẻ đang dùng". Một khi coi chúng là foreground thì sẽ ngừng đếm giờ do được miễn trừ,
     * mãi đến lần chuyển ứng dụng thực sự tiếp theo mới khôi phục (issue #69: trên Xiaomi TV bị nhận thành com.android.systemui nên thời lượng không trừ nữa).
     */
    private val transientPackages = setOf(
        "com.android.systemui", "android", "com.android.permissioncontroller",
        "com.google.android.permissioncontroller", "com.android.packageinstaller",
        "com.google.android.packageinstaller"
    )
    fun isTransient(pkg: String?): Boolean = pkg != null && transientPackages.contains(pkg)

    /**
     * Khi hãng đưa cửa sổ nổi tạm thời như thanh âm lượng / thanh độ sáng vào gói cài đặt hoặc dịch vụ riêng (như TCL `com.tcl.settings.module_volume.VolumeDialogNew` #208,
     * Hisense `com.jamdeo.tv.volume.VolumePanel$1`), không được coi là chuyển foreground, nếu không sẽ kích hoạt nhầm miễn trừ trang cài đặt làm dừng đếm giờ hoặc ghi đè mất ứng dụng video gốc.
     * Chỉ khớp các gốc từ cửa sổ nổi rõ ràng trong tên lớp đơn giản, tránh ảnh hưởng nhầm các trang cài đặt thật như `SoundSettingsActivity`.
     */
    internal fun isTransientClassName(className: String?): Boolean {
        if (className.isNullOrBlank()) return false
        val simple = className.substringAfterLast('.').substringBefore('$').lowercase(java.util.Locale.US)
        return simple.contains("volumedialog") ||
            simple.contains("volumepanel") ||
            simple.contains("volumepopup") ||
            simple.contains("volumebar") ||
            simple.contains("volumeoverlay") ||
            simple.contains("volumetoast") ||
            simple.contains("volumeui") ||
            simple.contains("brightnessdialog") ||
            simple.contains("brightnesspanel") ||
            simple.contains("brightnessbar") ||
            simple.contains("brightnesspopup")
    }

    fun isTransientWindow(pkg: String?, className: String?): Boolean =
        isTransient(pkg) || isTransientClassName(className)

    /**
     * #173 / #208: Chiến lược kéo dài có tính bám dính của UsageStats.
     * - Chưa quá STALE_MS thì tin dùng trực tiếp;
     * - Quá STALE_MS và chưa nhận sự kiện lùi về nền thì chỉ gia hạn cho ứng dụng trong danh sách trắng của phụ huynh hoặc "ứng dụng không phải cài đặt hệ thống nhưng vẫn đang phát media",
     *   tránh việc cài đặt hệ thống / popup dịch vụ hãng mượn trạng thái phát của video nền để khóa chết bộ đếm giờ vô hạn.
     */
    internal fun shouldKeepStickyUsage(
        isFresh: Boolean,
        paused: Boolean,
        playbackActive: Boolean,
        whitelisted: Boolean,
        isSettingsPkg: Boolean
    ): Boolean {
        if (isFresh) return true
        if (paused) return false
        if (whitelisted) return true
        return playbackActive && !isSettingsPkg
    }

    @Volatile private var cachedImePackages: Set<String> = emptySet()
    @Volatile private var cachedImeAt = 0L

    internal fun isInputMethodName(pkg: String?): Boolean {
        if (pkg.isNullOrEmpty()) return false
        val lower = pkg.lowercase(java.util.Locale.US)
        return lower.contains("inputmethod") || lower.contains("keyboard") || lower.contains("secime") || lower.contains("input_")
    }

    /** Nhận diện bộ gõ đã bật của hệ thống và bàn phím bảo mật phổ biến của hãng (như com.huawei.secime, com.baidu.input_huawei), tránh kích hoạt chặn nhầm khi bật bàn phím nhập mật khẩu */
    fun isInputMethod(context: Context, pkg: String?): Boolean {
        if (pkg.isNullOrEmpty()) return false
        if (isInputMethodName(pkg)) return true
        val now = SystemClock.elapsedRealtime()
        if (cachedImeAt == 0L || now - cachedImeAt > 60_000L) {
            cachedImePackages = try {
                val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager
                imm?.enabledInputMethodList?.mapNotNull { it.packageName }?.toSet() ?: emptySet()
            } catch (_: Exception) { emptySet() }
            cachedImeAt = now
        }
        return cachedImePackages.contains(pkg)
    }

    fun resumeOwn(activity: android.app.Activity) {
        ownActivity = java.lang.ref.WeakReference(activity)
        selfPackage = activity.packageName
        update(activity.packageName, activity.javaClass.name)
    }
    fun pauseOwn(activity: android.app.Activity) {
        if (ownActivity?.get() === activity) ownActivity = null
        if (ownActivity?.get() == null && lastPackage == activity.packageName) lastPackage = null
    }
    fun update(pkg: String?, className: String? = null) {
        if (pkg.isNullOrEmpty()) return
        // Các cửa sổ nổi tạm thời như thanh âm lượng / popup độ sáng của hãng không đại diện cho chuyển đổi foreground, bỏ qua trực tiếp để giữ lại ứng dụng đang xem bên dưới (#208)
        if (isTransientClassName(className)) return
        lastPackage = pkg
        lastClass = className
        lastPackageAt = SystemClock.elapsedRealtime()
        // Sự kiện Activity / cửa sổ nổi của chính mình không được đưa vào "ứng dụng foreground thực sự gần nhất": nếu không sau khi mở khóa sẽ kéo chính mình về foreground,
        // đồng thời làm lastRealPackage mãi mãi là chính mình (#93 / #96).
        if (!isTransient(pkg) && pkg != selfPackage) {
            lastRealPackage = pkg
            lastRealClass = className
            lastRealAt = SystemClock.elapsedRealtime()
        }
    }
    fun clearExternal() {
        lastPackage = null; lastClass = null; lastRealPackage = null; lastRealClass = null
        lastPackageAt = 0L; lastRealAt = 0L
        usageLatest = null; usageLatestClass = null; usageQueriedAt = 0L; usageLatestAt = 0L
    }

    /** Chỉ dùng cho kiểm thử hồi quy instrumentation: đẩy lùi mốc thời gian đệm về trước để xác minh "khi quá cũ sẽ không còn tin dùng giá trị cũ" */
    fun backdateCaches(millis: Long) {
        lastPackageAt -= millis
        lastRealAt -= millis
        usageLatestAt -= millis
    }

    /** Bộ nhớ đệm có phải là "gần đây" không (0 nghĩa là chưa từng ghi) */
    private fun fresh(at: Long): Boolean = at > 0 && SystemClock.elapsedRealtime() - at <= STALE_MS

    /** Trả về theo cặp tên lớp và tên gói, tránh dùng Activity của ứng dụng trước để phán đoán màn hình chính hiện tại. */
    fun currentClass(pkg: String): String? {
        ownActivity?.get()?.takeIf { it.packageName == pkg }?.let { return it.javaClass.name }
        if (lastPackage == pkg && lastClass != null) return lastClass
        if (usageLatest == pkg && usageLatestClass != null) return usageLatestClass
        return if (lastRealPackage == pkg) lastRealClass else null
    }

    /** Ứng dụng foreground thực sự gần nhất (không gồm cửa sổ tạm hệ thống), dùng cho "quay lại màn hình cũ sau khi mở khóa" */
    fun lastReal(): String? = lastRealPackage?.takeUnless { it == selfPackage || (it == lastPackage && isTransient(it)) }
    fun hasResumedActivity(): Boolean {
        val activity = ownActivity?.get() ?: return false
        if (Build.VERSION.SDK_INT >= 24 && activity.isInMultiWindowMode) return false
        return true
    }
    fun resumedActivity(): android.app.Activity? = ownActivity?.get()
    fun learningActivity(): android.app.Activity? = ownActivity?.get()?.takeIf { it is MainActivity }

    private val launcherPackages = setOf(
        "com.android.tv.launcher", "com.google.android.tvlauncher", "com.google.android.apps.tv.launcherx",
        "com.android.launcher", "com.android.launcher3", "com.tcl.launcher", "com.tcl.tv.launcher", "com.mitv.tvhome",
        "com.hisense.tv.launcher", "com.google.android.apps.nexuslauncher", "com.miui.home",
        "com.sec.android.app.launcher", "com.huawei.android.launcher", "com.oppo.launcher", "com.vivo.launcher",
        // Các launcher TV phổ biến khác, tránh việc phán đoán "gói launcher đang phát" kích hoạt nhầm trên màn hình chính thật
        "com.skyworth.launcher", "com.coocaa.launcher", "com.changhong.launcher", "com.philips.launcher",
        "com.sony.dtv.launcher", "com.mediatek.launcher", "com.amlogic.launcher", "com.dangbei.launcher",
        "com.hisense.vidaa.launcher", "com.tcl.tv.launcherx", "com.ktc.launcher", "com.haier.launcher"
    )
    fun isLauncher(pkg: String?): Boolean = pkg != null && launcherPackages.contains(pkg)

    /**
     * Ứng dụng ngoài đang thực sự ở foreground hiện tại; trả về null nếu không nhận diện được / chỉ có chính mình ở foreground.
     *
     * Bên gọi (GateService / DeviceBridge) vốn đã có nhánh `pkg == null`, nên "thà trả về null
     * còn hơn trả về giá trị không đáng tin" là an toàn: trả về tên gói của chính mình sẽ làm exempt() luôn đúng, khiến cả đếm giờ lẫn chặn đều mất tác dụng
     * (issue #93 Sony 20/21), còn trả về tên gói cũ sẽ khiến phán đoán kẹt ở ứng dụng đã thoát từ lâu.
     */
    @Suppress("DEPRECATION")
    fun current(context: Context, watchWhitelist: Set<String>? = null): String? {
        val self = context.packageName
        // Lần đầu lấy được Context thì ghi bổ sung tên gói của chính mình: update() dùng nó để chặn "chính mình" bên ngoài lastRealPackage
        if (selfPackage == null) selfPackage = self
        // Activity của chính ứng dụng ở foreground (trang học tập / cài đặt phụ huynh / trang hướng dẫn): không phải "ứng dụng ngoài".
        // Bên gọi dùng hasResumedActivity() để phân biệt "trẻ đang ở trang học tập của chúng ta".
        ownActivity?.get()?.let {
            if (Build.VERSION.SDK_INT < 24 || !it.isInMultiWindowMode) return null
        }
        if (WatchAccessibilityService.connected) {
            val cached = lastPackage
            // Nếu trong bộ đệm là cửa sổ tạm hệ thống / chính mình / đã lâu không cập nhật thì không tin dùng, dùng cửa sổ thời gian thực và UsageStats xác nhận lại trước,
            // rồi mới lùi về "ứng dụng foreground thực sự" gần nhất. Nếu không trên Xiaomi TV sẽ bị kẹt ở com.android.systemui
            // và luôn bị phán đoán là giao diện hệ thống khiến ngừng đếm giờ (issue #69), hoặc kẹt mãi trên tên gói cũ (#93).
            if (cached != null && cached != self && !isTransient(cached) && !isInputMethod(context, cached) && fresh(lastPackageAt)) return cached
            WatchAccessibilityService.activeWindowPackage(context)?.let { live ->
                update(live, if (live == lastPackage) lastClass else null)
                return live
            }
            if (hasUsageAccess(context)) usageFallback(context, watchWhitelist)?.takeUnless { it == self || isTransient(it) || isInputMethod(context, it) }?.let { return it }
            // Khi dự phòng không được trả về chính ứng dụng này: điều đó sẽ bị coi là "đang ở trang học tập của nhà mình" và ngừng trừ thời lượng.
            lastRealPackage?.takeIf { it != self && !isInputMethod(context, it) && fresh(lastRealAt) }?.let { return it }
            return null
        }
        if (!hasUsageAccess(context)) return lastRealPackage?.takeIf { it != self && !isInputMethod(context, it) && fresh(lastRealAt) }
        return usageFallback(context, watchWhitelist)?.takeUnless { it == self || isTransient(it) || isInputMethod(context, it) }
    }

    /**
     * Lớp dự phòng bằng thống kê sử dụng (UsageStats).
     *
     * `usageLatest` có tính bám dính (khi không có sự kiện mới vẫn giữ giá trị cũ), nên bắt buộc phải gắn kèm "đã thấy cách đây bao lâu":
     * quá [STALE_MS] sẽ không tin dùng nữa, tránh coi một ứng dụng đã thoát từ lâu là foreground hiện tại (#93).
     * Các sự kiện thuộc tên gói của chính mình sẽ bỏ qua trực tiếp (trừ khi Activity của chúng ta thực sự đang ở foreground).
     */
    private fun usageFallback(context: Context, watchWhitelist: Set<String>?): String? {
        return try {
            val manager = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val now = System.currentTimeMillis()
            // Trước đây mỗi giây đều truy vấn toàn bộ sự kiện trong 24 giờ qua, rất tốn CPU trên TV; nay chỉ truy vấn các sự kiện mới sau lần trước
            val from = if (usageQueriedAt <= 0 || now - usageQueriedAt > 3600000 || now < usageQueriedAt) now - 86400000 else usageQueriedAt - 2000
            val events = manager.queryEvents(from, now)
            val event = UsageEvents.Event()
            var latest: String? = null
            var latestClass: String? = null
            var latestAge = 0L
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val pkg = event.packageName ?: continue
                if (isTransientWindow(pkg, event.className) || isInputMethod(context, pkg) || pkg == context.packageName) continue
                if (event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND ||
                    (Build.VERSION.SDK_INT >= 29 && event.eventType == UsageEvents.Event.ACTIVITY_RESUMED)) {
                    latest = pkg
                    latestClass = event.className
                    latestAge = (now - event.timeStamp).coerceAtLeast(0)
                    usageLatestPaused = false
                } else if ((event.eventType == UsageEvents.Event.MOVE_TO_BACKGROUND ||
                        (Build.VERSION.SDK_INT >= 29 && event.eventType == UsageEvents.Event.ACTIVITY_PAUSED)) &&
                    pkg == (latest ?: usageLatest)) {
                    usageLatestPaused = true
                }
            }
            usageQueriedAt = now
            if (latest != null) {
                usageLatest = latest
                usageLatestClass = latestClass
                usageLatestAt = (SystemClock.elapsedRealtime() - latestAge).coerceAtLeast(1L)
            }
            val sticky = usageLatest
            // #173 / #208: khi dùng liên tục cùng một ứng dụng không đếm giờ quá 30 phút mà không chuyển app thì tiếp tục giữ nguyên;
            // nhưng lọc bỏ cửa sổ nổi tạm thời, và không để gói cài đặt hệ thống mượn trạng thái phát video nền để gia hạn vô hạn.
            val stickyWhitelisted = sticky != null && try {
                (watchWhitelist ?: WatchWhitelist.of(DeviceRuntime.store.config())).contains(sticky)
            } catch (_: Throwable) { false }
            val stickySettings = sticky != null && try {
                SystemSettingsGuard.isSettings(context, sticky)
            } catch (_: Throwable) { false }
            if (sticky != null && !isTransientWindow(sticky, usageLatestClass) && !isInputMethod(context, sticky) &&
                shouldKeepStickyUsage(
                    isFresh = fresh(usageLatestAt),
                    paused = usageLatestPaused,
                    playbackActive = Playback.hasActive(context),
                    whitelisted = stickyWhitelisted,
                    isSettingsPkg = stickySettings
                )) {
                return sticky
            }
            // Khi không có sự kiện khả dụng (ví dụ mới bật máy chưa có sự kiện mới), lùi về ứng dụng thực sự đã dùng gần nhất;
            // chỉ chấp nhận ứng dụng đã dùng trong STALE_MS để tránh coi app đã thoát từ lâu là foreground hiện tại (#93), đồng thời lọc bỏ bộ gõ tránh làm bẩn usageLatest (ST-104).
            val recent = try {
                val stats = manager.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, now - 86400000, now)
                    ?.mapNotNull { stat ->
                        val pkg = stat.packageName
                        if (pkg.isNullOrEmpty()) null else UsageCandidate(pkg, stat.lastTimeUsed)
                    }.orEmpty()
                pickRecentUsage(stats, now, context.packageName) { isInputMethod(context, it) }
            } catch (_: Exception) { null }
            if (recent == null) return null
            usageLatest = recent.packageName
            usageLatestClass = null
            // Khi mới khởi động lại, elapsedRealtime rất nhỏ, trừ đi age trước khi khởi động lại sẽ ra số âm khiến fresh(at) không bao giờ trúng bộ đệm
            usageLatestAt = (SystemClock.elapsedRealtime() - (now - recent.lastTimeUsed).coerceAtLeast(0)).coerceAtLeast(1L)
            return recent.packageName
        } catch (_: Exception) { null }
    }

    internal data class UsageCandidate(val packageName: String, val lastTimeUsed: Long)

    internal fun pickRecentUsage(
        candidates: Iterable<UsageCandidate>,
        now: Long,
        selfPackage: String,
        isInputMethodPkg: (String) -> Boolean
    ): UsageCandidate? = candidates
        .asSequence()
        .filter {
            it.lastTimeUsed > 0L &&
                now - it.lastTimeUsed <= STALE_MS &&
                it.packageName.isNotEmpty() &&
                it.packageName != selfPackage &&
                !isTransient(it.packageName) &&
                !isInputMethodPkg(it.packageName)
        }
        .maxByOrNull { it.lastTimeUsed }

    @Volatile private var usageQueriedAt = 0L
    @Volatile private var usageLatest: String? = null
    @Volatile private var usageLatestClass: String? = null
    /** Thời điểm `usageLatest` được xác nhận (elapsedRealtime) */
    @Volatile private var usageLatestAt = 0L
    @Volatile private var usageLatestPaused = false

    fun hasUsageAccess(context: Context): Boolean = try {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as android.app.AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= 29) appOps.unsafeCheckOpNoThrow(
            android.app.AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), context.packageName)
        else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(android.app.AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), context.packageName)
        }
        mode == android.app.AppOpsManager.MODE_ALLOWED
    } catch (_: Exception) { false }
}
