package com.studyontv.tv

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject





class UpdateActivity : Activity() {
    private var force = false
    private var sha256 = ""
    private var targetVersion = ""
    private var preDownloadedApkPath = ""
    private var downloadUrl = ""
    private var progressBar: android.widget.ProgressBar? = null
    private lateinit var status: TextView
    private var goButton: TextView? = null
    @Volatile private var installHandedOff = false
    /** Số thế hệ dò sau khi bàn giao, tự tăng khi onDestroy / bắt đầu lượt cài mới để vô hiệu hóa luồng dò cũ */
    private var probeToken = 0
    private var probeDeadline = 0L
    private var autoRetried = false
    private val ui = android.os.Handler(android.os.Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        UpdateDownload.attach(this)
        UpdateDownload.cancelInstallReadyNotification(this)
        if (LocalOnlyGuard.enabled) {
            finish()
            return
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        immersive()

        val data = try {
            JSONObject(intent.getStringExtra("payload") ?: "{}")
        } catch (e: Exception) {
            JSONObject()
        }
        val latest = data.optString("latest", "")
        targetVersion = latest
        val current = data.optString("current", Updater.currentVersion(this))
        val notes = data.optString("notes", "")
            .lineSequence()
            .filter { !it.contains("[force]", true) && it.isNotBlank() }
            .joinToString("\n")
        val url = data.optString("url", "")
        downloadUrl = url
        force = data.optBoolean("force", false)
        sha256 = data.optString("sha256", "")
        preDownloadedApkPath = intent.getStringExtra("apkPath").orEmpty().trim()

        val palette = TvUi.palette(this)
        val tv = DeviceBridge.isTv(this)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(if (tv) 32 else 20), dp(if (tv) 44 else 28), dp(if (tv) 32 else 20), dp(30))
        }
        val preReady = preDownloadedApkPath.isNotEmpty()
        content.addView(TvUi.text(this, if (tv) "Học Trước Xem Sau · TV" else "Học Trước Xem Sau", 14f, palette.text3))
        content.addView(TvUi.text(this, if (preReady) "Phiên bản mới đã tải xong" else "Phát hiện phiên bản mới", 15f, palette.text2).apply {
            setPadding(0, dp(18), 0, 0)
        })
        content.addView(TvUi.text(this, "v$latest", if (tv) 46f else 38f, palette.text, true).apply {
            setPadding(0, dp(2), 0, 0)
        })
        content.addView(TvUi.text(this, "Hiện tại v$current" + if (force) " · Cần cập nhật để tiếp tục" else "", 14f, palette.text3).apply {
            setPadding(0, dp(6), 0, dp(22))
        })

        if (notes.isNotEmpty()) {
            content.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(22), dp(18), dp(22), dp(18))
                background = solid(palette.surface, 20)
                addView(TvUi.text(context, "Nội dung cập nhật", 12f, palette.text3))
                val note = TvUi.text(context, notes, if (tv) 17f else 15f, palette.text).apply {
                    setLineSpacing(dp(7).toFloat(), 1.12f)
                    setPadding(0, dp(8), 0, 0)
                }
                val scroll = ScrollView(context).apply { addView(note) }
                addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(if (tv) 200 else 150)))
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(10); bottomMargin = dp(24)
            })
        }

        val progress = android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressTintList = android.content.res.ColorStateList.valueOf(palette.text)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(palette.surface2)
            visibility = View.GONE
        }
        content.addView(progress, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(5)).apply { bottomMargin = dp(14) })
        progressBar = progress

        val buttons = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        lateinit var go: android.widget.Button
        go = TvUi.button(this, "Cập nhật ngay", true) {
            autoRetried = false   // Khi người dùng chủ động thử lại, cấp lại một lần cơ hội tự động cài bù
            startUpdate(url, go, progress)
        }
        go.textSize = if (tv) 21f else 18f
        goButton = go
        refreshPrimaryButtonLabel(go)
        buttons.addView(go, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(if (tv) 62 else 54)))

        val secondary = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        if (!force) {
            secondary.addView(TvUi.button(this, "Để sau") { finish() },
                LinearLayout.LayoutParams(0, dp(if (tv) 52 else 48), 1f))
        }
        secondary.addView(TvUi.button(this, "Tải thủ công") {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Updater.RELEASES_FALLBACK_URL)))
            } catch (e: Exception) {
                status.text = "Thiết bị này không có trình duyệt khả dụng, vui lòng dùng điện thoại hoặc máy tính truy cập " + Updater.RELEASES_FALLBACK_URL
                Diag.error("Update", "cannot open manual download page", e)
            }
        }, LinearLayout.LayoutParams(0, dp(if (tv) 52 else 48), 1f).apply {
            leftMargin = if (force) 0 else dp(12)
        })
        buttons.addView(secondary, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })
        content.addView(buttons, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        status = TvUi.text(
            this,
            if (preReady) "Gói cài đặt đã tải xong, cài đè sẽ không làm mất ngân hàng câu hỏi và cài đặt" else "Tải về và cài đè, ngân hàng câu hỏi và cài đặt sẽ không bị mất",
            12f,
            palette.text3
        ).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(14), 0, 0)
        }
        content.addView(status)

        val scroll = ScrollView(this).apply { isFillViewport = true; setBackgroundColor(palette.bg) }
        scroll.addView(content, android.widget.FrameLayout.LayoutParams(
            if (tv) dp(720) else android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
            android.widget.FrameLayout.LayoutParams.WRAP_CONTENT
        ).apply { gravity = Gravity.CENTER_HORIZONTAL })
        setContentView(scroll)
        if (url.isEmpty() && preDownloadedApkPath.isEmpty()) go.isEnabled = false
        go.requestFocus()
        if (intent.getBooleanExtra("auto", false) && (url.isNotEmpty() || preDownloadedApkPath.isNotEmpty())) {
            go.post { startUpdate(url, go, progress) }
        }
    }

    override fun onResume() {
        super.onResume()
        if (!::status.isInitialized) return
        val error = Prefs.updateInstallError(this)
        if (error.isNotEmpty()) {
            installHandedOff = false
            Prefs.setUpdateInProgress(this, false)
            Updater.updateInstallState("error", 100, error, targetVersion)
            status.text = "$error. Bạn có thể nhấn «Cập nhật ngay» để thử lại, hoặc dùng «Tải thủ công» để cài."
            goButton?.isEnabled = true
            goButton?.text = "Thử cài lại"
        } else if (!ApkInstaller.canInstall(this)) {
            goButton?.text = "Đi tới cho phép cài đặt"
            status.text = "Hệ thống TV này mặc định chặn ứng dụng tự cài bản cập nhật, cần cho phép «Học Trước Xem Sau» cài đặt ứng dụng trước"
        } else if (installHandedOff) {
            // Quay lại tiền cảnh sau khi bàn giao: khi cài thành công hệ thống sẽ thay thế và dừng tiến trình này trước; chạy được tới đây cơ bản nghĩa là
            // "người dùng đã hủy trang xác nhận" hoặc "hệ thống làm rơi lượt cài này". Ở đây không bật lại nút ngay lập tức
            // (sẽ xung đột với lần tự động thử lại của luồng dò), chỉ rút ngắn thời hạn phán đoán sớm hơn vài giây,
            // giao hết cho onHandoffTimeout quyết định thử lại hay hướng dẫn cài thủ công.
            val target = System.currentTimeMillis() + HANDOFF_RESUME_GRACE_MS
            if (probeDeadline <= 0L || target < probeDeadline) probeDeadline = target
            status.text = "Đang chờ hệ thống hoàn tất cài đặt…"
        } else if (goButton?.text?.toString() == "Đi tới cho phép cài đặt") {
            goButton?.let { refreshPrimaryButtonLabel(it) }
            status.text = "Tải về và cài đè, ngân hàng câu hỏi và cài đặt sẽ không bị mất"
        }
    }

    override fun onDestroy() {
        probeToken++   // Vô hiệu hóa các tác vụ dò đang nằm trong hàng đợi
        if (!installHandedOff) {
            Prefs.setUpdateInProgress(this, false)
            if (Updater.currentInstallSnapshot().state == "installing") {
                Updater.resetInstallState()
            }
        }
        super.onDestroy()
    }

    @Synchronized
    private fun resolvePreDownloadedApk(): java.io.File? {
        val path = preDownloadedApkPath
        if (path.isEmpty()) return null
        val file = java.io.File(path)
        return if (file.exists() && file.isFile && isCachedApkMatching(file, sha256, deleteOnMismatch = false)) file else null
    }

    @Synchronized
    private fun hasValidCachedApk(): Boolean {
        if (resolvePreDownloadedApk() != null) return true
        val ready = ApkInstaller.apkFile(this)
        if (!ApkInstaller.alreadyDownloaded(this, 0)) return false
        return isCachedApkMatching(ready, sha256, deleteOnMismatch = true)
    }

    private fun refreshPrimaryButtonLabel(button: TextView) {
        Thread {
            val downloaded = try { hasValidCachedApk() } catch (_: Exception) { false }
            runOnUiThread {
                if (!isFinishing && button.isEnabled && (button.text == "Cập nhật ngay" || button.text == "Đi tới cho phép cài đặt" || button.text == "Đang cài đặt…")) {
                    button.text = if (downloaded) "Cài đặt ngay" else "Cập nhật ngay"
                }
            }
        }.apply { isDaemon = true }.start()
    }

    private fun label(text: String, size: Float, color: Int, bottomMarginDp: Int,
                      gravity: Int = Gravity.CENTER_HORIZONTAL): TextView {
        val v = TextView(this)
        v.text = text
        v.setTextColor(color)
        v.textSize = size
        v.gravity = gravity
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        lp.bottomMargin = dp(bottomMarginDp)
        v.layoutParams = lp
        return v
    }

    
    /**
     * Bắt đầu dò sau khi bàn giao cho trình cài đặt hệ thống (#206).
     *
     * Khi cài đè thành công, hệ thống sẽ thay thế ứng dụng này và dừng tiến trình hiện tại, vì vậy "tiến trình còn sống + versionCode không đổi"
     * chính là tín hiệu cho thấy lần cài này chưa có hiệu lực. Khi dùng `ACTION_VIEW` hệ thống không trả về bất kỳ callback kết quả nào,
     * trước đây giao diện cứ đứng mãi ở "Đang cài đặt...", phụ huynh chỉ biết đoán xem có nên bấm lại lần nữa không.
     */
    private fun armInstallProbe(button: TextView) {
        val token = ++probeToken
        val baseline = Updater.currentVersionCode(this)
        probeDeadline = System.currentTimeMillis() + HANDOFF_TIMEOUT_MS
        val check = object : Runnable {
            override fun run() {
                if (token != probeToken || isFinishing || isDestroyed) return
                if (Updater.currentVersionCode(this@UpdateActivity) > baseline) return
                if (System.currentTimeMillis() >= probeDeadline) { onHandoffTimeout(button); return }
                ui.postDelayed(this, HANDOFF_POLL_MS)
            }
        }
        ui.postDelayed(check, HANDOFF_FIRST_DELAY_MS)
    }

    private fun onHandoffTimeout(button: TextView) {
        if (isFinishing || isDestroyed) return
        installHandedOff = false
        Prefs.setUpdateInProgress(this, false)
        if (!autoRetried) {
            // Thực tế trên chiếc TV này thường lần đầu bị hệ thống kill ngang, lần thứ hai lại được; tự động thử lại một lần tốt hơn để phụ huynh tự đoán
            autoRetried = true
            Diag.warn("Install", "handoff finished without a new version, retrying once")
            Updater.updateInstallState("installing", 100, "Lần chuyển giao đầu tiên chưa hoàn tất, đang tự động thử lại", targetVersion)
            status.text = "Hệ thống chưa hoàn tất cài đặt, đang tự động thử lại một lần nữa…"
            progressBar?.visibility = View.GONE
            button.isEnabled = true
            button.text = "Đang thử cài lại…"
            startUpdate(downloadUrl, button, progressBar)
            return
        }
        Diag.warn("Install", "handoff retry also finished without a new version")
        // Cả hai lần đều không thành công: có thể người dùng liên tiếp hủy trang xác nhận, hoặc ROM này không nhận media URI.
        // Gói đã nằm sẵn trong thư mục công cộng "Tải xuống", đưa ra đường dẫn thủ công làm được ngay thay vì để người dùng chờ mãi.
        val hint = if (ApkInstaller.lastPublicUri != null)
            "Gói cài đặt đã lưu vào mục «Tải xuống», bạn có thể dùng trình quản lý tệp tìm và cài đặt thủ công."
        else
            "Bạn có thể nhấn «Thử cài lại» để thử một lần nữa."
        Updater.updateInstallState("error", 100, "Cài đặt chưa hoàn tất: hệ thống không trả về kết quả cài đặt", targetVersion)
        status.text = "Cài đặt chưa hoàn tất. $hint"
        button.isEnabled = true
        button.text = "Thử cài lại"
        button.requestFocus()
    }

    private fun startUpdate(url: String, button: TextView, progress: android.widget.ProgressBar? = null) {
        if (!button.isEnabled) return
        val preDownloaded = resolvePreDownloadedApk()
        if (url.isEmpty() && preDownloaded == null) { button.text = "Không có địa chỉ tải xuống"; return }

        if (!ApkInstaller.canInstall(this)) {
            // Android 8+ cấp quyền theo từng ứng dụng: chưa bật mà gọi trình cài đặt thì chắc chắn thất bại, mở cài đặt để bật trước
            Updater.updateInstallState("error", 100, "Hệ thống chưa cho phép «Học Trước Xem Sau» cài đặt ứng dụng không rõ nguồn gốc, vui lòng cấp quyền trên thiết bị rồi thử lại", targetVersion)
            status.text = "Hãy cho phép «Học Trước Xem Sau» cài đặt ứng dụng trước, sau đó quay lại đây và nhấn lại"
            try {
                GateService.openingSystemPage(parentAuthorized = true)
                startActivity(ApkInstaller.permissionIntent(this))
            } catch (e: Exception) {
                status.text = "TV này không tìm thấy trang cài đặt «Cài đặt ứng dụng không rõ nguồn gốc», vui lòng vào Cài đặt → Ứng dụng để cho phép «Học Trước Xem Sau» cài đặt ứng dụng"
                Diag.warn("Install", "cannot open unknown-sources settings: ${e.javaClass.simpleName}")
            }
            return
        }

        installHandedOff = false
        Prefs.setUpdateInProgress(this, true)
        button.isEnabled = false
        button.text = "Đang chuẩn bị cài đặt…"
        Thread {
            try {
                val ready = resolvePreDownloadedApk() ?: if (hasValidCachedApk()) ApkInstaller.apkFile(this) else null
                if (ready != null) {
                    Updater.updateInstallState("installing", 100, "Đang gửi tới trình cài đặt hệ thống…", targetVersion)
                    val installed = ApkInstaller.install(this, ready)
                    if (installed) {
                        installHandedOff = true
                    } else {
                        val err = ApkInstaller.lastError.ifEmpty { "Hệ thống không chấp nhận lần cài đặt này" }
                        Prefs.setUpdateInProgress(this, false)
                        Prefs.setUpdateInstallError(this, err)
                        Updater.updateInstallState("error", 100, err, targetVersion)
                    }
                    runOnUiThread {
                        if (installed) {
                            button.text = "Đang cài đặt…"
                            // Phiên PackageInstaller đã có callback kết quả, không dò lặp versionCode tránh gửi trùng
                            if (!ApkInstaller.lastInstallUsedSession) armInstallProbe(button)
                        } else {
                            button.isEnabled = true
                            button.text = "Cài đặt thất bại, thử lại"
                            status.text = ApkInstaller.lastError.ifEmpty { "Hệ thống không chấp nhận lần cài đặt này" }
                            button.requestFocus()
                        }
                    }
                    return@Thread
                }

                runOnUiThread {
                    button.text = "Đang tải 0%"
                    progress?.visibility = View.VISIBLE
                }
                Updater.updateInstallState("downloading", 0, "Đang tải v$targetVersion…", targetVersion)
                val file = ApkInstaller.download(this, url, sha256, { source -> runOnUiThread { status.text = "Nguồn tải: $source" } }) { percent ->
                    runOnUiThread {
                        button.text = if (percent < 0) "Đang tải…" else if (percent < 100) "Đang tải $percent%" else "Đang chuẩn bị cài đặt…"
                        if (percent >= 0) progress?.progress = percent.coerceIn(0, 100)
                    }
                }
                if (file != null) {
                    Updater.updateInstallState("installing", 100, "Đang gửi tới trình cài đặt hệ thống…", targetVersion)
                }
                val installed = if (file != null) ApkInstaller.install(this, file) else false
                if (installed) {
                    installHandedOff = true
                } else {
                    val err = ApkInstaller.lastError.ifEmpty { if (file == null) "Tải xuống thất bại, vui lòng kiểm tra mạng" else "Hệ thống không chấp nhận lần cài đặt này" }
                    Prefs.setUpdateInProgress(this, false)
                    if (file != null) Prefs.setUpdateInstallError(this, err)
                    Updater.updateInstallState("error", if (file == null) 0 else 100, err, targetVersion)
                }
                runOnUiThread {
                    if (installed) {
                        button.text = "Đang cài đặt…"
                        if (!ApkInstaller.lastInstallUsedSession) armInstallProbe(button)
                    } else {
                        button.isEnabled = true
                        button.text = if (file == null) "Tải thất bại, thử lại" else "Cài đặt thất bại, thử lại"
                        status.text = (ApkInstaller.lastError.ifEmpty { if (file == null) "Tải xuống thất bại, vui lòng kiểm tra mạng" else "Hệ thống không chấp nhận lần cài đặt này" }) +
                            ". Bạn cũng có thể nhấn «Tải thủ công» để tải từ GitHub Release và cài đặt."
                        progress?.visibility = View.GONE
                    }
                    button.requestFocus()
                }
            } catch (e: Exception) {
                Prefs.setUpdateInProgress(this, false)
                Updater.updateInstallState("error", 0, "Chuẩn bị cập nhật thất bại: ${e.message ?: e.javaClass.simpleName}", targetVersion)
                Diag.error("Update", "update task failed", e)
                runOnUiThread {
                    button.isEnabled = true
                    button.text = "Cài đặt thất bại, thử lại"
                    status.text = "Chuẩn bị cập nhật thất bại: ${e.message ?: e.javaClass.simpleName}"
                    progress?.visibility = View.GONE
                    button.requestFocus()
                }
            }
        }.apply { isDaemon = true }.start()
    }

    
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if (!force) finish() }

    @Suppress("DEPRECATION")
    private fun immersive() {
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            )
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun solid(color: Int, radiusDp: Int): android.graphics.drawable.Drawable =
        android.graphics.drawable.GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radiusDp).toFloat()
        }

    private fun gradient(from: Int, to: Int, radiusDp: Int): android.graphics.drawable.Drawable =
        android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(from, to)
        ).apply { cornerRadius = dp(radiusDp).toFloat() }

    companion object {
        /** Độ trễ lần dò đầu tiên sau khi bàn giao: dành thời gian cho trình cài đặt hệ thống thực sự bắt đầu cài */
        private const val HANDOFF_FIRST_DELAY_MS = 6_000L
        /** Chu kỳ dò */
        private const val HANDOFF_POLL_MS = 2_000L
        /** Sau bao lâu kể từ khi bàn giao mà chưa cài xong thì kết luận thất bại (cài đè bình thường hoàn tất trong 5~15 giây) */
        private const val HANDOFF_TIMEOUT_MS = 25_000L
        /** Thời gian gia hạn phán đoán sớm khi quay lại từ giao diện trình cài đặt, tránh người dùng mới chuyển ra rồi quay lại đã bị báo lỗi */
        private const val HANDOFF_RESUME_GRACE_MS = 4_000L

        /**
         * Kiểm tra tệp APK trong bộ nhớ đệm có khớp mã băm SHA-256 của phiên bản đích hay không.
         * - Khi expectedSha256 rỗng thì không ép đối chiếu;
         * - Khi khác rỗng thì tính SHA-256 của tệp và so sánh không phân biệt hoa thường; nếu không khớp hoặc không đọc được sẽ xóa cache cũ và trả về false.
         */
        fun isCachedApkMatching(file: java.io.File, expectedSha256: String, deleteOnMismatch: Boolean = true): Boolean {
            if (!file.exists() || !file.isFile) return false
            val expected = expectedSha256.trim()
            if (expected.isEmpty()) return true
            val actual = try {
                val digest = java.security.MessageDigest.getInstance("SHA-256")
                file.inputStream().use { input ->
                    val buf = ByteArray(8192)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        digest.update(buf, 0, n)
                    }
                }
                digest.digest().joinToString("") { "%02x".format(it) }
            } catch (_: Exception) {
                ""
            }
            val matched = actual.isNotEmpty() && actual.equals(expected, ignoreCase = true)
            if (!matched && deleteOnMismatch) {
                try { file.delete() } catch (_: Exception) { }
            }
            return matched
        }
    }
}
