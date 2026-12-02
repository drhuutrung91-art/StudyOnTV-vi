package com.studyontv.parent

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.JavascriptInterface
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.Toast
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL
import java.util.concurrent.Executors

/**
 * Khung chứa bảng quản trị phụ huynh:
 * Nạp trực tiếp dịch vụ HTTP cục bộ `http://<ip>:<port>/admin/` của TV/máy tính bảng đích, tái sử dụng 100% tính năng của `parent-ui`,
 * bổ sung điều hướng phím quay lại gốc, bộ chọn tệp (nhập Word/PDF/ảnh/ngân hàng câu hỏi), tải xuống bản sao lưu, thông báo mất kết nối thân thiện và sao chép địa chỉ web một chạm.
 */
class DeviceConsoleActivity : Activity() {
    companion object {
        const val EXTRA_DEVICE_ID = "device_id"
        const val EXTRA_DEVICE_NAME = "device_name"
        const val EXTRA_IP = "ip"
        const val EXTRA_PORT = "port"
        const val EXTRA_SCHEME = "scheme"

        private const val REQ_FILE_CHOOSER = 4101
        private const val REQ_SAVE_DOWNLOAD = 4102

        /**
         * Phân tích kiểu MIME cho Intent của bộ chọn tệp WebView:
         * Chỉ thu hẹp kiểu khi toàn bộ mục accept thuộc cùng một nhóm phương tiện lớn (image/audio/video);
         * Tài liệu và JSON (.json/.docx/.pdf/.txt/application/json) trên nhiều ROM nội địa thường bị gắn thành
         * application/octet-stream hoặc text/plain, nếu ép EXTRA_MIME_TYPES sẽ khiến tệp bị mờ không chọn được.
         */
        internal fun resolveFileChooserMimeType(acceptTypes: Array<String>?): String {
            val tokens = acceptTypes.orEmpty()
                .flatMap { it.split(',') }
                .map { it.trim().lowercase(java.util.Locale.US) }
                .filter { it.isNotEmpty() }
            if (tokens.isEmpty()) return "*/*"
            val imageExts = setOf(".png", ".jpg", ".jpeg", ".webp", ".gif", ".bmp", ".heic", ".heif", ".svg")
            val audioExts = setOf(".mp3", ".wav", ".m4a", ".aac", ".ogg", ".flac", ".opus")
            val videoExts = setOf(".mp4", ".webm", ".mkv", ".mov", ".m4v")
            return when {
                tokens.all { it.startsWith("image/") || it in imageExts } -> "image/*"
                tokens.all { it.startsWith("audio/") || it in audioExts } -> "audio/*"
                tokens.all { it.startsWith("video/") || it in videoExts } -> "video/*"
                else -> "*/*"
            }
        }
    }

    private val io = Executors.newSingleThreadExecutor()

    private lateinit var views: DeviceConsoleViews
    private lateinit var targetHost: LanNet.ParsedHost
    private var deviceId: String = ""
    private var deviceName: String = ""
    private var pendingFileCallback: ValueCallback<Array<Uri>>? = null
    private var pendingDownloadUrl: String? = null
    private var pendingDownloadUserAgent: String? = null

    private inner class ParentSessionBridge {
        @JavascriptInterface
        fun getSavedToken(): String = DeviceStore.loadSessionToken(this@DeviceConsoleActivity, deviceId)

        @JavascriptInterface
        fun saveToken(token: String?) {
            DeviceStore.saveSessionToken(this@DeviceConsoleActivity, deviceId, token.orEmpty())
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ParentDiag.init(this)
        val palette = ParentUi.palette(this)
        ParentUi.applySystemBars(this, palette)

        val ip = intent.getStringExtra(EXTRA_IP).orEmpty()
        val scheme = intent.getStringExtra(EXTRA_SCHEME).orEmpty().lowercase().let { if (it == "https") "https" else "http" }
        val port = intent.getIntExtra(EXTRA_PORT, if (scheme == "https") 443 else LanNet.DEFAULT_HTTP_PORT)
        val parsed = LanNet.parseManualHost("$scheme://${LanNet.formatHostPort(ip, port, scheme)}", port)
        if (parsed == null) {
            Toast.makeText(this, "Địa chỉ thiết bị không hợp lệ", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        targetHost = parsed
        deviceId = intent.getStringExtra(EXTRA_DEVICE_ID).orEmpty().ifBlank { parsed.host }
        deviceName = intent.getStringExtra(EXTRA_DEVICE_NAME).orEmpty().ifBlank { parsed.ip }

        views = DeviceConsoleViews(
            activity = this,
            p = palette,
            deviceName = deviceName,
            targetHost = targetHost,
            callbacks = object : DeviceConsoleViews.Callbacks {
                override fun onBack() = finish()
                override fun onReload() {
                    views.hideOffline()
                    views.webView.reload()
                }

                override fun onCopyUrl() {
                    val adminUrl = targetHost.adminUrl
                    ParentUi.copyToClipboard(this@DeviceConsoleActivity, "StudyOnTV Admin", adminUrl, "Đã sao chép $adminUrl")
                }

                override fun onReconnect() {
                    views.hideOffline()
                    loadAdminHome()
                }

                override fun onOpenAdbFix() {
                    startActivity(
                        Intent(this@DeviceConsoleActivity, AdbWizardActivity::class.java)
                            .putExtra(AdbWizardActivity.EXTRA_PREFILL_IP, targetHost.ip)
                            .putExtra(AdbWizardActivity.EXTRA_FIX_ONLY, true)
                    )
                }
            }
        )
        setContentView(views.rootView)
        configureWebView()
        ParentDiag.info("Console", "open host=${targetHost.host} device=$deviceName")
        loadAdminHome()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView() {
        val webView = views.webView
        CookieManager.getInstance().setAcceptCookie(true)
        webView.addJavascriptInterface(ParentSessionBridge(), "StudyOnTVParent")
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = true
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            }
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                return handleUrlNavigation(request.url)
            }

            @Suppress("DEPRECATION")
            override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean {
                return handleUrlNavigation(Uri.parse(url))
            }

            private fun handleUrlNavigation(uri: Uri?): Boolean {
                if (uri == null) return true
                val scheme = uri.scheme?.lowercase().orEmpty()
                val uriPort = when {
                    uri.port > 0 -> uri.port
                    scheme == "https" -> 443
                    scheme == "http" -> 80
                    else -> -1
                }
                val expectedHost = targetHost.ip.trim('[', ']')
                if (scheme == targetHost.scheme && uri.host.equals(expectedHost, ignoreCase = true) && uriPort == targetHost.port) {
                    return false // Điều hướng trong cùng thiết bị đích, giữ lại trong WebView
                }
                if (scheme == "https" || scheme == "http") {
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, uri))
                    } catch (_: Exception) {
                    }
                    return true
                }
                return true
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) {
                    val desc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) error.description?.toString().orEmpty() else ""
                    showOffline(desc)
                }
            }

            @Suppress("DEPRECATION")
            override fun onReceivedError(view: WebView, errorCode: Int, description: String?, failingUrl: String?) {
                showOffline(description.orEmpty())
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                views.updateProgress(newProgress)
            }

            override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                if (consoleMessage?.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                    val src = consoleMessage.sourceId().orEmpty().substringBefore('?').substringAfterLast('/')
                    ParentDiag.warn("WebJS", "$src:${consoleMessage.lineNumber()} ${consoleMessage.message().orEmpty().take(300)}")
                }
                return super.onConsoleMessage(consoleMessage)
            }

            override fun onShowFileChooser(
                webView: WebView,
                filePathCallback: ValueCallback<Array<Uri>>,
                fileChooserParams: FileChooserParams
            ): Boolean {
                pendingFileCallback?.onReceiveValue(null)
                pendingFileCallback = filePathCallback
                val allowMultiple = fileChooserParams.mode == FileChooserParams.MODE_OPEN_MULTIPLE
                val acceptRaw = fileChooserParams.acceptTypes.orEmpty().joinToString(",")
                val mimeType = resolveFileChooserMimeType(fileChooserParams.acceptTypes)
                val openDoc = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = mimeType
                    if (allowMultiple) putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                }
                val getContent = Intent(Intent.ACTION_GET_CONTENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = mimeType
                    if (allowMultiple) putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                }
                val fallback = try { fileChooserParams.createIntent() } catch (_: Exception) { null }
                val candidates = listOfNotNull(openDoc, getContent, fallback)
                for (candidate in candidates) {
                    try {
                        @Suppress("DEPRECATION")
                        startActivityForResult(candidate, REQ_FILE_CHOOSER)
                        ParentDiag.info("FileChooser", "launched action=${candidate.action} mime=$mimeType accept=$acceptRaw multi=$allowMultiple")
                        return true
                    } catch (e: Exception) {
                        ParentDiag.warn("FileChooser", "action=${candidate.action} failed: ${e.javaClass.simpleName}")
                    }
                }
                pendingFileCallback = null
                ParentDiag.warn("FileChooser", "no file picker available accept=$acceptRaw mime=$mimeType")
                Toast.makeText(
                    this@DeviceConsoleActivity,
                    "Không thể mở trình chọn tệp, vui lòng sao chép địa chỉ để nhập trên trình duyệt",
                    Toast.LENGTH_LONG
                ).show()
                return false
            }

            override fun onJsAlert(view: WebView, url: String, message: String, result: JsResult): Boolean {
                AlertDialog.Builder(this@DeviceConsoleActivity)
                    .setMessage(message)
                    .setPositiveButton("Đã hiểu") { _, _ -> result.confirm() }
                    .setOnCancelListener { result.cancel() }
                    .show()
                return true
            }

            override fun onJsConfirm(view: WebView, url: String, message: String, result: JsResult): Boolean {
                AlertDialog.Builder(this@DeviceConsoleActivity)
                    .setMessage(message)
                    .setPositiveButton("Xác nhận") { _, _ -> result.confirm() }
                    .setNegativeButton("Hủy") { _, _ -> result.cancel() }
                    .setOnCancelListener { result.cancel() }
                    .show()
                return true
            }

            override fun onJsPrompt(
                view: WebView,
                url: String,
                message: String,
                defaultValue: String?,
                result: JsPromptResult
            ): Boolean {
                val input = EditText(this@DeviceConsoleActivity).apply {
                    setText(defaultValue.orEmpty())
                }
                AlertDialog.Builder(this@DeviceConsoleActivity)
                    .setMessage(message)
                    .setView(input)
                    .setPositiveButton("Xác nhận") { _, _ -> result.confirm(input.text?.toString().orEmpty()) }
                    .setNegativeButton("Hủy") { _, _ -> result.cancel() }
                    .setOnCancelListener { result.cancel() }
                    .show()
                return true
            }
        }

        webView.setDownloadListener(DownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            if (!url.startsWith("${targetHost.baseUrl}/")) {
                Toast.makeText(this, "Vui lòng xuất bằng trình duyệt", Toast.LENGTH_SHORT).show()
                return@DownloadListener
            }
            val fileName = URLUtil.guessFileName(url, contentDisposition, mimeType)
            pendingDownloadUrl = url
            pendingDownloadUserAgent = userAgent
            val saveIntent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = mimeType?.takeIf { it.isNotBlank() } ?: "application/octet-stream"
                putExtra(Intent.EXTRA_TITLE, fileName)
            }
            try {
                @Suppress("DEPRECATION")
                startActivityForResult(saveIntent, REQ_SAVE_DOWNLOAD)
            } catch (_: Exception) {
                Toast.makeText(this, "Hệ thống không hỗ trợ lưu tệp", Toast.LENGTH_SHORT).show()
            }
        })
    }

    private fun loadAdminHome() {
        views.webView.loadUrl(targetHost.adminUrl)
    }

    private fun showOffline(reason: String) {
        ParentDiag.warn("Console", "offline host=${targetHost.host} reason=$reason")
        runOnUiThread { views.showOffline(reason) }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_FILE_CHOOSER) {
            val cb = pendingFileCallback
            pendingFileCallback = null
            if (cb == null) return
            if (resultCode != RESULT_OK || data == null) {
                ParentDiag.info("FileChooser", "canceled resultCode=$resultCode")
                cb.onReceiveValue(null)
                return
            }
            val uris = ArrayList<Uri>()
            val clip = data.clipData
            if (clip != null) {
                for (i in 0 until clip.itemCount) {
                    clip.getItemAt(i)?.uri?.let { uris.add(it) }
                }
            } else {
                data.data?.let { uris.add(it) }
            }
            ParentDiag.info("FileChooser", "selected count=${uris.size}")
            cb.onReceiveValue(if (uris.isEmpty()) null else uris.toTypedArray())
        } else if (requestCode == REQ_SAVE_DOWNLOAD) {
            val downloadUrl = pendingDownloadUrl
            val ua = pendingDownloadUserAgent
            pendingDownloadUrl = null
            pendingDownloadUserAgent = null
            val destUri = if (resultCode == RESULT_OK) data?.data else null
            if (downloadUrl != null && destUri != null) {
                saveHttpDownload(downloadUrl, ua, destUri)
            }
        }
    }

    private fun saveHttpDownload(downloadUrl: String, userAgent: String?, destUri: Uri) {
        Toast.makeText(this, "Đang xuất…", Toast.LENGTH_SHORT).show()
        val cookie = CookieManager.getInstance().getCookie(downloadUrl)
        io.execute {
            var conn: HttpURLConnection? = null
            try {
                val parsedUrl = URL(downloadUrl)
                val rawConn = if (LanNet.isPrivateLanIp(targetHost.ip)) parsedUrl.openConnection(Proxy.NO_PROXY) else parsedUrl.openConnection()
                conn = (rawConn as HttpURLConnection).apply {
                    connectTimeout = 8_000
                    readTimeout = 20_000
                    instanceFollowRedirects = false
                    if (!userAgent.isNullOrBlank()) setRequestProperty("User-Agent", userAgent)
                    if (!cookie.isNullOrBlank()) setRequestProperty("Cookie", cookie)
                }
                if (conn.responseCode !in 200..299) {
                    throw Exception("HTTP ${conn.responseCode}")
                }
                val outStream = contentResolver.openOutputStream(destUri)
                    ?: throw Exception("Không thể ghi vào vị trí đích")
                conn.inputStream.use { input ->
                    outStream.use { output -> input.copyTo(output) }
                }
                runOnUiThread { Toast.makeText(this, "Đã lưu", Toast.LENGTH_SHORT).show() }
            } catch (e: Exception) {
                runOnUiThread { Toast.makeText(this, "Xuất thất bại: ${e.message}", Toast.LENGTH_LONG).show() }
            } finally {
                conn?.disconnect()
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (this::views.isInitialized && !views.isOfflineVisible() && views.webView.canGoBack()) {
            views.webView.goBack()
        } else {
            super.onBackPressed()
        }
    }

    override fun onPause() {
        super.onPause()
        try { CookieManager.getInstance().flush() } catch (_: Exception) { }
    }

    override fun onDestroy() {
        pendingFileCallback?.onReceiveValue(null)
        pendingFileCallback = null
        io.shutdownNow()
        if (this::views.isInitialized) {
            views.webView.destroy()
        }
        super.onDestroy()
    }
}
