package com.studyontv.parent

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import com.studyontv.parent.AdbWizardViews.ApkSource
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Trình hướng dẫn cài đặt TV một chạm & tự động cấu hình quyền qua ADB không dây (TCP 5555):
 * 1. Thẻ tra cứu nhanh 3 bước bật ADB theo từng hãng;
 * 2. Quét nhanh đồng thời cổng 5555 trong mạng LAN + nhập thủ công IP / IP:cổng;
 * 3. Chuyển chế độ: "Cài mới/nâng cấp + tự động cấp quyền" so với "Chỉ sửa quyền một chạm";
 * 4. Nguồn APK: tự động tải bản TV / bản điện thoại-máy tính bảng mới nhất hoặc chọn APK cục bộ trên điện thoại;
 * 5. Phản hồi tiến độ theo từng mục theo thời gian thực; khi TV hiện hộp thoại cấp quyền sẽ nhắc nổi bật "bấm điều khiển chọn Luôn cho phép", hoàn tất là vào thẳng bảng quản trị.
 */
class AdbWizardActivity : Activity() {
    companion object {
        const val EXTRA_PREFILL_IP = "prefill_ip"
        const val EXTRA_FIX_ONLY = "fix_only"
        private const val REQ_PICK_APK = 5201
    }

    private val worker = Executors.newSingleThreadExecutor()
    private val scanning = AtomicBoolean(false)
    private val running = AtomicBoolean(false)

    private lateinit var views: AdbWizardViews

    private var mode = TvProvisioner.Mode.INSTALL_AND_CONFIGURE
    private var apkSource = ApkSource.AUTO_TV
    private var localApkFile: File? = null
    private var localApkLabel: String = ""
    private var lastDiscovered: LanNet.DiscoveredDevice? = null

    private val stepOrder = ArrayList<String>()
    private val stepMap = LinkedHashMap<String, TvProvisioner.StepUpdate>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ParentDiag.init(this)
        val palette = ParentUi.palette(this)
        ParentUi.applySystemBars(this, palette)

        val prefillIp = intent.getStringExtra(EXTRA_PREFILL_IP).orEmpty().trim()
        if (intent.getBooleanExtra(EXTRA_FIX_ONLY, false)) {
            mode = TvProvisioner.Mode.FIX_PERMISSIONS_ONLY
        }

        views = AdbWizardViews(
            activity = this,
            p = palette,
            prefillIp = prefillIp,
            callbacks = object : AdbWizardViews.Callbacks {
                override fun onBack() = finish()
                override fun onScanAdb() = triggerAdbScan()
                override fun onSelectMode(mode: TvProvisioner.Mode) {
                    if (!running.get()) {
                        this@AdbWizardActivity.mode = mode
                        syncModeAndSource()
                    }
                }

                override fun onSelectApkSource(source: ApkSource) {
                    if (!running.get()) {
                        apkSource = source
                        syncModeAndSource()
                        if (source == ApkSource.LOCAL_FILE) pickLocalApk()
                    }
                }

                override fun onStartProvisioning() = startProvisioning()
                override fun onOpenConsole() = openDiscoveredConsole()
            }
        )
        setContentView(views.rootView)
        views.renderBrandGuide()
        syncModeAndSource()
    }

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }

    private fun syncModeAndSource() {
        views.renderModeAndSource(
            mode = mode,
            apkSource = apkSource,
            localApkLabel = localApkLabel,
            hasLocalApk = localApkFile != null,
            isRunning = running.get()
        )
    }

    private fun openDiscoveredConsole() {
        val d = lastDiscovered ?: return
        startActivity(
            Intent(this, DeviceConsoleActivity::class.java)
                .putExtra(DeviceConsoleActivity.EXTRA_DEVICE_ID, d.id)
                .putExtra(DeviceConsoleActivity.EXTRA_DEVICE_NAME, d.name)
                .putExtra(DeviceConsoleActivity.EXTRA_IP, d.ip)
                .putExtra(DeviceConsoleActivity.EXTRA_PORT, d.port)
        )
    }

    private fun triggerAdbScan() {
        if (!scanning.compareAndSet(false, true)) return
        views.setScanningState(scanning = true, statusText = "Đang quét…", clearCandidates = true)

        worker.execute {
            val foundMap = LinkedHashMap<String, LanNet.AdbCandidate>()
            val found = try {
                LanNet.scanAdbDevices { cand ->
                    val snapshot = synchronized(foundMap) {
                        foundMap[cand.host] = cand
                        foundMap.values.sortedBy { it.ip }
                    }
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        views.setScanningState(scanning = true, statusText = "Đang quét · Tìm thấy ${snapshot.size} thiết bị")
                        views.renderCandidates(snapshot)
                    }
                }
            } catch (_: Exception) {
                emptyList()
            } finally {
                scanning.set(false)
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                val status = if (found.isEmpty()) "Không quét được, vui lòng nhập IP thủ công" else "Tìm thấy ${found.size} thiết bị"
                views.setScanningState(scanning = false, statusText = status)
                views.renderCandidates(found)
            }
        }
    }

    private fun pickLocalApk() {
        val candidates = listOf(
            Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            },
            Intent(Intent.ACTION_GET_CONTENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            }
        )
        for (intent in candidates) {
            try {
                @Suppress("DEPRECATION")
                startActivityForResult(intent, REQ_PICK_APK)
                return
            } catch (_: Exception) { }
        }
        ParentDiag.warn("AdbWizard", "pickLocalApk failed: no file picker available")
        Toast.makeText(this, "Không thể mở trình chọn tệp", Toast.LENGTH_SHORT).show()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_PICK_APK && resultCode == RESULT_OK) {
            val uri: Uri = data?.data ?: return
            Toast.makeText(this, "Đang kiểm tra gói cài đặt…", Toast.LENGTH_SHORT).show()
            worker.execute {
                try {
                    val file = ReleaseApkFetcher.copyLocalApk(this, uri)
                    val mb = String.format(Locale.US, "%.1f MB", file.length() / (1024.0 * 1024.0))
                    val name = uri.lastPathSegment?.substringAfterLast('/') ?: "local.apk"
                    runOnUiThread {
                        localApkFile = file
                        localApkLabel = "$name ($mb)"
                        apkSource = ApkSource.LOCAL_FILE
                        syncModeAndSource()
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        Toast.makeText(this, e.message ?: "Đọc gói cài đặt thất bại", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    private fun startProvisioning() {
        val parsed = LanNet.parseManualHost(views.currentIpInput(), LanNet.DEFAULT_ADB_PORT)
        if (parsed == null) {
            Toast.makeText(this, "Vui lòng nhập IP thiết bị hợp lệ", Toast.LENGTH_SHORT).show()
            return
        }
        if (mode == TvProvisioner.Mode.INSTALL_AND_CONFIGURE && apkSource == ApkSource.LOCAL_FILE && localApkFile == null) {
            Toast.makeText(this, "Vui lòng chọn gói cài đặt cục bộ trước", Toast.LENGTH_SHORT).show()
            return
        }
        if (!running.compareAndSet(false, true)) return

        stepOrder.clear()
        stepMap.clear()
        lastDiscovered = null
        views.beginProgress()

        val activeMode = mode
        val activeSource = apkSource
        val chosenLocal = localApkFile

        worker.execute {
            ParentDiag.info("AdbWizard", "start mode=$activeMode source=$activeSource target=${parsed.host}")
            try {
                val (apkToInstall, preferredFlavor) = resolveInstallArtifact(activeMode, activeSource, chosenLocal)
                val crypto = AdbCrypto.loadOrCreate(this)
                val result = TvProvisioner.provision(
                    ip = parsed.ip.trim('[', ']'),
                    port = parsed.port,
                    mode = activeMode,
                    apkFile = apkToInstall,
                    preferredFlavor = preferredFlavor,
                    crypto = crypto,
                    listener = object : TvProvisioner.Listener {
                        override fun onStep(update: TvProvisioner.StepUpdate) {
                            if (update.id == "connect" && update.state == TvProvisioner.StepState.OK) {
                                runOnUiThread { views.setApprovalBannerVisible(false) }
                            }
                            postStep(update)
                        }

                        override fun onWaitingForTvApproval(ip: String) {
                            runOnUiThread { views.setApprovalBannerVisible(true, scroll = true) }
                        }

                        override fun onPushProgress(percent: Int) {
                            // Tiến độ đã được đẩy qua onStep("push")
                        }
                    }
                )

                result.discoveredDevice?.let { found ->
                    DeviceStore.recordDiscovered(this, listOf(found))
                }

                ParentDiag.info("AdbWizard", "done success=${result.success} summary=${result.summary.take(160)}")
                runOnUiThread {
                    lastDiscovered = result.discoveredDevice
                    views.showSummary(
                        success = result.success,
                        text = result.summary,
                        showOpenConsole = result.discoveredDevice != null,
                        scroll = true
                    )
                }
            } catch (e: Exception) {
                val msg = e.message ?: "Thực hiện thất bại"
                ParentDiag.error("AdbWizard", "failed target=${parsed.host} msg=$msg", e)
                postStep(TvProvisioner.StepUpdate("fatal", "Giai đoạn chuẩn bị thất bại", TvProvisioner.StepState.FAIL, msg))
                runOnUiThread {
                    views.showSummary(success = false, text = msg, showOpenConsole = false)
                }
            } finally {
                running.set(false)
                runOnUiThread { syncModeAndSource() }
            }
        }
    }

    private fun resolveInstallArtifact(
        activeMode: TvProvisioner.Mode,
        activeSource: ApkSource,
        chosenLocal: File?
    ): Pair<File?, TvProvisioner.TargetFlavor?> {
        if (activeMode != TvProvisioner.Mode.INSTALL_AND_CONFIGURE) return null to null
        if (activeSource == ApkSource.LOCAL_FILE) {
            val pkg = chosenLocal?.let {
                @Suppress("DEPRECATION")
                packageManager.getPackageArchiveInfo(it.path, 0)?.packageName
            }
            val flavor = when (pkg) {
                TvProvisioner.PKG_TV -> TvProvisioner.TargetFlavor.TV
                TvProvisioner.PKG_MOBILE -> TvProvisioner.TargetFlavor.MOBILE
                else -> null
            }
            return chosenLocal to flavor
        }
        val flavor = if (activeSource == ApkSource.AUTO_TV) {
            TvProvisioner.TargetFlavor.TV
        } else {
            TvProvisioner.TargetFlavor.MOBILE
        }
        postStep(TvProvisioner.StepUpdate("download", "Lấy phiên bản mới nhất", TvProvisioner.StepState.RUNNING))
        val meta = ReleaseApkFetcher.fetchLatestMeta(flavor)
        postStep(TvProvisioner.StepUpdate("download", "Đang tải v${meta.version}", TvProvisioner.StepState.RUNNING, "0%"))
        val downloaded = ReleaseApkFetcher.downloadApk(this, meta) { pct ->
            postStep(TvProvisioner.StepUpdate("download", "Đang tải v${meta.version}", TvProvisioner.StepState.RUNNING, "$pct%"))
        }
        val sizeMb = String.format(Locale.US, "%.1f MB", downloaded.length() / (1024.0 * 1024.0))
        postStep(
            TvProvisioner.StepUpdate(
                "download",
                "Đã tải v${meta.version} ($sizeMb)",
                TvProvisioner.StepState.OK,
                meta.source
            )
        )
        return downloaded to flavor
    }

    private fun postStep(update: TvProvisioner.StepUpdate) {
        runOnUiThread {
            if (update.id !in stepMap) stepOrder.add(update.id)
            stepMap[update.id] = update
            views.renderSteps(stepOrder, stepMap)
        }
    }
}
