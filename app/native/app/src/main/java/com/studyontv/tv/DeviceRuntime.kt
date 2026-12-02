package com.studyontv.tv

import android.content.Context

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
        val app = context.applicationContext
        appContext = app
        Diag.installCrashHandler()
        CrashDetector.install(app)   // Cài đặt sau Diag handler để đảm bảo handler của chúng ta nằm ở lớp ngoài cùng
        // Nếu người dùng đã đồng ý & đã cấu hình endpoint, tải log crash lần trước lên Worker tự dựng
        Diag.uploadPendingCrash(
            context = app,
            endpoint = Prefs.crashEndpoint(app),
            token = Prefs.crashToken(app)
        )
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
        store = LocalStore(app)
        SeedAssets.ensureQuestions(app, store)
        // Tự phục hồi qua Sync Framework: đăng ký tài khoản phục hồi (lũy đẳng), đồng thời sửa dịch vụ trợ năng khi có WRITE_SECURE_SETTINGS
        GuardSync.ensure(app)
        GuardSync.heal(app)
        learning = LearningEngine(store)
        LearningNavigation.start(learning)
        server = LanServer(app, store, app.assets).also {
            it.start()
            Prefs.setLocalPort(app, it.boundPort)
        }
        WebShell.PrefsHolder.baseUrl = Prefs.localBase(app)
        if (GradingService.settings(store).optString("mode") == "ai") {
            val pending = store.reviews("pending")
            for (i in 0 until pending.length()) GradingService.enqueue(store, learning, pending.getJSONObject(i).getString("id"))
        }
        // Chương trình nâng cao trải nghiệm: tự động gửi báo cáo log chẩn đoán vận hành ở chế độ nền theo chu kỳ
        Diag.uploadRuntimeLogsIfDue(app)
        // Tự động kiểm tra cập nhật âm thầm ở nền và tải trước gói cài đặt (EU Local-Only bỏ qua trực tiếp bên trong)
        Updater.check(app) { }
    }

    fun connection(context: Context): org.json.JSONObject {
        ensure(context)
        return org.json.JSONObject().put("ip", server?.localIp() ?: "")
            .put("port", Prefs.localPort(context)).put("token", store.adminToken())
    }
}
