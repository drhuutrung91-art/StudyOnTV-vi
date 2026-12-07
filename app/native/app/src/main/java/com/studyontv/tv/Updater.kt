package com.studyontv.tv

import android.content.Context
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject

/**
 * Kiểm tra phiên bản cho bản Việt hóa (`drhuutrung91-art/StudyOnTV-vi`).
 * Không gọi Pgyer hay repo gốc tiếng Trung; tôn trọng `LocalOnlyGuard`.
 */
object Updater {
    const val OWNER_REPO = "drhuutrung91-art/StudyOnTV-vi"
    const val RELEASES_FALLBACK_URL = "https://github.com/$OWNER_REPO/releases/latest"
    const val USER_AGENT = "Mozilla/5.0 (Linux; Android 5.0; StudyOnTV) AppleWebKit/537.36 StudyOnTV-Updater"
    val DEFAULT_MIRRORS = emptyList<String>()
    private const val CACHE_MS = 6L * 60 * 60 * 1000

    data class Info(
        val latest: String,
        val current: String,
        val force: Boolean,
        val notes: String,
        val url: String,
        val sha256: String = "",
        val source: String = ""
    )

    fun api(ctx: Context): String = Prefs.updateApi(ctx)

    fun mirrors(ctx: Context): List<String> {
        val saved = Prefs.updateMirrors(ctx) ?: return DEFAULT_MIRRORS
        return saved.split('\n', ',', ' ').map { it.trim() }.filter { it.startsWith("https://") }
            .map { if (it.endsWith("/")) it else "$it/" }.distinct()
    }

    /** Danh sách địa chỉ tải APK khả dụng */
    fun downloadCandidates(ctx: Context, url: String): List<Pair<String, String>> =
        listOf("GitHub Release" to url)

    fun check(ctx: Context, forceRefresh: Boolean = false, onResult: (Info?) -> Unit) {
        if (LocalOnlyGuard.enabled) {
            onResult(null)
            return
        }
        val cachedAt = Prefs.updateCheckedAt(ctx)
        val cached = cachedInfo(ctx)
        if (!forceRefresh && cached != null && System.currentTimeMillis() - cachedAt < CACHE_MS) {
            preDownloadIfNeeded(ctx, cached)
            onResult(cached)
            return
        }
        Thread { onResult(checkNow(ctx).first) }.apply { isDaemon = true }.start()
    }

    private val checkingFlag = java.util.concurrent.atomic.AtomicBoolean(false)
    val checking: Boolean get() = checkingFlag.get()

    /** Snapshot máy trạng thái an toàn luồng cho tính năng cập nhật trực tuyến một chạm từ Web (ST-603 / #184 / #225). */
    data class InstallSnapshot(
        val state: String = "idle",      // "idle" | "downloading" | "installing" | "error"
        val progress: Int = 0,           // 0..100
        val message: String = "",
        val version: String = "",
        val updatedAtMs: Long = 0L,
        val waitingUser: Boolean = false
    )

    internal const val INSTALLING_TTL_MS = 60_000L
    internal const val CONFIRM_TTL_MS = 15 * 60 * 1000L
    internal const val HANDOFF_RESTORE_GRACE_MS = 3 * 60 * 1000L
    internal const val INSTALLING_RETRY_COOLDOWN_MS = 15_000L

    const val SILENT_DEVICE_OWNER = "device_owner"
    const val SILENT_SELF_UPDATE = "self_update"
    const val SILENT_CONFIRM = "confirm"

    /**
     * Đánh giá khả năng cập nhật im lặng hợp chuẩn chính thức của thiết bị hiện tại (ST-607):
     * Device Owner -> "device_owner"; Android 12+ và cài cùng nguồn -> "self_update"; còn lại -> "confirm".
     */
    internal fun resolveSilentCapability(
        isDeviceOwner: Boolean,
        sdkInt: Int,
        installerPackage: String?,
        ownPackage: String
    ): String = when {
        isDeviceOwner -> SILENT_DEVICE_OWNER
        sdkInt >= 31 && ownPackage.isNotBlank() && installerPackage == ownPackage -> SILENT_SELF_UPDATE
        else -> SILENT_CONFIRM
    }

    fun silentCapability(ctx: Context): String {
        val isOwner = try { UninstallGuard.owner(ctx) } catch (_: Exception) { false }
        val ownPkg = try { ctx.packageName.orEmpty() } catch (_: Exception) { "" }
        val installerPkg = if (Build.VERSION.SDK_INT >= 30 && ownPkg.isNotEmpty()) {
            try {
                ctx.packageManager.getInstallSourceInfo(ownPkg).installingPackageName
            } catch (_: Exception) {
                null
            }
        } else null
        return resolveSilentCapability(isOwner, Build.VERSION.SDK_INT, installerPkg, ownPkg)
    }

    internal fun checkApkReady(
        fileExists: Boolean,
        fileLength: Long,
        expectedVersion: String,
        expectedSha256: String,
        savedVersion: String,
        savedSha256: String
    ): Boolean = UpdateDownload.checkApkReady(fileExists, fileLength, expectedVersion, expectedSha256, savedVersion, savedSha256)

    fun isApkReady(ctx: Context, info: Info?): Boolean = UpdateDownload.isApkReady(ctx, info)
    internal fun markApkReady(ctx: Context, version: String, sha256: String) = UpdateDownload.markApkReady(ctx, version, sha256)
    internal fun clearReadyApk(ctx: Context) = UpdateDownload.clearReadyApk(ctx)
    internal fun resolveAutoDownloadSetting(requested: Boolean, localOnly: Boolean): Boolean =
        UpdateDownload.resolveAutoDownloadSetting(requested, localOnly)
    internal fun shouldPreDownload(localOnly: Boolean, autoDownload: Boolean, newerInfo: Info?, apkReady: Boolean): Boolean =
        UpdateDownload.shouldPreDownload(localOnly, autoDownload, newerInfo, apkReady)
    internal fun shouldPromptOnDevice(autoDownload: Boolean, apkReady: Boolean, force: Boolean): Boolean =
        UpdateDownload.shouldPromptOnDevice(autoDownload, apkReady, force)
    internal fun canRetryPreDownload(lastAttemptMs: Long, lastVersion: String, targetVersion: String, nowMs: Long): Boolean =
        UpdateDownload.canRetryPreDownload(lastAttemptMs, lastVersion, targetVersion, nowMs)
    fun addApkReadyListener(listener: (Info) -> Unit) = UpdateDownload.addApkReadyListener(listener)
    fun removeApkReadyListener(listener: (Info) -> Unit) = UpdateDownload.removeApkReadyListener(listener)

    internal fun currentInstallSnapshot(nowMs: Long = System.currentTimeMillis()): InstallSnapshot =
        UpdateDownload.currentInstallSnapshot(nowMs)
    internal fun resetInstallState() = UpdateDownload.resetInstallState()
    internal fun restoreInstallState(ctx: Context) = UpdateDownload.restoreInstallState(ctx)
    internal fun updateInstallState(
        state: String,
        progress: Int,
        message: String,
        version: String,
        nowMs: Long = System.currentTimeMillis(),
        waitingUser: Boolean = false
    ): InstallSnapshot = UpdateDownload.updateInstallState(state, progress, message, version, nowMs, waitingUser)
    internal fun compareAndUpdateInstallState(
        expected: InstallSnapshot,
        state: String,
        progress: Int,
        message: String,
        version: String,
        nowMs: Long = System.currentTimeMillis(),
        waitingUser: Boolean = false
    ): Boolean = UpdateDownload.compareAndUpdateInstallState(expected, state, progress, message, version, nowMs, waitingUser)
    internal fun onInstallPendingUserAction(nowMs: Long = System.currentTimeMillis(), version: String = "") =
        UpdateDownload.onInstallPendingUserAction(nowMs, version)
    internal fun onInstallResult(success: Boolean, message: String = "", nowMs: Long = System.currentTimeMillis()) =
        UpdateDownload.onInstallResult(success, message, nowMs)
    internal fun validateRemoteInstallPrecondition(localOnly: Boolean, newerInfo: Info?): Pair<Int, String>? =
        UpdateDownload.validateRemoteInstallPrecondition(localOnly, newerInfo)
    internal fun tryBeginInstall(
        version: String,
        nowMs: Long = System.currentTimeMillis(),
        message: String = "Đang chuẩn bị tải xuống v$version…"
    ): Boolean = UpdateDownload.tryBeginInstall(version, nowMs, message)
    fun preDownloadIfNeeded(ctx: Context, info: Info?, forceRetry: Boolean = false) =
        UpdateDownload.preDownloadIfNeeded(ctx, info, forceRetry)
    internal fun appendInstallStatus(target: JSONObject, snap: InstallSnapshot = currentInstallSnapshot()): JSONObject =
        UpdateDownload.appendInstallStatus(target, snap)
    fun startRemoteInstall(ctx: Context): Pair<Int, JSONObject> = UpdateDownload.startRemoteInstall(ctx)

    /** "Kiểm tra ngay" từ bảng quản trị: chạy nền, bảng điều khiển poll status() (không được khóa lock kẻo bị chờ lượt kiểm tra đang chạy) */
    fun startCheck(ctx: Context) {
        if (LocalOnlyGuard.enabled) return
        if (!checkingFlag.compareAndSet(false, true)) return
        Thread { try { checkNow(ctx) } finally { checkingFlag.set(false) } }.apply { isDaemon = true }.start()
    }

    /** Kiểm tra đồng bộ; trả về kết quả và lịch sử thử từng nguồn (để hiển thị trên bảng quản trị) */
    @Synchronized
    fun checkNow(ctx: Context): Pair<Info?, JSONArray> {
        val log = JSONArray()
        if (LocalOnlyGuard.enabled) {
            log.put(JSONObject().put("source", "LocalOnly").put("ok", false).put("ms", 0)
                .put("message", "Phiên bản riêng tư cục bộ (EU Local-Only) đã tắt cập nhật trực tuyến"))
            Prefs.setUpdateInfo(ctx, "")
            Prefs.setUpdateCheckedAt(ctx, System.currentTimeMillis())
            Prefs.setUpdateLog(ctx, JSONObject().put("at", System.currentTimeMillis()).put("items", log).toString())
            return null to log
        }
        UpdateDownload.cleanupObsoleteApk(ctx)
        // Bản Việt hóa tắt tự động kiểm tra/tải bản cập nhật Pgyer tiếng Trung từ repo gốc
        log.put(JSONObject().put("source", "StudyOnTV-vi").put("ok", true).put("ms", 0)
            .put("message", "Bản Việt hóa chỉ cập nhật thủ công từ repo StudyOnTV-vi"))
        Prefs.setUpdateInfo(ctx, "")
        Prefs.setUpdateCheckedAt(ctx, System.currentTimeMillis())
        Prefs.setUpdateLog(ctx, JSONObject().put("at", System.currentTimeMillis()).put("items", log).toString())
        return null to log
    }

    fun toJson(info: Info): JSONObject = JSONObject()
        .put("latest", info.latest).put("current", info.current).put("force", info.force)
        .put("notes", info.notes).put("url", info.url).put("sha256", info.sha256).put("source", info.source)

    internal fun effectiveCachedInfo(cached: Info?, localOnly: Boolean): Info? = if (localOnly) null else cached

    fun cachedInfo(ctx: Context): Info? {
        if (LocalOnlyGuard.enabled) return null
        val raw = Prefs.updateInfo(ctx)
        if (raw.isEmpty()) return null
        return try {
            val o = JSONObject(raw)
            Info(o.optString("latest"), o.optString("current"), o.optBoolean("force"),
                o.optString("notes"), o.optString("url"), o.optString("sha256"), o.optString("source"))
        } catch (_: Exception) {
            null
        }
    }

    /**
     * So sánh phiên bản từ xa có mới hơn phiên bản cục bộ hay không (theo chuẩn SemVer):
     * Phân tách riêng phần số phiên bản chính `[major, minor, patch]` và hậu tố tiền phát hành để đảm bảo bản chính thức cao hơn bản thử nghiệm cùng số.
     */
    fun isNewer(latest: String, current: String): Boolean {
        val remoteClean = latest.trim().removePrefix("v").removePrefix("V").substringBefore('+')
        val localClean = current.trim().removePrefix("v").removePrefix("V").substringBefore('+')
        if (remoteClean.isEmpty()) return false
        val remoteCore = remoteClean.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        val localCore = localClean.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(remoteCore.size, localCore.size)) {
            val x = remoteCore.getOrElse(i) { 0 }
            val y = localCore.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        val remotePre = remoteClean.substringAfter('-', "")
        val localPre = localClean.substringAfter('-', "")
        if (remotePre.isEmpty() && localPre.isEmpty()) return false
        if (remotePre.isEmpty() && localPre.isNotEmpty()) return true
        if (remotePre.isNotEmpty() && localPre.isEmpty()) return false
        val rParts = remotePre.split('.', '-')
        val lParts = localPre.split('.', '-')
        for (i in 0 until minOf(rParts.size, lParts.size)) {
            val rp = rParts[i]
            val lp = lParts[i]
            if (rp == lp) continue
            val rn = rp.toIntOrNull()
            val ln = lp.toIntOrNull()
            return when {
                rn != null && ln != null -> rn > ln
                rn != null -> false
                ln != null -> true
                else -> rp > lp
            }
        }
        return rParts.size > lParts.size
    }

    fun currentVersion(ctx: Context): String =
        try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "0.0.0" } catch (_: Exception) { "0.0.0" }

    fun currentVersionCode(ctx: Context): Int = try {
        val info = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode.toInt() else @Suppress("DEPRECATION") info.versionCode
    } catch (_: Exception) { 0 }

    fun newerThanCurrent(ctx: Context, info: Info?): Info? =
        if (info != null && isNewer(info.latest, currentVersion(ctx))) info else null

    /** Dành cho bảng quản trị: trạng thái hiện tại */
    fun status(ctx: Context): JSONObject {
        val info = effectiveCachedInfo(cachedInfo(ctx), LocalOnlyGuard.enabled)
        val hasUpdate = newerThanCurrent(ctx, info) != null
        val snap = currentInstallSnapshot().let { cur ->
            val targetInstalled = cur.version.isNotBlank() && !isNewer(cur.version, currentVersion(ctx))
            val staleWithoutTarget = !hasUpdate && cur.version.isBlank()
            if (cur.state != "idle" && (targetInstalled || staleWithoutTarget)) {
                resetInstallState()
                InstallSnapshot()
            } else cur
        }
        val autoDownload = resolveAutoDownloadSetting(Prefs.autoDownloadUpdate(ctx), LocalOnlyGuard.enabled)
        val apkReady = hasUpdate && isApkReady(ctx, info)
        val downloadedVersion = if (apkReady) info?.latest.orEmpty() else ""
        val log = try { JSONObject(Prefs.updateLog(ctx)) } catch (_: Exception) { JSONObject() }
        return appendInstallStatus(
            JSONObject().put("current", currentVersion(ctx))
                .put("latest", info?.latest ?: "").put("hasUpdate", hasUpdate)
                .put("notes", info?.notes ?: "").put("source", info?.source ?: "")
                .put("url", info?.url ?: "")
                .put("checkedAt", Prefs.updateCheckedAt(ctx)).put("checking", checking)
                .put("logAt", log.optLong("at"))
                .put("api", api(ctx)).put("mirrors", JSONArray(mirrors(ctx))).put("defaultMirrors", JSONArray(DEFAULT_MIRRORS))
                .put("lastDownloadSource", Prefs.updateLastSource(ctx))
                .put("canInstall", ApkInstaller.canInstall(ctx))
                .put("installError", Prefs.updateInstallError(ctx))
                .put("autoDownload", autoDownload)
                .put("apkReady", apkReady)
                .put("downloadedVersion", downloadedVersion)
                .put("silentCapability", silentCapability(ctx))
                .put("log", log.optJSONArray("items") ?: JSONArray()),
            snap
        )
    }

    fun saveSettings(ctx: Context, input: JSONObject): JSONObject {
        if (input.has("api")) {
            val api = input.optString("api").trim()
            require(api.isEmpty() || api.startsWith("https://")) { "Địa chỉ cập nhật tùy chỉnh phải bắt đầu bằng https://" }
            Prefs.setUpdateApi(ctx, api)
        }
        if (input.has("mirrors")) {
            val raw = input.get("mirrors")
            val list = if (raw is JSONArray) (0 until raw.length()).map { raw.optString(it) } else raw.toString().split('\n', ',')
            val clean = list.map { it.trim() }.filter { it.isNotEmpty() }
            clean.forEach { require(it.startsWith("https://")) { "Địa chỉ máy chủ nhân bản phải bắt đầu bằng https://: $it" } }
            require(clean.size <= 10) { "Tối đa 10 máy chủ nhân bản" }
            Prefs.setUpdateMirrors(ctx, if (input.optBoolean("resetMirrors")) null else clean.joinToString("\n"))
        }
        if (input.has("autoDownload")) {
            val effective = resolveAutoDownloadSetting(input.optBoolean("autoDownload", false), LocalOnlyGuard.enabled)
            Prefs.setAutoDownloadUpdate(ctx, effective)
            if (effective) {
                preDownloadIfNeeded(ctx, cachedInfo(ctx), forceRetry = true)
            }
        }
        if (input.has("api") || input.has("mirrors")) {
            Prefs.setUpdateCheckedAt(ctx, 0)
        }
        return status(ctx)
    }
}
