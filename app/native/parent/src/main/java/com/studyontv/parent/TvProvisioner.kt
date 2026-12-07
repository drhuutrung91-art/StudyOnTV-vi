package com.studyontv.parent

import java.io.File
import java.io.IOException
import java.util.Locale

/**
 * Bộ máy cài đặt một chạm & tự động cấu hình quyền qua ADB không dây.
 * Toàn bộ quy trình dùng lệnh lũy đẳng, không phá hủy dữ liệu:
 * - Danh sách Trợ năng được hợp nhất tập hợp với các dịch vụ có sẵn trên TV (tuyệt đối không ghi đè/làm hỏng TalkBack hay trợ lý giọng nói TV);
 * - Từng quyền được thực thi riêng lẻ và phản hồi từng mục (khi một số ROM hãng giới hạn quyền nào đó sẽ không làm gián đoạn các quyền quan trọng còn lại);
 * - Gói cài đặt đẩy lên sẽ bị ép dọn dẹp tại `/data/local/tmp/studyontv-install.apk` trong khối `finally`.
 */
object TvProvisioner {
    const val PKG_TV = "com.studyontv.tv"
    const val PKG_MOBILE = "com.studyontv.mobile"
    const val MAIN_ACTIVITY_CLASS = "com.studyontv.tv.MainActivity"
    const val A11Y_SERVICE_CLASS = "com.studyontv.tv.WatchAccessibilityService"
    const val REVIVAL_LISTENER_CLASS = "com.studyontv.tv.RevivalListener"
    const val UNINSTALL_GUARD_CLASS = "com.studyontv.tv.UninstallGuard"
    const val REMOTE_TMP_APK = "/data/local/tmp/studyontv-install.apk"

    enum class Mode {
        INSTALL_AND_CONFIGURE,
        FIX_PERMISSIONS_ONLY
    }

    enum class TargetFlavor(
        val label: String,
        val pkg: String,
        val manifestKey: String
    ) {
        TV("Bản TV / TV Box", PKG_TV, "tv"),
        MOBILE("Bản Điện thoại / Máy tính bảng", PKG_MOBILE, "mobile")
    }

    enum class StepState { RUNNING, OK, WARN, FAIL }

    data class StepUpdate(
        val id: String,
        val title: String,
        val state: StepState,
        val detail: String = ""
    )

    data class DeviceInfo(
        val brand: String,
        val model: String,
        val sdk: Int,
        val isTv: Boolean,
        val tvInstalled: Boolean,
        val mobileInstalled: Boolean
    ) {
        val displayName: String
            get() = listOf(brand, model).filter { it.isNotBlank() }.distinct().joinToString(" ").ifBlank { "Thiết bị Android" }
    }

    data class InstallParseResult(
        val success: Boolean,
        val code: String = "",
        val message: String = ""
    )

    data class ProvisionResult(
        val success: Boolean,
        val targetPackage: String,
        val deviceInfo: DeviceInfo?,
        val discoveredDevice: LanNet.DiscoveredDevice?,
        val okCount: Int,
        val warnCount: Int,
        val summary: String
    )

    interface Listener {
        fun onStep(update: StepUpdate)
        fun onWaitingForTvApproval(ip: String)
        fun onPushProgress(percent: Int)
    }

    private val SAFE_A11Y_REGEX = Regex("^[A-Za-z0-9._/$-]+$")

    /**
     * Hợp nhất `enabled_accessibility_services` theo cách không phá hủy:
     * - Làm sạch `null` / chuỗi rỗng / dấu hai chấm thừa;
     * - Giữ nguyên thứ tự toàn bộ dịch vụ hiện có;
     * - Hỗ trợ khử trùng lặp giữa tên rút gọn và tên đầy đủ (như `pkg/.WatchAccessibilityService` và `pkg/com.studyontv.tv.WatchAccessibilityService`).
     */
    internal fun mergeAccessibilityServices(existingRaw: String?, targetComponent: String): String {
        val cleanedTarget = targetComponent.trim()
        require(cleanedTarget.isNotEmpty() && cleanedTarget.matches(SAFE_A11Y_REGEX)) {
            "Tên thành phần trợ năng không hợp lệ: $targetComponent"
        }
        val targetShort = toShortComponent(cleanedTarget)
        val result = ArrayList<String>()
        val seenCanonical = LinkedHashSet<String>()

        val raw = existingRaw.orEmpty().trim()
        if (raw.isNotEmpty() && !raw.equals("null", ignoreCase = true)) {
            for (token in raw.split(':')) {
                val item = token.trim()
                if (item.isEmpty() || item.equals("null", ignoreCase = true)) continue
                if (!item.matches(SAFE_A11Y_REGEX)) continue
                if (seenCanonical.add(canonicalComponentKey(item))) result.add(item)
            }
        }
        if (canonicalComponentKey(cleanedTarget) !in seenCanonical &&
            canonicalComponentKey(targetShort) !in seenCanonical
        ) {
            result.add(cleanedTarget)
        }
        return result.joinToString(":")
    }

    private fun toShortComponent(component: String): String {
        val slash = component.indexOf('/')
        if (slash <= 0) return component
        val pkg = component.substring(0, slash)
        val cls = component.substring(slash + 1)
        return if (cls.startsWith("$pkg.")) "$pkg/${cls.removePrefix(pkg)}" else component
    }

    private fun canonicalComponentKey(component: String): String {
        val slash = component.indexOf('/')
        if (slash <= 0) return component
        val pkg = component.substring(0, slash)
        val cls = component.substring(slash + 1)
        val fullCls = if (cls.startsWith(".")) "$pkg$cls" else cls
        return "$pkg/$fullCls"
    }

    internal fun detectIsTv(characteristics: String, featuresOutput: String): Boolean {
        val charsLower = characteristics.lowercase(Locale.ROOT)
        if (charsLower.split(',').any { it.trim() == "tv" }) return true
        val featLower = featuresOutput.lowercase(Locale.ROOT)
        return featLower.contains("android.software.leanback") ||
            featLower.contains("android.hardware.type.television")
    }

    internal fun parseInstallOutput(rawOutput: String): InstallParseResult {
        val trimmed = rawOutput.trim()
        if (trimmed.lines().any { it.trim().equals("Success", ignoreCase = true) }) {
            return InstallParseResult(true, "SUCCESS", "Cài đặt thành công")
        }
        val code = Regex("Failure\\s*\\[([^\\]]+)\\]").find(trimmed)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        val msg = when {
            code.contains("INSTALL_FAILED_UPDATE_INCOMPATIBLE") || code.contains("INSTALL_PARSE_FAILED_INCONSISTENT_CERTIFICATES") ->
                "Chữ ký không khớp: vui lòng gỡ phiên bản cũ trên thiết bị trước rồi cài lại"
            code.contains("INSTALL_FAILED_INSUFFICIENT_STORAGE") ->
                "Không đủ dung lượng lưu trữ, vui lòng dọn bớt rồi thử lại"
            code.contains("INSTALL_FAILED_VERSION_DOWNGRADE") ->
                "Thiết bị đã cài phiên bản mới hơn, vui lòng chọn «Chỉ sửa quyền»"
            code.contains("INSTALL_FAILED_OLDER_SDK") ->
                "Phiên bản hệ thống quá thấp, không hỗ trợ cài đặt"
            code.contains("INSTALL_FAILED_USER_RESTRICTED") || trimmed.contains("SecurityException", ignoreCase = true) ->
                "Hệ thống đã chặn cài đặt, vui lòng bật «Cài đặt qua ADB» trong Tùy chọn nhà phát triển hoặc cài bằng USB"
            code.isNotEmpty() -> "Cài đặt thất bại ($code)"
            trimmed.isNotEmpty() -> "Cài đặt thất bại: ${trimmed.lines().last().take(120)}"
            else -> "Cài đặt không phản hồi, vui lòng kiểm tra màn hình thiết bị xem có hộp thoại xác nhận hay không"
        }
        return InstallParseResult(false, code, msg)
    }

    internal data class PermissionSpec(
        val id: String,
        val title: String,
        val command: String,
        val fallbackCommand: String? = null
    )

    /** Hợp nhất không phá hủy `enabled_notification_listeners` (giữ nguyên các dịch vụ lắng nghe hiện có) */
    internal fun mergeNotificationListeners(existingRaw: String?, targetComponent: String): String =
        mergeAccessibilityServices(existingRaw, targetComponent)

    internal fun buildPermissionPlan(
        pkg: String,
        sdk: Int,
        mergedA11y: String,
        mergedListeners: String = "$pkg/$REVIVAL_LISTENER_CLASS"
    ): List<PermissionSpec> {
        val list = ArrayList<PermissionSpec>()
        list.add(PermissionSpec("perm_overlay", "Quyền cửa sổ nổi", "appops set $pkg SYSTEM_ALERT_WINDOW allow", if (sdk >= 24) "cmd appops set $pkg SYSTEM_ALERT_WINDOW allow" else null))
        list.add(PermissionSpec("perm_usage", "Quyền truy cập sử dụng", "appops set $pkg GET_USAGE_STATS allow", if (sdk >= 24) "cmd appops set $pkg GET_USAGE_STATS allow" else null))
        if (sdk >= 26) {
            list.add(PermissionSpec("perm_install", "Quyền cập nhật trực tuyến", "appops set $pkg REQUEST_INSTALL_PACKAGES allow", "cmd appops set $pkg REQUEST_INSTALL_PACKAGES allow"))
        }
        list.add(PermissionSpec("perm_a11y", "Dịch vụ trợ năng", "settings put secure enabled_accessibility_services '$mergedA11y' && settings put secure accessibility_enabled 1"))
        list.add(PermissionSpec("perm_secure", "Quyền tự phục hồi trợ năng", "pm grant $pkg android.permission.WRITE_SECURE_SETTINGS"))
        val revivalComponent = "$pkg/$REVIVAL_LISTENER_CLASS"
        val putListeners = "settings put secure enabled_notification_listeners '$mergedListeners'"
        val allowListener = "cmd notification allow_listener $revivalComponent"
        if (sdk >= 28) {
            list.add(PermissionSpec("perm_revival", "Tự kéo chạy lại khi bị buộc dừng", allowListener, putListeners))
        } else {
            list.add(PermissionSpec("perm_revival", "Tự kéo chạy lại khi bị buộc dừng", putListeners, if (sdk >= 24) allowListener else null))
        }
        if (sdk >= 33) {
            list.add(PermissionSpec("perm_notify", "Quyền thông báo", "pm grant $pkg android.permission.POST_NOTIFICATIONS"))
        }
        if (sdk >= 23) {
            list.add(PermissionSpec("perm_battery", "Danh sách bỏ qua tiết kiệm pin", "dumpsys deviceidle whitelist +$pkg", if (sdk >= 24) "cmd deviceidle whitelist +$pkg" else null))
        }
        return list
    }

    internal fun isCommandOutputError(output: String): Boolean {
        val lower = output.lowercase(Locale.ROOT)
        return lower.contains("exception") ||
            lower.contains("securityexception") ||
            lower.contains("error:") ||
            lower.contains("unknown operation") ||
            lower.contains("unknown command") ||
            lower.contains("not found") ||
            lower.contains("permission denied") ||
            lower.contains("failed")
    }

    /**
     * Thực thi toàn bộ quy trình cài máy / sửa quyền qua ADB không dây (bắt buộc gọi trên luồng nền).
     */
    fun provision(
        ip: String,
        port: Int = LanNet.DEFAULT_ADB_PORT,
        mode: Mode,
        apkFile: File?,
        preferredFlavor: TargetFlavor?,
        crypto: AdbCrypto,
        listener: Listener
    ): ProvisionResult {
        var deviceInfo: DeviceInfo? = null
        var okCount = 0
        var warnCount = 0

        emit(listener, "connect", "Đang kết nối thiết bị ($ip)", StepState.RUNNING)
        val client = try {
            AdbClient.connect(
                host = ip,
                port = port,
                crypto = crypto,
                onWaitingForApproval = {
                    listener.onWaitingForTvApproval(ip)
                    emit(listener, "connect", "Đang chờ thiết bị cho phép gỡ lỗi…", StepState.RUNNING, "Vui lòng nhấn «Luôn cho phép» trên hộp thoại của thiết bị")
                }
            )
        } catch (e: Exception) {
            val msg = e.message ?: "Kết nối thất bại"
            emit(listener, "connect", "Kết nối thiết bị thất bại", StepState.FAIL, msg)
            return ProvisionResult(false, "", null, null, 0, 0, msg)
        }

        var uploadedTmpApk = false
        try {
            emit(listener, "connect", "Đã kết nối thiết bị", StepState.OK)

            // 1. Dò mẫu thiết bị, SDK và phiên bản đã cài
            emit(listener, "probe", "Đang nhận diện thiết bị", StepState.RUNNING)
            deviceInfo = probeDeviceInfo(client)
            val targetPkg = resolveTargetPackage(mode, preferredFlavor, deviceInfo)
            if (targetPkg == null) {
                val msg = "Thiết bị chưa cài đặt «Học Trước Xem Sau», vui lòng chọn «Cài đặt & cấp quyền»"
                emit(listener, "probe", "Không tìm thấy ứng dụng", StepState.FAIL, msg)
                return ProvisionResult(false, "", deviceInfo, null, 0, 0, msg)
            }
            val flavorLabel = if (targetPkg == PKG_TV) "Bản TV" else "Bản Điện thoại / Máy tính bảng"
            emit(listener, "probe", "Đã nhận diện: ${deviceInfo.displayName}", StepState.OK, "$flavorLabel · Android API ${deviceInfo.sdk}")

            // 2. Đẩy và cài đặt APK (chế độ cài đặt/nâng cấp)
            if (mode == Mode.INSTALL_AND_CONFIGURE) {
                val localApk = apkFile ?: throw IOException("Thiếu gói cài đặt")
                val sizeMb = String.format(Locale.US, "%.1f MB", localApk.length() / (1024.0 * 1024.0))
                emit(listener, "push", "Đang truyền gói cài đặt ($sizeMb)", StepState.RUNNING, "0%")
                client.pushFile(localApk, REMOTE_TMP_APK) { pct ->
                    listener.onPushProgress(pct)
                    emit(listener, "push", "Đang truyền gói cài đặt ($sizeMb)", StepState.RUNNING, "$pct%")
                }
                uploadedTmpApk = true
                emit(listener, "push", "Đã truyền xong gói cài đặt", StepState.OK)

                emit(listener, "install", "Đang cài đặt…", StepState.RUNNING)
                val parsed = parseInstallOutput(client.shell("pm install -r $REMOTE_TMP_APK", 150_000))
                if (!parsed.success) {
                    emit(listener, "install", "Cài đặt thất bại", StepState.FAIL, parsed.message)
                    return ProvisionResult(false, targetPkg, deviceInfo, null, okCount, warnCount, parsed.message)
                }
                emit(listener, "install", "Cài đặt hoàn tất", StepState.OK)
                okCount++
            }

            // 3. Đọc dịch vụ Trợ năng và trình nghe thông báo hiện có rồi cấp từng quyền một (không ghi đè dịch vụ sẵn có)
            val existingA11y = try { client.shell("settings get secure enabled_accessibility_services", 10_000) } catch (_: Exception) { "" }
            val mergedA11y = mergeAccessibilityServices(existingA11y, "$targetPkg/$A11Y_SERVICE_CLASS")
            val existingListeners = try { client.shell("settings get secure enabled_notification_listeners", 10_000) } catch (_: Exception) { "" }
            val mergedListeners = mergeNotificationListeners(existingListeners, "$targetPkg/$REVIVAL_LISTENER_CLASS")
            for (spec in buildPermissionPlan(targetPkg, deviceInfo.sdk, mergedA11y, mergedListeners)) {
                emit(listener, spec.id, spec.title, StepState.RUNNING)
                var out = safeShell(client, spec.command)
                if (isCommandOutputError(out) && spec.fallbackCommand != null) {
                    out = safeShell(client, spec.fallbackCommand)
                }
                if (isCommandOutputError(out)) {
                    warnCount++
                    emit(listener, spec.id, spec.title, StepState.WARN, "Hệ thống giới hạn, vui lòng bật thủ công")
                } else {
                    okCount++
                    emit(listener, spec.id, spec.title, StepState.OK)
                }
            }

            // Thử kích hoạt âm thầm Chống gỡ cài đặt cấp hệ thống (Device Owner, #97); nếu thiết bị đã đăng nhập tài khoản thì bỏ qua không báo lỗi
            safeShell(client, "dpm set-device-owner $targetPkg/$UNINSTALL_GUARD_CLASS", 10_000)

            // Trên TV tắt luôn thời hạn 7 ngày ủy quyền ADB (chuyển thành vĩnh viễn) để giảm mất kết nối trên TV Xiaomi/Redmi (#228)
            if (targetPkg == PKG_TV) {
                safeShell(client, "settings put global adb_allowed_connection_time 0", 8_000)
            }

            // 4. Khởi động lại và mở ứng dụng (đảm bảo một số TV đọc lại AppOps vừa cấp), sau đó dò /api/hello
            emit(listener, "launch", "Đang khởi chạy ứng dụng", StepState.RUNNING)
            try { client.shell("am force-stop $targetPkg", 10_000) } catch (_: Exception) {}
            val startOut = safeShell(client, "am start -n $targetPkg/$MAIN_ACTIVITY_CLASS")
            var discovered: LanNet.DiscoveredDevice? = null
            for (attempt in 1..6) {
                try { Thread.sleep(if (attempt == 1) 1500L else 1200L) } catch (_: InterruptedException) { break }
                discovered = LanNet.probeHello(ip, LanNet.DEFAULT_HTTP_PORT, timeoutMs = 1500)
                if (discovered != null) break
            }
            if (discovered != null) {
                okCount++
                emit(listener, "launch", "Đã khởi chạy «${discovered.name}»", StepState.OK, "v${discovered.version}")
            } else if (isCommandOutputError(startOut)) {
                warnCount++
                emit(listener, "launch", "Vui lòng mở thủ công «Học Trước Xem Sau» trên thiết bị", StepState.WARN)
            } else {
                emit(listener, "launch", "Đã khởi chạy, quay về trang chủ để quét và quản lý", StepState.OK)
            }

            val summary = if (warnCount == 0) {
                "Hoàn tất tất cả, nên tắt công tắc gỡ lỗi trên thiết bị."
            } else {
                "Đã hoàn tất ($warnCount mục cần bật thủ công), nên tắt công tắc gỡ lỗi."
            }
            return ProvisionResult(true, targetPkg, deviceInfo, discovered, okCount, warnCount, summary)
        } catch (e: Exception) {
            val msg = e.message ?: "Quá trình cấu hình ADB bị gián đoạn"
            emit(listener, "error", "Quy trình bị gián đoạn", StepState.FAIL, msg)
            return ProvisionResult(false, "", deviceInfo, null, okCount, warnCount, msg)
        } finally {
            if (uploadedTmpApk) {
                try { client.shell("rm -f $REMOTE_TMP_APK", 8_000) } catch (_: Exception) {}
            }
            try { client.close() } catch (_: Exception) {}
        }
    }

    private fun probeDeviceInfo(client: AdbClient): DeviceInfo {
        val brand = client.shell("getprop ro.product.brand", 10_000).trim()
        val model = client.shell("getprop ro.product.model", 10_000).trim()
        val sdk = client.shell("getprop ro.build.version.sdk", 10_000).trim().toIntOrNull() ?: 28
        val chars = client.shell("getprop ro.build.characteristics", 10_000).trim()
        val features = client.shell("pm list features", 15_000)
        val tvInstalled = client.shell("pm path $PKG_TV", 10_000).contains("package:")
        val mobileInstalled = client.shell("pm path $PKG_MOBILE", 10_000).contains("package:")
        return DeviceInfo(brand, model, sdk, detectIsTv(chars, features), tvInstalled, mobileInstalled)
    }

    private fun safeShell(client: AdbClient, command: String, timeoutMs: Int = 15_000): String =
        try { client.shell(command, timeoutMs).trim() } catch (e: Exception) { "Error: ${e.message}" }

    private fun emit(listener: Listener, id: String, title: String, state: StepState, detail: String = "") {
        listener.onStep(StepUpdate(id, title, state, detail))
    }

    internal fun resolveTargetPackage(
        mode: Mode,
        preferredFlavor: TargetFlavor?,
        info: DeviceInfo
    ): String? {
        if (mode == Mode.INSTALL_AND_CONFIGURE) {
            return preferredFlavor?.pkg ?: if (info.isTv) PKG_TV else PKG_MOBILE
        }
        // FIX_PERMISSIONS_ONLY: ưu tiên khớp gói thực tế đã cài trên thiết bị
        if (preferredFlavor != null) {
            if (preferredFlavor == TargetFlavor.TV && info.tvInstalled) return PKG_TV
            if (preferredFlavor == TargetFlavor.MOBILE && info.mobileInstalled) return PKG_MOBILE
        }
        return when {
            info.isTv && info.tvInstalled -> PKG_TV
            !info.isTv && info.mobileInstalled -> PKG_MOBILE
            info.tvInstalled -> PKG_TV
            info.mobileInstalled -> PKG_MOBILE
            else -> null
        }
    }
}
