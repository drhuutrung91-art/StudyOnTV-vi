/*
 * GuardSync / GuardSyncService / GuardAccountService
 *
 * Tự phục hồi qua Sync Framework: cấu trúc adapter tham khảo và viết lại từ RevivalSync.kt / GuardSetup.kt của Aerial TV (aerial-tv),
 * dự án gốc: https://github.com/pengchujin/aerial-tv , sử dụng theo giấy phép MIT.
 *
 * MIT License
 *
 * Copyright (c) 2026 pengchujin
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */

package com.studyontv.tv

import android.Manifest
import android.accounts.AbstractAccountAuthenticator
import android.accounts.Account
import android.accounts.AccountAuthenticatorResponse
import android.accounts.AccountManager
import android.app.Service
import android.content.AbstractThreadedSyncAdapter
import android.content.ComponentName
import android.content.ContentProviderClient
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.SyncResult
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings

/**
 * Tự phục hồi qua Sync Framework (cấu trúc tham khảo RevivalSync của Aerial TV, MIT, xem nguồn ở đầu tệp).
 *
 * Firmware TV như Xiaomi khi ở chế độ chờ / khởi động nguội sẽ thực thi force-stop lên ứng dụng bên thứ ba, hệ thống kéo theo việc gỡ dịch vụ trợ năng của ứng dụng đó
 * khỏi enabled_accessibility_services; force-stop đồng thời chặn cả broadcast, báo thức (alarm) và JobScheduler,
 * nhưng **không chặn được Sync Framework** -- tác vụ đồng bộ do SyncManager trong system_server điều phối, thông tin đăng ký của adapter
 * được lưu đệm phía hệ thống, đến giờ hệ thống sẽ bind tường minh kéo tiến trình lên để chạy onPerformSync.
 *
 * Gắn adapter vào authority "settings" của hệ thống có hai nguồn kích hoạt:
 * 1. Đồng bộ theo sự kiện: mỗi lần SettingsProvider ghi đều kèm SYNC_EXTRAS_UPLOAD kích hoạt đồng bộ LOCAL. Khi firmware buộc dừng,
 *    bản thân việc "gỡ mình khỏi danh sách trợ năng" chính là một lần ghi settings, coi như ngay khoảnh khắc hệ thống giết ứng dụng đã tiện tay kích hoạt hồi sinh.
 * 2. Đồng bộ định kỳ: addPeriodicSync dự phòng (tối thiểu của hệ thống là 15 phút). Khi gói ở trạng thái stopped=true vẫn kéo được tiến trình lên bình thường,
 *    và bất kỳ một lần "hệ thống chủ động kéo lên" nào cũng tự động xóa cờ stopped, sau đó BOOT_COMPLETED mới gửi tới được bình thường.
 *
 * Lưu ý: trong guard_sync.xml, supportsUploading bắt buộc phải là true, nếu không SyncManager sẽ vứt bỏ thẳng
 * đồng bộ LOCAL có SYNC_EXTRAS_UPLOAD, kênh sự kiện sẽ mất tác dụng hoàn toàn (chỉ còn đồng bộ định kỳ).
 *
 * Việc đồng bộ không trao đổi bất kỳ dữ liệu nào, chỉ làm tự phục hồi: khôi phục dịch vụ trợ năng bị gỡ (cần WRITE_SECURE_SETTINGS,
 * cấp quyền một lần qua adb) và kéo GateService chạy lên. Khi chưa được cấp quyền thì heal() bỏ qua âm thầm, không ảnh hưởng tính năng nào.
 */
object GuardSync {
    const val TAG = "StudyOnTV-Guard"
    private const val AUTHORITY = "settings"

    /** Bắt buộc phải khớp với accountType trong res/xml/guard_account.xml và res/xml/guard_sync.xml */
    private const val ACCOUNT_TYPE = "com.studyontv.tv"

    /** Đồng bộ định kỳ (giây). Yêu cầu 300s, hệ thống sẽ kẹp về giá trị tối thiểu 900s. */
    private const val PERIODIC_SYNC_SECONDS = 300L

    /**
     * Thời gian chờ tái gắn kết khi "chuỗi vẫn còn nhưng dịch vụ chưa bind được".
     * Trong lúc mất quyền GateService kiểm tra mỗi 5 giây; giới hạn tối đa 1 lần/phút để tránh bão vòng lặp.
     */
    internal const val REBIND_COOLDOWN_MS = 60 * 1000L

    /** Khoảng nghỉ thử lại tự phục hồi khi mất quyền: hơi nhỏ hơn nhịp kiểm tra 5 giây */
    internal const val LOST_RETRY_MS = 4 * 1000L

    @Volatile
    private var lastRebindAt = -1L

    @Volatile
    private var lastHealAt = -1L

    /**
     * Một số firmware dù đã cấp WRITE_SECURE_SETTINGS qua ADB vẫn từ chối ghi Settings.Secure (như Android 5.1 hoặc Android 13+ chưa bật Restricted Settings);
     * ngắt mạch ngay khi gặp SecurityException để tránh lặp lỗi mỗi 5 giây.
     */
    @Volatile
    private var writeDeniedBySystem = false

    internal val isWriteDeniedBySystem: Boolean
        get() = writeDeniedBySystem

    internal fun canAttemptSecureWrite(hasPermission: Boolean, deniedBySystem: Boolean = writeDeniedBySystem): Boolean =
        hasPermission && !deniedBySystem

    /** Android 11+ thời hạn ủy quyền ADB (mặc định 7 ngày = 604800000ms, đặt 0 để vĩnh viễn, #228) */
    internal const val ADB_ALLOWED_CONNECTION_TIME = "adb_allowed_connection_time"

    /** Có nên tự khôi phục ADB mạng khi khởi động hay không (#228) */
    internal fun shouldHealAdb(enabled: Boolean, hasPermission: Boolean, currentAdbEnabled: Int): Boolean =
        enabled && hasPermission && currentAdbEnabled == 0

    /** Có nên tắt giới hạn hết hạn ủy quyền ADB 7 ngày (đổi thành vĩnh viễn) hay không */
    internal fun shouldDisableAdbTimeout(enabled: Boolean, hasPermission: Boolean, currentTimeoutMs: Long): Boolean =
        enabled && hasPermission && currentTimeoutMs != 0L

    /**
     * Một số TV Xiaomi / Redmi đặt lại `Settings.Global.adb_enabled = 0` khi khởi động nguội và thu hồi ủy quyền ADB sau 7 ngày (#228).
     * Khi công tắc bật (mặc định bật trên bản TV) và có quyền WRITE_SECURE_SETTINGS:
     * 1. Nếu `adb_enabled == 0`, ghi lại 1;
     * 2. Nếu `adb_allowed_connection_time != 0`, đặt thành 0 (vĩnh viễn).
     */
    fun healAdbIfEnabled(context: Context): Boolean {
        val app = context.applicationContext ?: context
        if (!Prefs.autoHealAdb(app)) return false
        val hasPerm = hasWriteSecureSettings(app)
        if (!hasPerm) return false
        val resolver = app.contentResolver
        var changed = false
        try {
            val cur = Settings.Global.getInt(resolver, Settings.Global.ADB_ENABLED, 0)
            if (shouldHealAdb(true, true, cur)) {
                Settings.Global.putInt(resolver, Settings.Global.ADB_ENABLED, 1)
                log(app, "adb_enabled healed: 0 -> 1")
                changed = true
            }
        } catch (e: SecurityException) {
            log(app, "adb_enabled heal skipped: ${e.message}")
        } catch (e: Exception) {
            log(app, "adb_enabled heal failed: ${e.message}")
        }
        try {
            val curTimeout = Settings.Global.getLong(resolver, ADB_ALLOWED_CONNECTION_TIME, -1L)
            if (shouldDisableAdbTimeout(true, true, curTimeout)) {
                Settings.Global.putLong(resolver, ADB_ALLOWED_CONNECTION_TIME, 0L)
                log(app, "adb_allowed_connection_time healed: $curTimeout -> 0")
                changed = true
            }
        } catch (e: SecurityException) {
            log(app, "adb_allowed_connection_time heal skipped: ${e.message}")
        } catch (e: Exception) {
            log(app, "adb_allowed_connection_time heal failed: ${e.message}")
        }
        return changed
    }

    /** Lần khởi động nguội đầu tiên (lastRebindAt < 0) cho phép tái gắn kết ngay lập tức, sau đó được bảo vệ chặt bởi khoảng thời gian chờ (ST-105) */
    internal fun canRebind(lastRebindAt: Long, now: Long, cooldownMs: Long = REBIND_COOLDOWN_MS): Boolean =
        lastRebindAt < 0L || now - lastRebindAt > cooldownMs

    /** Đăng ký (hoặc xác nhận đã đăng ký) tài khoản đồng bộ và đồng bộ định kỳ. Gọi mỗi lần tiến trình khởi động, lũy đẳng, chi phí không đáng kể. */
    fun ensure(context: Context) {
        val app = context.applicationContext
        // Khi chưa cấp quyền thì không đăng ký gì cả: không để lại mục thừa trong danh sách tài khoản hệ thống (tính năng này mặc định tắt)
        if (!hasWriteSecureSettings(app)) return
        runCatching {
            val am = AccountManager.get(app)
            var created = false
            val account = am.getAccountsByType(ACCOUNT_TYPE).firstOrNull()
                ?: Account("StudyOnTV", ACCOUNT_TYPE).also {
                    if (!am.addAccountExplicitly(it, null, null)) {
                        log(app, "sync account registration refused")
                        return
                    }
                    created = true
                }
            if (ContentResolver.getIsSyncable(account, AUTHORITY) <= 0) {
                ContentResolver.setIsSyncable(account, AUTHORITY, 1)
            }
            if (!ContentResolver.getSyncAutomatically(account, AUTHORITY)) {
                ContentResolver.setSyncAutomatically(account, AUTHORITY, true)
            }
            // Đồng bộ định kỳ dự phòng: sau khởi động nguội khi tiến trình đang ở trạng thái stopped và mọi broadcast đều bị chặn, cũng chỉ có nó mới đảm bảo kéo lên được
            if (ContentResolver.getPeriodicSyncs(account, AUTHORITY).isEmpty()) {
                ContentResolver.addPeriodicSync(account, AUTHORITY, Bundle.EMPTY, PERIODIC_SYNC_SECONDS)
            }
            if (!ContentResolver.getMasterSyncAutomatically()) {
                log(app, "system master sync is off; sync revival unavailable")
            }
            if (created) {
                // Lần đăng ký đầu tiên chạy ngay một lượt, đỡ phải chờ tối đa 15 phút
                ContentResolver.requestSync(account, AUTHORITY, Bundle.EMPTY)
                log(app, "sync account registered; sync framework can now revive the app")
            }
        }.onFailure { log(context, "guard sync setup failed: ${it.message}") }
    }

    /**
     * Khôi phục quyền / kéo dịch vụ chạy lên (tương ứng ensureEnabled + rebindIfStalled của Aerial):
     * - Khi giữ WRITE_SECURE_SETTINGS, bổ sung lại dịch vụ trợ năng của ứng dụng này vào danh sách enabled (chỉ nối thêm đoạn của mình,
     *   giữ nguyên đoạn của ứng dụng khác / bảo vệ màn hình chính của hãng), đồng thời đảm bảo công tắc tổng trợ năng đang bật;
     * - Khi chuỗi vẫn còn nhưng dịch vụ chưa bind được, gỡ ra rồi bổ sung lại để ép hệ thống bind lại (tối đa 10 phút một lần);
     * - Kéo GateService lên khi nó không chạy.
     * Khi chưa được cấp quyền thì trả về âm thầm, không ảnh hưởng tính năng nào.
     */
    fun heal(context: Context) {
        runCatching {
            val app = context.applicationContext
            if (canAttemptSecureWrite(hasWriteSecureSettings(app))) {
                try {
                    val resolver = app.contentResolver
                    val me = ComponentName(app, WatchAccessibilityService::class.java).flattenToString()
                    val current = Settings.Secure.getString(
                        resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
                    ).orEmpty()
                    val entries = current.split(':').filter { it.isNotEmpty() }
                    val present = entries.any { sameComponent(it, me) }
                    when {
                        !present -> {
                            Settings.Secure.putString(
                                resolver,
                                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                                (entries + me).joinToString(":")
                            )
                            log(app, "accessibility healed: re-added to enabled services")
                        }
                        !WatchAccessibilityService.connected &&
                            canRebind(lastRebindAt, SystemClock.elapsedRealtime()) -> {
                            // Giống rebindIfStalled của Aerial: hai lần ghi liên tiếp sẽ bị hệ thống gộp lại,
                            // gỡ ra trước, sau 1.5 giây mới bổ sung lại (khi bổ sung lại thì đọc mới danh sách, không ghi đè đoạn của ứng dụng khác).
                            lastRebindAt = SystemClock.elapsedRealtime()
                            Settings.Secure.putString(
                                resolver,
                                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                                entries.filterNot { sameComponent(it, me) }.joinToString(":")
                            )
                            Handler(Looper.getMainLooper()).postDelayed({
                                runCatching {
                                    val now = Settings.Secure.getString(
                                        resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
                                    ).orEmpty().split(':').filter { it.isNotEmpty() }
                                    if (now.none { sameComponent(it, me) }) {
                                        Settings.Secure.putString(
                                            resolver,
                                            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                                            (now + me).joinToString(":")
                                        )
                                    }
                                    log(app, "accessibility rebound (enabled but not bound)")
                                }
                            }, 1_500)
                        }
                    }
                    // Dự phòng công tắc tổng trợ năng: ghi có điều kiện, tránh mỗi lần đồng bộ đều phát sinh lần ghi mới
                    if (Settings.Secure.getInt(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, 0) != 1) {
                        Settings.Secure.putInt(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
                    }
                } catch (e: SecurityException) {
                    writeDeniedBySystem = true
                    log(app, "heal disabled: system denied secure settings write (${e.message})")
                }
            }
            // Khôi phục ADB mạng & tắt hạn 7 ngày nếu phụ huynh bật tùy chọn này (#228)
            healAdbIfEnabled(app)
            // Tiến trình đã được Sync Framework bind kéo lên, kéo luôn cả dịch vụ Gate đi cùng
            GateService.ensureRunning(app, "guard-sync")
        }.onFailure { log(context, "heal failed: ${it.message}") }
    }

    /** [heal] có tiết lưu tránh vòng lặp ghi Settings -> callback -> ghi lại */
    internal fun healThrottled(context: Context, minIntervalMs: Long = 1_000L) {
        val now = SystemClock.elapsedRealtime()
        if (lastHealAt >= 0 && now - lastHealAt < minIntervalMs) return
        lastHealAt = now
        heal(context)
    }

    /** Gọi từ ContentObserver của GateService khi hệ thống sửa cài đặt Trợ năng (phục hồi trong vài mili-giây) */
    internal fun onAccessibilitySettingsChanged(context: Context) {
        val app = context.applicationContext
        if (!canAttemptSecureWrite(hasWriteSecureSettings(app))) return
        val resolver = app.contentResolver
        val me = ComponentName(app, WatchAccessibilityService::class.java).flattenToString()
        val current = Settings.Secure.getString(
            resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ).orEmpty()
        val masterOn = Settings.Secure.getInt(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, 0) == 1
        if (needsHeal(current, me) || !masterOn) healThrottled(app, 1_000L)
    }

    /** Hệ thống có thể ghi rút gọn `pkg/.Cls` thay vì `pkg/pkg.Cls`; chuẩn hóa về dạng đầy đủ trước khi so sánh */
    internal fun normalizeComponent(value: String): String? {
        val slash = value.indexOf('/')
        if (slash <= 0 || slash == value.length - 1) return null
        val pkg = value.substring(0, slash)
        val cls = value.substring(slash + 1)
        val full = if (cls.startsWith(".")) pkg + cls else cls
        return "$pkg/$full"
    }

    /** Kiểm tra dịch vụ Trợ năng của ứng dụng có đang thiếu trong danh sách bật của hệ thống không */
    internal fun needsHeal(enabledList: String, me: String): Boolean {
        val target = normalizeComponent(me) ?: me
        return enabledList.split(':').filter { it.isNotEmpty() }
            .none { normalizeComponent(it)?.equals(target, true) == true }
    }

    private fun sameComponent(entry: String, me: String): Boolean {
        val target = normalizeComponent(me) ?: me
        return normalizeComponent(entry)?.equals(target, true) == true
    }

    /** Dùng cho chẩn đoán: adb đã cấp quyền cần thiết cho tự phục hồi chưa, tài khoản đồng bộ đã sẵn sàng chưa */
    fun status(context: Context): String {
        val granted = hasWriteSecureSettings(context)
        val account = runCatching { AccountManager.get(context).getAccountsByType(ACCOUNT_TYPE).firstOrNull() }.getOrNull()
        val syncable = account?.let { ContentResolver.getIsSyncable(it, AUTHORITY) > 0 } ?: false
        val periodic = account?.let { ContentResolver.getPeriodicSyncs(it, AUTHORITY).isNotEmpty() } ?: false
        return "wss=$granted account=${account != null} syncable=$syncable periodic=$periodic"
    }

    /** Dùng PackageManager kiểm tra thay vì Context.checkSelfPermission: hàm sau là API 23+, dự án này minSdk 21 */
    internal fun hasWriteSecureSettings(context: Context): Boolean =
        context.packageManager.checkPermission(
            Manifest.permission.WRITE_SECURE_SETTINGS, context.packageName
        ) == PackageManager.PERMISSION_GRANTED

    private fun log(context: Context, message: String) {
        // Quá trình hồi sinh thường xảy ra trước khi Diag khởi tạo, cũng cần để lại một dòng trong logcat
        android.util.Log.i(TAG, message)
        runCatching { Diag.info("Guard", message) }
    }
}

/** Dịch vụ lưu trữ SyncAdapter: mọi lần đồng bộ cục bộ sau khi ghi settings / đến hạn chu kỳ đều đi vào từ đây. */
class GuardSyncService : Service() {
    private val adapter by lazy { Adapter(applicationContext) }

    override fun onBind(intent: Intent): IBinder = adapter.syncAdapterBinder

    private class Adapter(context: Context) : AbstractThreadedSyncAdapter(context, false) {
        override fun onPerformSync(
            account: Account, extras: Bundle, authority: String,
            provider: ContentProviderClient, result: SyncResult
        ) {
            // Bản thân thời điểm đồng bộ chính là tín hiệu "hệ thống vẫn nhớ chúng ta", nhân cơ hội tự kiểm tra và tự phục hồi
            GuardSync.ensure(context)
            GuardSync.heal(context)
        }
    }
}

/** Dịch vụ quản lý loại tài khoản; không cung cấp bất kỳ khả năng đăng nhập thực tế nào, chỉ để SyncManager có một tài khoản để điều phối. */
class GuardAccountService : Service() {
    private val authenticator by lazy { Authenticator(this) }

    override fun onBind(intent: Intent): IBinder = authenticator.iBinder

    private class Authenticator(context: Context) : AbstractAccountAuthenticator(context) {
        override fun editProperties(response: AccountAuthenticatorResponse?, accountType: String?) = null
        override fun addAccount(
            response: AccountAuthenticatorResponse?, accountType: String?,
            authTokenType: String?, requiredFeatures: Array<out String>?, options: Bundle?
        ) = null
        override fun confirmCredentials(response: AccountAuthenticatorResponse?, account: Account?, options: Bundle?) = null
        override fun getAuthToken(
            response: AccountAuthenticatorResponse?, account: Account?,
            authTokenType: String?, options: Bundle?
        ) = null
        override fun getAuthTokenLabel(authTokenType: String?) = null
        override fun updateCredentials(
            response: AccountAuthenticatorResponse?, account: Account?,
            authTokenType: String?, options: Bundle?
        ) = null
        override fun hasFeatures(
            response: AccountAuthenticatorResponse?, account: Account?, features: Array<out String>?
        ) = Bundle().apply { putBoolean(AccountManager.KEY_BOOLEAN_RESULT, false) }
    }
}
