package com.studyontv.tv

import android.content.Context
import android.os.SystemClock

object DeviceRuntime {
    private var server: LanServer? = null
    lateinit var store: LocalStore
        private set
    lateinit var appContext: Context
        private set
    lateinit var learning: LearningEngine
        private set

    @Synchronized
    fun ensure(context: Context) {
        if (server != null) return
        val t0 = SystemClock.elapsedRealtime()
        val app = context.applicationContext
        appContext = app
        Diag.installCrashHandler()
        CrashDetector.install(app)   // Cài đặt sau Diag handler để đảm bảo handler của chúng ta nằm ở lớp ngoài cùng
        Diag.info("App", "start version=${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) sdk=${android.os.Build.VERSION.SDK_INT} model=${android.os.Build.MODEL}")
        // Phải đọc trước GateService.onCreate: dùng cờ "dịch vụ đang chạy" chưa bị xóa để xác định tiến trình trước có bị hệ thống dọn dẹp không (#120)
        ProcessHealth.noteProcessStart(app)
        (app as android.app.Application).registerActivityLifecycleCallbacks(object : android.app.Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: android.app.Activity) {
                Foreground.resumeOwn(activity)
                GateService.onOwnActivityResumed()
            }
            override fun onActivityPaused(activity: android.app.Activity) { Foreground.pauseOwn(activity) }
            override fun onActivityCreated(activity: android.app.Activity, state: android.os.Bundle?) = Unit
            override fun onActivityStarted(activity: android.app.Activity) = Unit
            override fun onActivityStopped(activity: android.app.Activity) = Unit
            override fun onActivitySaveInstanceState(activity: android.app.Activity, state: android.os.Bundle) = Unit
            override fun onActivityDestroyed(activity: android.app.Activity) = Unit
        })
        val tStore = SystemClock.elapsedRealtime()
        store = LocalStore(app)
        val storeMs = SystemClock.elapsedRealtime() - tStore

        val tSeed = SystemClock.elapsedRealtime()
        SeedAssets.ensureQuestions(app, store)
        val seedMs = SystemClock.elapsedRealtime() - tSeed

        val tEngine = SystemClock.elapsedRealtime()
        learning = LearningEngine(store)
        LearningNavigation.start(learning)
        // Khôi phục ảnh chụp trạng thái cài đặt trước khi mở HTTP server để bảng điều khiển không báo sai trạng thái
        UpdateDownload.attach(app)
        UpdateDownload.restoreInstallState(app)
        val engineMs = SystemClock.elapsedRealtime() - tEngine

        val tServer = SystemClock.elapsedRealtime()
        server = LanServer(app, store, app.assets).also {
            it.start()
            Prefs.setLocalPort(app, it.boundPort)
        }
        WebShell.PrefsHolder.baseUrl = Prefs.localBase(app)
        val serverMs = SystemClock.elapsedRealtime() - tServer
        val totalMs = SystemClock.elapsedRealtime() - t0
        Diag.info("Startup", "runtime=${totalMs}ms store=${storeMs}ms seed=${seedMs}ms engine=${engineMs}ms server=${serverMs}ms")

        // Đẩy các tác vụ không chặn màn hình đầu tiên ra luồng nền để tăng tốc khởi động lạnh trên TV
        Thread({
            val bgStart = SystemClock.elapsedRealtime()
            runCatching {
                Diag.uploadPendingCrash(
                    context = app,
                    endpoint = Prefs.crashEndpoint(app),
                    token = Prefs.crashToken(app)
                )
            }
            runCatching {
                GuardSync.ensure(app)
                GuardSync.heal(app)
            }
            runCatching {
                if (GradingService.settings(store).optString("mode") == "ai") {
                    val pending = store.reviews("pending")
                    for (i in 0 until pending.length()) {
                        GradingService.enqueue(store, learning, pending.getJSONObject(i).getString("id"))
                    }
                }
            }
            runCatching { Diag.uploadRuntimeLogsIfDue(app) }
            runCatching { Updater.check(app) { } }
            val bgMs = SystemClock.elapsedRealtime() - bgStart
            Diag.info("Startup", "postInit=${bgMs}ms")
        }, "sotv-post-init").apply {
            isDaemon = true
            start()
        }
    }

    fun connection(context: Context): org.json.JSONObject {
        ensure(context)
        return org.json.JSONObject().put("ip", server?.localIp() ?: "")
            .put("port", Prefs.localPort(context)).put("token", store.adminToken())
    }
}
