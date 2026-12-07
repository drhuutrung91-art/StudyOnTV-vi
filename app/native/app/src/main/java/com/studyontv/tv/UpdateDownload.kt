package com.studyontv.tv

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import org.json.JSONObject
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicReference

/**
 * Máy trạng thái an toàn luồng cho tải trước APK, kiểm tra gói cài đặt cục bộ và cập nhật từ xa một chạm qua Web (ST-603 / ST-607).
 */
internal object UpdateDownload {
    private const val UPDATE_NOTIFICATION_ID = 1007
    private const val UPDATE_CHANNEL_ID = "sotv_update"
    internal const val PRE_DOWNLOAD_RETRY_COOLDOWN_MS = 10 * 60 * 1000L
    private val installSnapshotRef = AtomicReference(Updater.InstallSnapshot())
    private val apkReadyListeners = CopyOnWriteArrayList<(Updater.Info) -> Unit>()
    @Volatile private var lastPreDownloadAtMs = 0L
    @Volatile private var lastPreDownloadVersion = ""

    fun addApkReadyListener(listener: (Updater.Info) -> Unit) {
        apkReadyListeners.addIfAbsent(listener)
    }

    fun removeApkReadyListener(listener: (Updater.Info) -> Unit) {
        apkReadyListeners.remove(listener)
    }

    private fun notifyApkReady(info: Updater.Info) {
        for (listener in apkReadyListeners) {
            try { listener(info) } catch (_: Throwable) { }
        }
    }

    internal fun attach(ctx: Context) = InstallStateStore.attach(ctx)

    /** Gọi khi khởi động tiến trình: khôi phục trạng thái cài đặt còn dang dở, tránh bảng điều khiển báo sai (#225). */
    fun restoreInstallState(ctx: Context, nowMs: Long = System.currentTimeMillis()) {
        val saved = InstallStateStore.load(ctx)
        val activeSession = if (saved?.state == "installing") InstallStateStore.hasActiveSession(ctx) else false
        val reconciled = saved?.let { InstallStateStore.reconcile(it, Updater.currentVersion(ctx), nowMs, activeSession) }
        if (reconciled == null) {
            if (saved != null) {
                clearReadyApk(ctx)
                Prefs.setUpdateInstallError(ctx, "")
                Prefs.setUpdateInProgress(ctx, false)
            }
            resetInstallState()
            return
        }
        installSnapshotRef.set(reconciled)
        InstallStateStore.persist(reconciled)
        if (reconciled.state == "error") {
            Prefs.setUpdateInProgress(ctx, false)
        } else if (reconciled.waitingUser) {
            GateService.allowInstallPage()
        }
        Diag.warn(
            "Install",
            "restored install state=${reconciled.state} waitingUser=${reconciled.waitingUser} activeSession=$activeSession target=${reconciled.version} current=${Updater.currentVersion(ctx)}"
        )
    }

    /** Khi bật tự động tải nền, bản cập nhật không bắt buộc phải chờ tải xong và kiểm tra gói cài đặt sẵn sàng rồi mới bật thông báo; khi tắt tự động tải hoặc là cập nhật bắt buộc thì thông báo ngay. */
    fun shouldPromptOnDevice(autoDownload: Boolean, apkReady: Boolean, force: Boolean): Boolean =
        force || !autoDownload || apkReady

    fun canRetryPreDownload(
        lastAttemptMs: Long,
        lastVersion: String,
        targetVersion: String,
        nowMs: Long
    ): Boolean = lastAttemptMs <= 0L ||
        lastVersion != targetVersion ||
        nowMs - lastAttemptMs >= PRE_DOWNLOAD_RETRY_COOLDOWN_MS

    fun cleanupObsoleteApk(ctx: Context) {
        val savedVer = Prefs.readyApkVersion(ctx).trim()
        if (savedVer.isEmpty() || Updater.isNewer(savedVer, Updater.currentVersion(ctx))) return
        if (currentInstallSnapshot().state != "idle") return
        try {
            val f = ApkInstaller.apkFile(ctx)
            if (f.exists()) f.delete()
        } catch (_: Exception) { }
        clearReadyApk(ctx)
    }

    fun checkApkReady(
        fileExists: Boolean,
        fileLength: Long,
        expectedVersion: String,
        expectedSha256: String,
        savedVersion: String,
        savedSha256: String
    ): Boolean {
        val targetVer = expectedVersion.trim()
        if (!fileExists || fileLength <= 0L || targetVer.isEmpty()) return false
        if (savedVersion.trim() != targetVer) return false
        val wantSha = expectedSha256.trim()
        if (wantSha.isNotEmpty() && !savedSha256.trim().equals(wantSha, ignoreCase = true)) return false
        return true
    }

    fun isApkReady(ctx: Context, info: Updater.Info?): Boolean {
        if (LocalOnlyGuard.enabled || info == null) return false
        val f = ApkInstaller.apkFile(ctx)
        val exists = f.exists() && f.isFile
        return checkApkReady(
            fileExists = exists,
            fileLength = if (exists) f.length() else 0L,
            expectedVersion = info.latest,
            expectedSha256 = info.sha256,
            savedVersion = Prefs.readyApkVersion(ctx),
            savedSha256 = Prefs.readyApkSha256(ctx)
        )
    }

    fun markApkReady(ctx: Context, version: String, sha256: String) {
        Prefs.setReadyApkVersion(ctx, version.trim())
        Prefs.setReadyApkSha256(ctx, sha256.trim())
    }

    fun clearReadyApk(ctx: Context) {
        Prefs.setReadyApkVersion(ctx, "")
        Prefs.setReadyApkSha256(ctx, "")
    }

    fun resolveAutoDownloadSetting(requested: Boolean, localOnly: Boolean): Boolean =
        if (localOnly) false else requested

    fun shouldPreDownload(
        localOnly: Boolean,
        autoDownload: Boolean,
        newerInfo: Updater.Info?,
        apkReady: Boolean
    ): Boolean = !localOnly && autoDownload && newerInfo != null && newerInfo.url.isNotBlank() && !apkReady

    fun currentInstallSnapshot(nowMs: Long = System.currentTimeMillis()): Updater.InstallSnapshot {
        val current = installSnapshotRef.get()
        val ttlMs = if (current.waitingUser) Updater.CONFIRM_TTL_MS else Updater.INSTALLING_TTL_MS
        if (current.state == "installing" && current.updatedAtMs > 0L &&
            nowMs - current.updatedAtMs >= ttlMs
        ) {
            // Quá thời gian chờ chưa có kết quả cài đặt: chuyển sang lỗi có thể bấm thử lại thay vì âm thầm về idle
            val stale = Updater.InstallSnapshot(
                state = "error",
                progress = 100,
                message = "Cài đặt chưa hoàn tất: nếu thiết bị vẫn đang hiện hộp thoại xác nhận, hãy bấm tiếp tục; nếu không, hãy nhấn «Thử lại cập nhật».",
                version = current.version,
                updatedAtMs = current.updatedAtMs,
                waitingUser = false
            )
            if (installSnapshotRef.compareAndSet(current, stale)) {
                InstallStateStore.persist(stale)
                return stale
            }
            return installSnapshotRef.get()
        }
        return current
    }

    fun resetInstallState() {
        installSnapshotRef.set(Updater.InstallSnapshot())
        InstallStateStore.clear()
    }

    fun updateInstallState(
        state: String,
        progress: Int,
        message: String,
        version: String,
        nowMs: Long = System.currentTimeMillis(),
        waitingUser: Boolean = false
    ): Updater.InstallSnapshot {
        val next = Updater.InstallSnapshot(state, progress.coerceIn(0, 100), message, version, nowMs, waitingUser)
        installSnapshotRef.set(next)
        InstallStateStore.persist(next)
        return next
    }

    fun compareAndUpdateInstallState(
        expected: Updater.InstallSnapshot,
        state: String,
        progress: Int,
        message: String,
        version: String,
        nowMs: Long = System.currentTimeMillis(),
        waitingUser: Boolean = false
    ): Boolean {
        val next = Updater.InstallSnapshot(state, progress.coerceIn(0, 100), message, version, nowMs, waitingUser)
        val updated = installSnapshotRef.compareAndSet(expected, next)
        if (updated) InstallStateStore.persist(next)
        return updated
    }

    fun onInstallPendingUserAction(nowMs: Long = System.currentTimeMillis(), version: String = "") {
        val cur = currentInstallSnapshot(nowMs)
        val targetVersion = cur.version.ifBlank { version.trim() }
        updateInstallState(
            state = "installing",
            progress = 100,
            message = "Gói cài đặt đã sẵn sàng, vui lòng chọn «Tiếp tục cập nhật» trên màn hình thiết bị để xác nhận cài đặt",
            version = targetVersion,
            nowMs = nowMs,
            waitingUser = true
        )
    }

    fun onInstallResult(success: Boolean, message: String = "", nowMs: Long = System.currentTimeMillis()) {
        val cur = currentInstallSnapshot(nowMs)
        if (success) {
            resetInstallState()
        } else {
            updateInstallState("error", 100, message.ifBlank { "Cài đặt thất bại" }, cur.version, nowMs, waitingUser = false)
        }
    }

    /** Kiểm tra có cho phép khởi tạo cập nhật trực tuyến từ xa không; trả về null nếu đạt, ngược lại trả về (mã trạng thái HTTP, nội dung lỗi). */
    fun validateRemoteInstallPrecondition(localOnly: Boolean, newerInfo: Updater.Info?): Pair<Int, String>? = when {
        localOnly -> 403 to "Phiên bản chỉ cục bộ không hỗ trợ cập nhật trực tuyến"
        newerInfo == null -> 400 to "Hiện chưa có phiên bản mới khả dụng để cài đặt, vui lòng kiểm tra cập nhật trước"
        newerInfo.url.isBlank() -> 400 to "Phiên bản hiện tại thiếu địa chỉ tải xuống, vui lòng kiểm tra cập nhật trước"
        else -> null
    }

    /**
     * Thử chuyển nguyên tử sang trạng thái downloading:
     * Trong lúc downloading từ chối nghiêm ngặt tái nhập đồng thời; trong lúc installing chỉ cho phép khởi tạo lại sau thời gian chờ hồi.
     */
    fun tryBeginInstall(
        version: String,
        nowMs: Long = System.currentTimeMillis(),
        message: String = "Đang chuẩn bị tải xuống v$version…"
    ): Boolean {
        while (true) {
            val current = installSnapshotRef.get()
            if (current.state == "downloading") return false
            if (current.state == "installing") {
                val blockMs = if (current.waitingUser) Updater.CONFIRM_TTL_MS else Updater.INSTALLING_RETRY_COOLDOWN_MS
                if (current.updatedAtMs <= 0L || nowMs - current.updatedAtMs < blockMs) {
                    return false
                }
            }
            val next = Updater.InstallSnapshot(
                state = "downloading",
                progress = 0,
                message = message,
                version = version,
                updatedAtMs = nowMs,
                waitingUser = false
            )
            if (installSnapshotRef.compareAndSet(current, next)) {
                InstallStateStore.clear()
                return true
            }
        }
    }

    /** Khi phát hiện phiên bản mới và phụ huynh đã bật tự động tải trước ở nền, tải ngầm và kiểm tra APK vào bộ nhớ đệm cục bộ, hoàn tất rồi mới báo giao diện hiện nhắc nhở. */
    fun preDownloadIfNeeded(ctx: Context, info: Updater.Info?, forceRetry: Boolean = false) {
        val newer = Updater.newerThanCurrent(ctx, info)
        val autoEnabled = resolveAutoDownloadSetting(Prefs.autoDownloadUpdate(ctx), LocalOnlyGuard.enabled)
        if (!shouldPreDownload(LocalOnlyGuard.enabled, autoEnabled, newer, isApkReady(ctx, newer))) {
            return
        }
        val targetInfo = newer!!
        val nowMs = System.currentTimeMillis()
        if (!forceRetry && !canRetryPreDownload(lastPreDownloadAtMs, lastPreDownloadVersion, targetInfo.latest, nowMs)) {
            return
        }
        if (!tryBeginInstall(targetInfo.latest, message = "Đang tải trước ở chế độ nền v${targetInfo.latest}…")) {
            return
        }
        lastPreDownloadAtMs = nowMs
        lastPreDownloadVersion = targetInfo.latest
        val appCtx = ctx.applicationContext ?: ctx
        Thread {
            var ready = false
            try {
                Diag.info("Update", "starting background pre-download for v${targetInfo.latest}")
                val file = ApkInstaller.download(
                    appCtx,
                    targetInfo.url,
                    targetInfo.sha256,
                    onSource = { src ->
                        val cur = currentInstallSnapshot()
                        if (cur.state == "downloading") {
                            updateInstallState("downloading", cur.progress, "Đang tải trước ở chế độ nền từ $src bản v${targetInfo.latest}…", targetInfo.latest)
                        }
                    },
                    onProgress = { percent ->
                        val pct = if (percent < 0) currentInstallSnapshot().progress else percent.coerceIn(0, 100)
                        val msg = if (percent < 0) "Đang tải trước ở chế độ nền v${targetInfo.latest}…" else "Đang tải trước ở chế độ nền v${targetInfo.latest} ($pct%)"
                        updateInstallState("downloading", pct, msg, targetInfo.latest)
                    }
                )
                if (file != null) {
                    markApkReady(appCtx, targetInfo.latest, targetInfo.sha256.ifBlank { ApkInstaller.lastDownloadSha256 })
                    ready = true
                    Diag.info("Update", "background pre-download ready for v${targetInfo.latest}")
                } else {
                    Diag.warn("Update", "background pre-download failed: ${ApkInstaller.lastError}")
                }
                resetInstallState()
            } catch (e: Exception) {
                Diag.warn("Update", "background pre-download error: ${e.javaClass.simpleName} ${e.message}")
                resetInstallState()
            }
            if (ready) notifyApkReady(targetInfo)
        }.apply { isDaemon = true }.start()
    }

    fun appendInstallStatus(target: JSONObject, snap: Updater.InstallSnapshot = currentInstallSnapshot()): JSONObject =
        target.put("installState", snap.state)
            .put("installProgress", snap.progress)
            .put("installMessage", snap.message)
            .put("installVersion", snap.version)

    /** Phía Web phụ huynh kích hoạt cập nhật trực tuyến một chạm cho thiết bị: kiểm tra điều kiện tiên quyết, chống tái nhập đồng thời, dùng lại kết quả tải/kiểm tra và kích hoạt cài đặt. */
    fun startRemoteInstall(ctx: Context): Pair<Int, JSONObject> {
        val info = Updater.newerThanCurrent(ctx, Updater.cachedInfo(ctx))
        validateRemoteInstallPrecondition(LocalOnlyGuard.enabled, info)?.let { (code, message) ->
            return code to JSONObject().put("error", message)
        }
        val targetInfo = info!!
        if (!tryBeginInstall(targetInfo.latest)) {
            return 200 to Updater.status(ctx)
        }
        val appCtx = ctx.applicationContext ?: ctx
        Thread {
            try {
                val cachedApk = ApkInstaller.apkFile(appCtx)
                val expectedSha = targetInfo.sha256.ifBlank { Prefs.readyApkSha256(appCtx) }
                val readyFile = if (
                    isApkReady(appCtx, targetInfo) &&
                    UpdateActivity.isCachedApkMatching(cachedApk, expectedSha, deleteOnMismatch = true)
                ) {
                    updateInstallState("installing", 100, "Đã tìm thấy gói cài đặt tải sẵn cục bộ v${targetInfo.latest}, bỏ qua tải xuống và cài đặt ngay", targetInfo.latest)
                    cachedApk
                } else {
                    clearReadyApk(appCtx)
                    val downloaded = ApkInstaller.download(
                        appCtx,
                        targetInfo.url,
                        targetInfo.sha256,
                        onSource = { src ->
                            val cur = currentInstallSnapshot()
                            if (cur.state == "downloading") {
                                updateInstallState("downloading", cur.progress, "Đang tải từ $src bản v${targetInfo.latest}…", targetInfo.latest)
                            }
                        },
                        onProgress = { percent ->
                            val pct = if (percent < 0) currentInstallSnapshot().progress else percent.coerceIn(0, 100)
                            val msg = if (percent < 0) "Đang tải v${targetInfo.latest}…" else "Đang tải v${targetInfo.latest} ($pct%)"
                            updateInstallState("downloading", pct, msg, targetInfo.latest)
                        }
                    )
                    if (downloaded != null) {
                        markApkReady(appCtx, targetInfo.latest, targetInfo.sha256.ifBlank { ApkInstaller.lastDownloadSha256 })
                    }
                    downloaded
                }

                if (readyFile == null) {
                    val err = ApkInstaller.lastError.ifBlank { "Tải xuống thất bại, vui lòng kiểm tra mạng của thiết bị rồi thử lại" }
                    updateInstallState("error", 0, err, targetInfo.latest)
                    return@Thread
                }

                val capability = Updater.silentCapability(appCtx)
                if (capability == Updater.SILENT_DEVICE_OWNER || capability == Updater.SILENT_SELF_UPDATE) {
                    val beforeSubmit = updateInstallState("installing", 100, "Đang cài đặt ngầm ở chế độ nền v${targetInfo.latest}…", targetInfo.latest)
                    Prefs.setUpdateInProgress(appCtx, true)
                    val submitted = try { ApkInstaller.install(appCtx, readyFile) } catch (_: Exception) { false }
                    if (submitted) {
                        compareAndUpdateInstallState(beforeSubmit, "installing", 100, "Đã gửi cập nhật ngầm ở chế độ nền v${targetInfo.latest}, dịch vụ sẽ tự khôi phục sau khi cài xong", targetInfo.latest)
                    } else {
                        Prefs.setUpdateInProgress(appCtx, false)
                        val reason = ApkInstaller.lastError.ifBlank { "Gửi phiên cài đặt nền thất bại, vui lòng hoàn tất cài đặt thủ công trên thiết bị" }
                        compareAndUpdateInstallState(beforeSubmit, "error", 100, reason, targetInfo.latest)
                    }
                    return@Thread
                }

                val beforeLaunch = updateInstallState("installing", 100, "Gói cài đặt đã tải xong, đang mở giao diện cài đặt trên thiết bị…", targetInfo.latest)
                GateService.allowInstallPage()
                val launchIntent = Intent(appCtx, UpdateActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    putExtra("payload", Updater.toJson(targetInfo).toString())
                    putExtra("apkPath", readyFile.absolutePath)
                    putExtra("auto", true)
                }
                // Trên MIUI/HyperOS, startActivity từ nền có thể bị ActivityStarterImpl âm thầm bỏ qua mà không ném ngoại lệ (#202),
                // đồng thời phát thông báo cài đặt ưu tiên cao có thể bấm vào để dự phòng; sau khi UpdateActivity mở thành công sẽ tự xóa thông báo này.
                postInstallReadyNotification(appCtx, targetInfo.latest, launchIntent)
                val launched = try {
                    appCtx.startActivity(launchIntent)
                    true
                } catch (e: Exception) {
                    Diag.warn("Update", "remote startActivity(UpdateActivity) blocked: ${e.javaClass.simpleName} ${e.message}")
                    false
                }

                if (launched) {
                    compareAndUpdateInstallState(
                        beforeLaunch,
                        "installing",
                        100,
                        "Gói cài đặt đã tải xong, vui lòng xác nhận cài đặt trên màn hình thiết bị (nếu máy tính bảng Xiaomi/HyperOS không tự bật lên, hãy kéo thanh thông báo và nhấn «Phiên bản mới đã tải xong» để cài tiếp)",
                        targetInfo.latest
                    )
                } else {
                    val fallbackOk = try { ApkInstaller.install(appCtx, readyFile) } catch (_: Exception) { false }
                    if (fallbackOk) {
                        compareAndUpdateInstallState(beforeLaunch, "installing", 100, "Gói cài đặt đã được gửi tới trình cài đặt hệ thống, vui lòng xác nhận cài đặt trên màn hình thiết bị", targetInfo.latest)
                    } else {
                        val reason = ApkInstaller.lastError.ifBlank { "Hệ thống đã chặn mở giao diện cài đặt từ nền, vui lòng kéo thanh thông báo trên thiết bị để nhấn nhắc cập nhật hoặc mở ứng dụng để hoàn tất cài đặt" }
                        compareAndUpdateInstallState(beforeLaunch, "error", 100, reason, targetInfo.latest)
                    }
                }
            } catch (e: Exception) {
                Diag.error("Update", "remote install task failed", e)
                updateInstallState("error", 0, "Cập nhật trực tuyến thất bại: ${e.message ?: e.javaClass.simpleName}", targetInfo.latest)
            }
        }.apply { isDaemon = true }.start()
        return 200 to Updater.status(ctx)
    }

    @Suppress("DEPRECATION")
    internal fun postInstallReadyNotification(ctx: Context, version: String, launchIntent: Intent) {
        try {
            val manager = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (Build.VERSION.SDK_INT >= 26) {
                manager.createNotificationChannel(
                    NotificationChannel(UPDATE_CHANNEL_ID, "Cập nhật phiên bản", NotificationManager.IMPORTANCE_HIGH)
                )
            }
            val pi = PendingIntent.getActivity(
                ctx,
                7,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val builder = if (Build.VERSION.SDK_INT >= 26) {
                Notification.Builder(ctx, UPDATE_CHANNEL_ID)
            } else {
                Notification.Builder(ctx)
            }
            val notification = builder
                .setContentTitle("Phiên bản mới v$version đã tải xong")
                .setContentText("Nhấn để cài đặt cập nhật ngay (ngân hàng câu hỏi và cài đặt sẽ không bị mất)")
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentIntent(pi)
                .setAutoCancel(true)
                .setPriority(Notification.PRIORITY_HIGH)
                .build()
            manager.notify(UPDATE_NOTIFICATION_ID, notification)
        } catch (e: Exception) {
            Diag.warn("Update", "post install notification failed: ${e.javaClass.simpleName}")
        }
    }

    internal fun cancelInstallReadyNotification(ctx: Context) {
        try {
            val manager = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            manager?.cancel(UPDATE_NOTIFICATION_ID)
        } catch (_: Exception) { }
    }
}
