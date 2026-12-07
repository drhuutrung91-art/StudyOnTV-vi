package com.studyontv.tv

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import java.io.File
import java.net.HttpURLConnection
import java.net.URL





object ApkInstaller {

    private fun dir(ctx: Context): File = File(ctx.cacheDir, "updates").apply { mkdirs() }

    fun apkFile(ctx: Context): File = File(dir(ctx), "update.apk")

    
    @Volatile var lastError = ""
        private set

    @Volatile var lastDownloadSha256 = ""
        private set

    /**
     * Media URI gần nhất đã xuất bản ra thư mục công cộng "Downloads" (#206).
     *
     * Khi khác null, [installView] sẽ ưu tiên dùng URI này vì vòng đời của nó thuộc MediaProvider,
     * không bị mất hiệu lực khi tiến trình hiện tại bị kill; nếu null nghĩa là hệ thống không hỗ trợ hoặc xuất bản thất bại, sẽ lùi về provider riêng.
     */
    @Volatile var lastPublicUri: Uri? = null
        private set

    /**
     * Lần [install] gần nhất có thực sự giao thành công qua phiên `PackageInstaller` hay không.
     * Đường dẫn phiên đã có callback từ hệ thống ([UpdateInstallReceiver]), không cần dùng vòng dò versionCode nữa.
     */
    @Volatile var lastInstallUsedSession = false
        private set

    /**
     * Lấy tất cả dấu vân tay chứng chỉ đọc được trong một PackageInfo.
     *
     * Một số ROM TV (thực tế đo trên Xiaomi MiTV / Android 9) khi gọi `getPackageArchiveInfo` chỉ điền `signingInfo`
     * mà không điền `signatures`, còn ở một số phiên bản hệ thống/phương án ký thì `signingCertificateHistory` cũng có thể rỗng;
     * chỉ lấy một trường sẽ nhận nhầm gói cài đặt cùng chữ ký thành "chữ ký không khớp". Ở đây gộp cả hai phía lại.
     */
    @Suppress("DEPRECATION")
    private fun signatures(info: android.content.pm.PackageInfo?): Set<String> {
        if (info == null) return emptySet()
        val out = LinkedHashSet<String>()
        fun add(sigs: Array<android.content.pm.Signature>?) {
            sigs?.forEach { sig ->
                out += java.security.MessageDigest.getInstance("SHA-256")
                    .digest(sig.toByteArray()).joinToString("") { b -> "%02x".format(b) }
            }
        }
        add(info.signatures)
        if (Build.VERSION.SDK_INT >= 28) {
            info.signingInfo?.let { signing ->
                add(signing.apkContentsSigners)
                if (!signing.hasMultipleSigners()) add(signing.signingCertificateHistory)
            }
        }
        return out
    }

    /** Khi một số ROM Android 9/10 không điền chữ ký cho getPackageArchiveInfo, đọc trực tiếp chứng chỉ từ mục JAR của APK để dự phòng */
    private fun jarSignatures(file: File): Set<String> {
        return try {
            java.util.jar.JarFile(file, true).use { jar ->
                val entry = jar.getJarEntry("AndroidManifest.xml") ?: return emptySet()
                jar.getInputStream(entry).use { stream ->
                    val buf = ByteArray(8192)
                    while (stream.read(buf) > 0) { /* Phải đọc hết luồng thì JarEntry.certificates mới được điền */ }
                }
                val certs = entry.certificates ?: return emptySet()
                val md = java.security.MessageDigest.getInstance("SHA-256")
                certs.map { c -> md.digest(c.encoded).joinToString("") { b -> "%02x".format(b) } }.toSet()
            }
        } catch (_: Exception) {
            emptySet()
        }
    }

    /**
     * Chỉ từ chối sớm khi "đọc được và chắc chắn khác nhau".
     *
     * Khi không đọc được chứng chỉ thì không được chặn cập nhật: việc kiểm tra chữ ký thực sự do trình cài đặt hệ thống đảm nhiệm,
     * báo nhầm sẽ khiến mọi bản cập nhật hợp lệ đều không cài được (xem #189).
     */
    internal fun signatureVerdict(mine: Set<String>, theirs: Set<String>): String? {
        if (mine.isEmpty() || theirs.isEmpty()) return null
        return if (mine.intersect(theirs).isEmpty()) "Chữ ký gói cài đặt không khớp với phiên bản hiện tại, đã từ chối" else null
    }

    internal fun validateSignatureSets(mine: Set<String>, theirs: Set<String>): String? =
        signatureVerdict(mine, theirs)

    internal fun checkLocalOnlyBlocked(localOnly: Boolean = LocalOnlyGuard.enabled): String? =
        if (localOnly) "Phiên bản riêng tư cục bộ (EU Local-Only) đã tắt tính năng tải và cài đặt trong ứng dụng" else null

    internal fun validateDownloadedSize(done: Long, contentLength: Long): String? = when {
        done <= 0L -> "Nội dung tải về trống, vui lòng thử lại"
        contentLength > 0L && done != contentLength -> "Tải xuống chưa hoàn tất (đã nhận $done / $contentLength byte), vui lòng thử lại"
        else -> null
    }

    internal fun packageMismatchError(currentPkg: String, archivePkg: String): String? {
        if (archivePkg == currentPkg) return null
        if (currentPkg.endsWith(".debug") && archivePkg == currentPkg.removeSuffix(".debug")) {
            return "Hiện đang dùng bản gỡ lỗi ($currentPkg), không thể nâng cấp trực tuyến bằng bản chính thức ($archivePkg), vui lòng cài đặt trực tiếp file APK chính thức"
        }
        return "Gói cài đặt không khớp với ứng dụng này (hiện tại $currentPkg, gói cài đặt $archivePkg)"
    }

    /** Cùng tên gói, phiên bản cao hơn, chữ ký khớp với bản đang cài (không tác dụng phụ, trả về thông báo lỗi, null là đạt) */
    @Suppress("DEPRECATION")
    private fun validateArchive(ctx: Context, file: File): String? {
        val flags = if (Build.VERSION.SDK_INT >= 28) {
            android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES or android.content.pm.PackageManager.GET_SIGNATURES
        } else {
            android.content.pm.PackageManager.GET_SIGNATURES
        }
        val archive = ctx.packageManager.getPackageArchiveInfo(file.absolutePath, flags) ?: return "Gói cài đặt bị hỏng hoặc không đầy đủ"
        archive.applicationInfo?.let { it.sourceDir = file.absolutePath; it.publicSourceDir = file.absolutePath }
        val current = ctx.packageManager.getPackageInfo(ctx.packageName, flags)
        packageMismatchError(ctx.packageName, archive.packageName.orEmpty())?.let { return it }
        if (archive.versionCode <= current.versionCode) return "Phiên bản gói cài đặt không mới hơn bản hiện tại"
        val mine = signatures(current)
        val theirs = signatures(archive).ifEmpty { jarSignatures(file) }
        if (mine.isEmpty() || theirs.isEmpty()) {
            Diag.warn("Update", "signature info unavailable (installed=${mine.size}, archive=${theirs.size}, sdk=${Build.VERSION.SDK_INT}); deferring to system installer")
        }
        return signatureVerdict(mine, theirs)
    }

    fun alreadyDownloaded(ctx: Context, sizeHint: Long): Boolean {
        val f = apkFile(ctx)
        return f.exists() && (sizeHint <= 0 || f.length() == sizeHint) && validateArchive(ctx, f) == null
    }

    /** Thử lần lượt các URL tải xuống, thành công một nguồn sẽ trả về ngay. */
    fun download(ctx: Context, url: String, sha256: String, onSource: (String) -> Unit, onProgress: (Int) -> Unit): File? {
        checkLocalOnlyBlocked()?.let { lastError = it; return null }
        lastError = ""
        for ((name, candidate) in Updater.downloadCandidates(ctx, url)) {
            onSource(name)
            val file = downloadFrom(ctx, candidate, sha256, onProgress)
            if (file != null) { Prefs.setUpdateLastSource(ctx, name); return file }
            if (lastError.contains("chữ ký", ignoreCase = true) || lastError.contains("xác thực", ignoreCase = true)) android.util.Log.w("StudyOnTV", "Rejected update from $name: $lastError")
        }
        return null
    }

    private fun downloadFrom(ctx: Context, url: String, sha256: String, onProgress: (Int) -> Unit): File? {
        val target = apkFile(ctx)
        val partial = File(dir(ctx), "update.pending.${java.util.UUID.randomUUID()}.apk")
        var conn: HttpURLConnection? = null
        try {
            var currentUrl = URL(url)
            var redirectCode = 0
            var redirectCount = 0
            while (true) {
                conn?.disconnect()
                conn = (currentUrl.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 12000
                    readTimeout = 60000
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", Updater.USER_AGENT)
                    setRequestProperty("Accept", "*/*")
                }
                redirectCode = conn!!.responseCode
                if (redirectCode in listOf(301, 302, 303, 307, 308) && redirectCount++ < 6) {
                    val loc = conn!!.getHeaderField("Location") ?: break
                    val nextUrl = URL(currentUrl, loc)
                    if (nextUrl.protocol !in listOf("http", "https")) {
                        lastError = "Giao thức chuyển hướng không được hỗ trợ: ${nextUrl.protocol}"
                        return null
                    }
                    currentUrl = nextUrl
                    continue
                }
                break
            }
            if (redirectCode !in 200..299) { lastError = "Tải xuống thất bại (HTTP $redirectCode)"; return null }
            val contentType = conn!!.contentType.orEmpty().lowercase(java.util.Locale.US)
            if (contentType.startsWith("text/html") || contentType.startsWith("application/json")) {
                lastError = "Liên kết tải xuống đã hết hạn hoặc trả về trang web ($contentType), vui lòng thử lại"
                Diag.warn("Update", "download rejected non-apk content-type=$contentType url=${currentUrl.host}")
                return null
            }
            val total = conn!!.getHeaderField("Content-Length")?.toLongOrNull() ?: -1L
            val digest = java.security.MessageDigest.getInstance("SHA-256")
            var done = 0L
            conn!!.inputStream.use { input ->
                partial.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    var read: Int
                    var shown = -1
                    var checkedMagic = false
                    while (input.read(buf).also { read = it } > 0) {
                        if (!checkedMagic) {
                            checkedMagic = true
                            // APK chắc chắn bắt đầu bằng magic number ZIP là PK (0x50 0x4B); nếu trả về HTML thì dừng ngay
                            if (read < 2 || buf[0] != 0x50.toByte() || buf[1] != 0x4B.toByte()) {
                                lastError = "Nội dung tải về không phải gói cài đặt APK hợp lệ (có thể liên kết đã hết hạn)"
                                Diag.warn("Update", "download rejected non-zip magic from ${currentUrl.host}")
                                return null
                            }
                        }
                        output.write(buf, 0, read)
                        digest.update(buf, 0, read)
                        done += read
                        val percent = if (total > 0) ((done * 100) / total).toInt() else -1
                        if (percent != shown) { shown = percent; onProgress(percent) }
                    }
                    output.flush()
                }
            }
            validateDownloadedSize(done, total)?.let { lastError = it; return null }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            if (sha256.isNotEmpty() && !actual.equals(sha256, true)) { lastError = "Xác thực gói cài đặt thất bại (SHA-256 không khớp)"; return null }
            validateArchive(ctx, partial)?.let { lastError = it; return null }
            if (target.exists()) target.delete()
            if (!partial.renameTo(target)) { lastError = "Không thể lưu gói cài đặt"; return null }
            lastDownloadSha256 = actual
            onProgress(100)
            return target
        } catch (e: Exception) {
            lastError = "Tải xuống bị gián đoạn: " + (e.message ?: e.javaClass.simpleName).take(80)
            return null
        } finally {
            partial.delete()
            conn?.disconnect()
        }
    }

    fun install(ctx: Context, file: File): Boolean {
        checkLocalOnlyBlocked()?.let { lastError = it; return false }
        lastError = ""
        lastInstallUsedSession = false
        Prefs.setUpdateInstallError(ctx, "")
        if (!file.exists() || !file.isFile || file.length() <= 0L) {
            lastError = "Gói cài đặt không tồn tại hoặc bị hỏng, vui lòng tải lại"
            return false
        }
        if (!canInstall(ctx)) {
            // Từ Android 8 trở đi, quyền "Cài đặt ứng dụng không xác định" được cấp theo từng ứng dụng; chưa bật thì mở trình cài đặt cũng thất bại nên báo rõ trước
            lastError = "Hệ thống chưa cho phép «Học Trước Xem Sau» cài đặt ứng dụng"
            Diag.warn("Install", "canRequestPackageInstalls=false, install not started")
            return false
        }
        GateService.allowInstallPage()
        // #206: Trước khi bàn giao, xuất bản gói vào thư mục công cộng "Downloads" để lấy URI không phụ thuộc vào việc tiến trình này còn sống.
        // TV Xiaomi sẽ dừng ứng dụng này sau vài chục mili-giây kể từ startActivity; quyền URI tạm thời gắn với UID
        // sẽ bị system_server thu hồi đồng bộ, khiến trình cài đặt không đọc được tệp và bị crash -> người dùng thấy lỗi kiểm tra gói.
        // Bước này thất bại cũng không sao, phía sau vẫn có thể lùi về provider riêng, chỉ là mất lớp bảo vệ này.
        lastPublicUri = if (ApkExporter.supportsPublicDownloads()) {
            ApkExporter.publishToDownloads(ctx, file, archiveVersionName(ctx, file))
        } else null
        // Android 9 trở xuống không có MediaStore.Downloads (ghi ngoài cần WRITE_EXTERNAL_STORAGE), còn provider riêng dễ bị thu hồi URI khi TV tắt tiến trình (#220).
        // Phiên PackageInstaller chép APK vào thư mục tạm của hệ thống nên không cần quyền lưu trữ và không sợ mất quyền URI khi app bị dừng.
        if (usesSessionInstall()) {
            if (installSession(ctx, file)) { lastInstallUsedSession = true; return true }
            return installView(ctx, file)
        }
        if (confirmInstallActivityAvailable(ctx) && installSession(ctx, file)) {
            lastInstallUsedSession = true
            return true
        }
        return installView(ctx, file)
    }

    /** Android 9 trở xuống ưu tiên cài qua phiên PackageInstaller thay vì MediaStore/FileProvider (#220). */
    internal fun usesSessionInstall(sdk: Int = Build.VERSION.SDK_INT): Boolean =
        !ApkExporter.supportsPublicDownloads(sdk)

    @Suppress("DEPRECATION")
    private fun archiveVersionName(ctx: Context, file: File): String =
        try {
            ctx.packageManager.getPackageArchiveInfo(file.absolutePath, 0)?.versionName.orEmpty()
                .ifEmpty { Updater.currentVersion(ctx) }
        } catch (_: Exception) {
            ""
        }

    /**
     * Phiên commit sẽ khiến hệ thống force-stop ứng dụng hiện tại; khi ROM thiếu trang xác nhận CONFIRM_INSTALL,
     * nếu sau đó mới lùi về ACTION_VIEW thì quyền tạm của provider đã bị xóa theo force-stop (#201).
     * Do đó trước khi commit cần xác nhận hệ thống có thể hiển thị trang xác nhận; nếu dò gặp ngoại lệ thì đi thẳng ACTION_VIEW, ít nhất không commit phiên trước.
     */
    internal fun confirmProbeResult(resolve: () -> Boolean): Boolean = try {
        resolve()
    } catch (_: Exception) {
        false
    }

    private fun confirmInstallActivityAvailable(ctx: Context): Boolean = confirmProbeResult {
        ctx.packageManager.resolveActivity(Intent(ACTION_CONFIRM_INSTALL), android.content.pm.PackageManager.MATCH_SYSTEM_ONLY) != null
    }

    /** Android 8+ cần bật "Cho phép cài đặt ứng dụng không xác định"; Device Owner hoặc phiên bản cũ hơn cho qua trực tiếp */
    fun canInstall(ctx: Context): Boolean = try {
        UninstallGuard.owner(ctx) || Build.VERSION.SDK_INT < Build.VERSION_CODES.O || ctx.packageManager.canRequestPackageInstalls()
    } catch (_: Exception) { true }

    /** Trang cài đặt hệ thống "Cho phép cài đặt ứng dụng không xác định"; mỗi hãng TV có đường dẫn khác nhau, thất bại thì lùi về trang chi tiết ứng dụng */
    fun permissionIntent(ctx: Context): Intent {
        val direct = Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
            .setData(Uri.parse("package:" + ctx.packageName))
        if (ctx.packageManager.resolveActivity(direct, 0) != null) return direct
        return Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            .setData(Uri.parse("package:" + ctx.packageName))
    }

    /**
     * Ưu tiên dùng phiên PackageInstaller: kết quả cài đặt sẽ callback về [UpdateInstallReceiver], nguyên nhân lỗi có thể ghi vào log và bảng điều khiển.
     * Một số ít TV tùy biến có PackageInstaller lỗi (ném ngoại lệ khi tạo phiên), khi đó lùi về ACTION_VIEW giao cho trình cài đặt hệ thống.
     */
    private fun installSession(ctx: Context, file: File): Boolean {
        var sessionId = -1
        val installer = ctx.packageManager.packageInstaller
        try {
            val params = android.content.pm.PackageInstaller.SessionParams(
                android.content.pm.PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            params.setAppPackageName(ctx.packageName)
            params.setSize(file.length())
            if (Build.VERSION.SDK_INT >= 31) {
                params.setRequireUserAction(android.content.pm.PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
            sessionId = installer.createSession(params)
            installer.openSession(sessionId).use { session ->
                file.inputStream().use { input ->
                    session.openWrite("base.apk", 0, file.length()).use { output ->
                        input.copyTo(output, 64 * 1024)
                        session.fsync(output)
                    }
                }
                val intent = Intent(ctx, UpdateInstallReceiver::class.java)
                    .setAction(ACTION_INSTALL_RESULT)
                val flags = if (Build.VERSION.SDK_INT >= 31)
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_MUTABLE
                else android.app.PendingIntent.FLAG_UPDATE_CURRENT
                val pending = android.app.PendingIntent.getBroadcast(ctx, sessionId, intent, flags)
                session.commit(pending.intentSender)
            }
            Diag.info("Install", "install session committed size=${file.length()} api=${Build.VERSION.SDK_INT}")
            return true
        } catch (e: Exception) {
            if (sessionId >= 0) try { installer.abandonSession(sessionId) } catch (_: Exception) { }
            Diag.warn("Install", "session install failed, falling back to ACTION_VIEW: ${e.javaClass.simpleName} ${e.message}")
            lastError = "Phiên cài đặt thất bại: " + (e.message ?: e.javaClass.simpleName).take(80)
            return false
        }
    }

    /** Khi phiên cài đặt không thông (ví dụ TV chặn mở trang xác nhận từ nền) thì lùi về trình cài đặt hệ thống */
    fun fallbackToView(ctx: Context): Boolean {
        checkLocalOnlyBlocked()?.let { lastError = it; return false }
        val file = apkFile(ctx)
        if (!file.exists()) { lastError = "Gói cài đặt đã bị mất, vui lòng tải lại"; return false }
        return installView(ctx, file)
    }

    /** Android 5/6 (SDK < 24) đi qua file:// sẽ bị lỗi quyền 0700 ở cacheDir (#227); ưu tiên chép sang externalCacheDir */
    private fun legacyReadableFile(ctx: Context, file: File): File {
        val extDir = try { ctx.externalCacheDir } catch (_: Exception) { null }
        if (extDir != null && (extDir.exists() || extDir.mkdirs())) {
            val shared = File(extDir, "studyontv-update.apk")
            val copied = runCatching {
                file.inputStream().use { input ->
                    shared.outputStream().use { output -> input.copyTo(output, 64 * 1024) }
                }
                shared.setReadable(true, false)
                shared.length() == file.length()
            }.getOrDefault(false)
            if (copied) return shared
        }
        runCatching {
            ctx.cacheDir.setExecutable(true, false)
            file.parentFile?.setExecutable(true, false)
            file.setReadable(true, false)
        }
        return file
    }

    /** Luồng cũ: giao gói cài đặt cho trình cài đặt hệ thống. Không có callback kết quả cài đặt, chỉ đảm bảo "đã gọi mở" */
    private fun installView(ctx: Context, file: File): Boolean {
        return try {
            val public = lastPublicUri
            val uri: Uri = public ?: if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                ApkProvider.uriFor(ctx, file)
            } else {
                Uri.fromFile(legacyReadableFile(ctx, file))
            }
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            // Khi gọi từ UpdateActivity không gắn NEW_TASK để trình cài đặt ở cùng task, tránh TV Xiaomi dọn ứng dụng ngay lập tức.
            if (ctx !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(intent)
            lastError = ""
            Diag.info("Install", "ACTION_VIEW installer started, uri=${if (public != null) "public-downloads" else "private-provider"}")
            true
        } catch (e: Exception) {
            lastError = "TV này không có trình cài đặt khả dụng, vui lòng dùng «Tải thủ công» để cài trên TV"
            Diag.error("Install", "no installer activity", e)
            false
        }
    }

    const val ACTION_INSTALL_RESULT = "com.studyontv.tv.INSTALL_RESULT"

    // PackageInstaller.ACTION_CONFIRM_INSTALL là API ẩn của hệ thống, ở đây dò theo chuỗi action cố định trong mã nguồn Android
    private const val ACTION_CONFIRM_INSTALL = "android.content.pm.action.CONFIRM_INSTALL"
}
