package com.studyontv.tv

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Process
import android.view.KeyEvent
import android.view.View
import android.webkit.ConsoleMessage
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import java.net.HttpURLConnection
import java.net.URL

class WebShell(private val context: Context) {

    var onBackPressed: (() -> Unit)? = null
    var onShowFileChooser: ((ValueCallback<Array<Uri>>, WebChromeClient.FileChooserParams) -> Boolean)? = null

    @SuppressLint("SetJavaScriptEnabled")
    fun create(url: String): WebView {
        ensureDataDirectory(context)
        val web = createWebViewSafely(context)
        try { WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG) } catch (_: Throwable) { }
        web.setBackgroundColor(TvUi.background(context))
        web.isFocusable = true
        web.isFocusableInTouchMode = true

        val s = web.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.databaseEnabled = true
        
        
        s.cacheMode = WebSettings.LOAD_NO_CACHE
        s.loadsImagesAutomatically = true
        s.blockNetworkImage = false
        s.mediaPlaybackRequiresUserGesture = false
        s.allowFileAccess = false
        s.allowContentAccess = true
        s.setSupportZoom(false)
        s.builtInZoomControls = false
        s.displayZoomControls = false
        // #141: Sau khi TV tăng cỡ chữ hệ thống, WebView lại phóng to chữ trang học thêm một lần nữa khiến đề bài bị đẩy tràn khỏi màn hình;
        // đồng thời gỡ bỏ giới hạn cỡ chữ tối thiểu mặc định 8px của WebView để trang tự co giãn theo đúng tỷ lệ trên khung vẽ logic thống nhất (128rem × 72rem)
        // cùng thiết lập "Cỡ chữ trang học" của phụ huynh, loại bỏ sự lệch tỷ lệ do sàn 8px gây ra giữa các TV có DPI khác nhau.
        s.textZoom = 100
        s.minimumFontSize = 1
        s.minimumLogicalFontSize = 1
        s.useWideViewPort = true
        s.loadWithOverviewMode = false
        s.userAgentString = s.userAgentString + " StudyOnTV/0.1 (AndroidTV)"

        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
                if (LocalOnlyGuard.enabled && !LocalOnlyGuard.isLocalUrl(url)) return true
                return !isAllowed(url)
            }
            override fun shouldInterceptRequest(view: WebView?, request: android.webkit.WebResourceRequest?): android.webkit.WebResourceResponse? {
                if (LocalOnlyGuard.enabled) {
                    val reqUrl = request?.url?.toString()
                    if (!LocalOnlyGuard.isLocalUrl(reqUrl)) {
                        return android.webkit.WebResourceResponse("text/plain", "utf-8", java.io.ByteArrayInputStream(ByteArray(0)))
                    }
                }
                return super.shouldInterceptRequest(view, request)
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                if (consoleMessage?.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                    val src = consoleMessage.sourceId().orEmpty().substringBefore('?').substringAfterLast('/')
                    Diag.warn("WebJS", "$src:${consoleMessage.lineNumber()} ${consoleMessage.message().orEmpty().take(300)}")
                }
                return super.onConsoleMessage(consoleMessage)
            }

            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                val handler = onShowFileChooser ?: return false
                if (filePathCallback == null || fileChooserParams == null) return false
                return handler(filePathCallback, fileChooserParams)
            }
        }
        web.loadUrl(url)
        return web
    }

    /**
     * Tạo WebView an toàn: một số TV Box ROM rút gọn (như box nhà mạng Android 6.0.1) bị thiếu gói WebView hệ thống,
     * bắt MissingWebViewPackageException / UnsatisfiedLinkError để tránh Activity/Service văng lặp vô hạn.
     */
    fun createOrNull(url: String): WebView? = try {
        create(url)
    } catch (t: Throwable) {
        if (!isWebViewUnavailable(t)) throw t
        Diag.error("WebView", "Hệ thống thiếu thành phần WebView, đã chuyển sang thông báo gốc", t)
        null
    }

    
    fun warmUp(url: String) {
        Thread {
            try {
                val c = URL(url).openConnection() as HttpURLConnection
                c.requestMethod = "HEAD"
                c.connectTimeout = 3000
                c.readTimeout = 3000
                c.connect()
                c.inputStream?.close()
                c.disconnect()
            } catch (t: Throwable) {
                
            }
        }.apply { isDaemon = true }.start()
    }

    fun dispatchKey(web: WebView, keyCode: Int, event: KeyEvent?): Boolean {
        val longPress = event?.repeatCount ?: 0
        val js = when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> "window.TV&&TV.move('left')"
            KeyEvent.KEYCODE_DPAD_RIGHT -> "window.TV&&TV.move('right')"
            KeyEvent.KEYCODE_DPAD_UP -> "window.TV&&TV.move('up')"
            KeyEvent.KEYCODE_DPAD_DOWN -> "window.TV&&TV.move('down')"
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER ->
                "window.TV&&TV.select()"
            KeyEvent.KEYCODE_BACK -> {
                if (longPress > 2) return false
                web.evaluateJavascript("window.TV&&TV.back()", null)
                return true
            }
            else -> return false
        }
        web.evaluateJavascript(js, null)
        return true
    }

    companion object {
        @Volatile private var dataDirChecked = false

        private fun sanitizeSuffix(raw: String): String =
            raw.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(64).ifEmpty { "sub" }

        /**
         * ST-613: Trên Android 9+ (API 28+), cô lập thư mục dữ liệu của các tiến trình không phải tiến trình chính trước mọi lần khởi tạo WebView,
         * tránh đa tiến trình hoặc tiến trình zombie cũ giữ khóa gây sập Using WebView from more than one process.
         */
        private fun ensureDataDirectory(context: Context) {
            if (dataDirChecked || Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
            synchronized(this) {
                if (dataDirChecked) return
                dataDirChecked = true
                try {
                    val proc = Application.getProcessName().orEmpty()
                    if (proc.isNotEmpty() && proc != context.packageName) {
                        WebView.setDataDirectorySuffix(sanitizeSuffix(proc))
                    }
                } catch (_: Throwable) { }
            }
        }

        private fun createWebViewSafely(context: Context): WebView {
            ensureDataDirectory(context)
            return try {
                WebView(context)
            } catch (e: RuntimeException) {
                val msg = e.message.orEmpty()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                    msg.contains("Using WebView from more than one process", ignoreCase = true)
                ) {
                    try {
                        WebView.setDataDirectorySuffix("p_${Process.myPid()}")
                        Diag.warn("WebView", "Phát hiện tiến trình cũ chiếm thư mục dữ liệu WebView mặc định, đã tự động tách sang p_${Process.myPid()}")
                        WebView(context)
                    } catch (_: Throwable) {
                        throw e
                    }
                } else {
                    throw e
                }
            }
        }

        /** Nhận diện chuỗi ngoại lệ "hệ thống thiếu / hỏng / đang cập nhật WebView", dùng để hạ cấp sang trang thông báo thuần native thay vì vòng lặp văng ứng dụng. */
        internal fun isWebViewUnavailable(t: Throwable): Boolean {
            var cur: Throwable? = t
            var depth = 0
            while (cur != null && depth++ < 8) {
                val name = cur.javaClass.name
                val msg = cur.message.orEmpty()
                // Một số ROM rút gọn (đo thực tế trên HarmonyOS SDK 28) khi thiếu WebView Provider sẽ không ném MissingWebViewPackageException,
                // mà đọc thẳng PackageInfo.packageName rỗng trong WebView.ensureProviderCreated rồi ném NPE
                val providerNpe = cur is NullPointerException && (
                    msg.contains("PackageInfo.packageName", ignoreCase = true) ||
                        cur.stackTrace.any {
                            (it.className == "android.webkit.WebView" && it.methodName == "ensureProviderCreated") ||
                                it.className == "android.webkit.WebViewFactory"
                        }
                    )
                val factoryFailure = cur.stackTrace.firstOrNull()?.className == "android.webkit.WebViewFactory"
                if (name.contains("MissingWebViewPackageException", ignoreCase = true) ||
                    cur is UnsatisfiedLinkError ||
                    providerNpe ||
                    factoryFailure ||
                    msg.contains("MissingWebViewPackageException", ignoreCase = true) ||
                    msg.contains("No WebView installed", ignoreCase = true) ||
                    msg.contains("Failed to load WebView provider", ignoreCase = true) ||
                    msg.contains("com.google.android.webview", ignoreCase = true) ||
                    msg.contains("com.android.webview", ignoreCase = true)
                ) {
                    return true
                }
                cur = cur.cause
            }
            return false
        }

        /** Trang hạ cấp thuần native khi thiếu WebView hệ thống: không phụ thuộc WebView, thông báo nguyên nhân, địa chỉ quản trị LAN và cung cấp nút thử lại/thoát. */
        fun buildUnavailableView(
            context: Context,
            title: String,
            onRetry: () -> Unit,
            onExit: () -> Unit
        ): View {
            val dp = context.resources.displayMetrics.density
            fun px(v: Int) = (v * dp).toInt()
            val tv = DeviceBridge.isTv(context)
            val lanUrl = try {
                val info = DeviceRuntime.connection(context)
                val ip = info.optString("ip").trim()
                val port = info.optInt("port", Prefs.localPort(context))
                if (ip.isNotEmpty()) "http://$ip:$port" else ""
            } catch (_: Throwable) { "" }
            val container = android.widget.LinearLayout(context).apply {
                orientation = android.widget.LinearLayout.VERTICAL
                gravity = if (tv) android.view.Gravity.CENTER_HORIZONTAL else android.view.Gravity.NO_GRAVITY
                setPadding(px(28), px(if (tv) 36 else 48), px(28), px(36))
                setBackgroundColor(TvUi.background(context))
            }
            val col = android.widget.LinearLayout(context).apply {
                orientation = android.widget.LinearLayout.VERTICAL
            }
            container.addView(col, android.widget.LinearLayout.LayoutParams(if (tv) px(560) else -1, -2))
            fun label(text: String, size: Float, color: Int = TvUi.foreground(context), bold: Boolean = false) =
                android.widget.TextView(context).apply {
                    this.text = text
                    textSize = size
                    setTextColor(color)
                    paint.isFakeBoldText = bold
                    setPadding(0, px(8), 0, px(8))
                }
            col.addView(label(title, if (tv) 28f else 24f, bold = true))
            col.addView(label(
                "Hệ thống rút gọn của thiết bị này thiếu thành phần Android System WebView nên không thể tải trang tích hợp.\n\n" +
                    "Cách khắc phục:\n" +
                    "1. Cài đặt «Android System WebView» từ kho ứng dụng TV hoặc qua USB rồi nhấn Thử lại;\n" +
                    "2. Trang quản trị phụ huynh không bị ảnh hưởng, bạn có thể mở trực tiếp bằng trình duyệt điện thoại theo địa chỉ mạng LAN." +
                    if (lanUrl.isNotEmpty()) "\n\nĐịa chỉ trang quản trị phụ huynh: $lanUrl/admin" else "",
                15f,
                TvUi.muted(context)
            ))
            val retryBtn = TvUi.button(context, "Thử tải lại", true) { onRetry() }
            col.addView(retryBtn, android.widget.LinearLayout.LayoutParams(-1, px(54)).apply { topMargin = px(16) })
            col.addView(TvUi.button(context, "Quay lại") { onExit() },
                android.widget.LinearLayout.LayoutParams(-1, px(50)).apply { topMargin = px(12) })
            retryBtn.requestFocus()
            return android.widget.ScrollView(context).apply {
                isFillViewport = true
                setBackgroundColor(TvUi.background(context))
                addView(container)
            }
        }

        /**
         * Phân tích kiểu Intent MIME của bộ chọn tệp WebView:
         * Chỉ thu hẹp kiểu khi toàn bộ mục accept cùng thuộc một nhóm media lớn (image/audio/video);
         * tài liệu và JSON (.json/.docx/.pdf/.txt/application/json) trên các ROM nội địa thường bị gắn nhãn
         * application/octet-stream hoặc text/plain, thống nhất dùng kiểu đại diện để tránh tệp bị xám không chọn được.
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

        fun isAllowed(url: String?): Boolean {
            if (url == null || url == "about:blank") return true
            val base = PrefsHolder.baseUrl ?: return false
            return try {
                val target = URL(url)
                val source = URL(base)
                target.protocol == source.protocol && target.host == source.host && target.port == source.port
            } catch (t: Throwable) {
                false
            }
        }
    }

    
    object PrefsHolder {
        @Volatile
        var baseUrl: String? = null
    }
}
