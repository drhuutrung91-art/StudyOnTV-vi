package com.studyontv.tv

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class UpdaterTest {
    @Before
    fun resetState() {
        Updater.resetInstallState()
    }

    @Test
    fun releaseVersionIsNewerThanSameCoreBeta() {
        assertTrue(Updater.isNewer("0.4.4", "0.4.4-beta"))
        assertTrue(Updater.isNewer("v0.4.4", "0.4.4-beta"))
        assertFalse(Updater.isNewer("0.4.4-beta", "0.4.4"))
        assertFalse(Updater.isNewer("0.4.4-beta", "0.4.4-beta"))
    }

    @Test
    fun comparesCoreMajorMinorPatchAndPreReleaseSegments() {
        assertTrue(Updater.isNewer("0.4.5", "0.4.4"))
        assertTrue(Updater.isNewer("0.4.5-beta", "0.4.4"))
        assertTrue(Updater.isNewer("0.5.0", "0.4.99"))
        assertTrue(Updater.isNewer("1.0.0", "0.9.9-beta"))
        assertFalse(Updater.isNewer("0.4.4", "0.4.4"))
        assertFalse(Updater.isNewer("0.4.3", "0.4.4-beta"))
        assertTrue(Updater.isNewer("0.4.4-beta.2", "0.4.4-beta.1"))
        assertFalse(Updater.isNewer("0.4.4-beta.1", "0.4.4-beta.2"))
        assertFalse(Updater.isNewer("", "0.4.4"))
    }

    @Test
    fun remoteInstallPreconditionBlocksLocalOnlyAndMissingUpdate() {
        val validInfo = Updater.Info(
            latest = "0.5.5",
            current = "0.5.4",
            force = false,
            notes = "notes",
            url = "https://github.com/drhuutrung91-art/StudyOnTV-vi/releases/download/v0.5.5/StudyOnTV-Android-TV-v0.5.5.apk"
        )
        val localOnlyRes = Updater.validateRemoteInstallPrecondition(localOnly = true, newerInfo = validInfo)
        assertEquals(403, localOnlyRes?.first)
        assertTrue(localOnlyRes!!.second.contains("Phiên bản chỉ cục bộ"))

        val noUpdateRes = Updater.validateRemoteInstallPrecondition(localOnly = false, newerInfo = null)
        assertEquals(400, noUpdateRes?.first)
        assertTrue(noUpdateRes!!.second.contains("chưa có phiên bản mới"))

        val blankUrlRes = Updater.validateRemoteInstallPrecondition(localOnly = false, newerInfo = validInfo.copy(url = ""))
        assertEquals(400, blankUrlRes?.first)

        assertNull(Updater.validateRemoteInstallPrecondition(localOnly = false, newerInfo = validInfo))
    }

    @Test
    fun remoteInstallStateMachinePreventsReentryAndSerializesStatusFields() {
        val t0 = 1_000_000L
        assertEquals("idle", Updater.currentInstallSnapshot(t0).state)
        assertTrue(Updater.tryBeginInstall("0.5.5", nowMs = t0))
        assertEquals("downloading", Updater.currentInstallSnapshot(t0).state)
        assertEquals("0.5.5", Updater.currentInstallSnapshot(t0).version)

        // Concurrent re-entry while downloading must be rejected
        assertFalse(Updater.tryBeginInstall("0.5.5", nowMs = t0 + 1_000L))

        Updater.updateInstallState("installing", 150, "Vui lòng xác nhận cài đặt trên thiết bị", "0.5.5", nowMs = t0 + 5_000L)
        val json = Updater.appendInstallStatus(JSONObject(), Updater.currentInstallSnapshot(t0 + 6_000L))
        assertEquals("installing", json.getString("installState"))
        assertEquals(100, json.getInt("installProgress"))
        assertEquals("Vui lòng xác nhận cài đặt trên thiết bị", json.getString("installMessage"))
        assertEquals("0.5.5", json.getString("installVersion"))

        // Concurrent re-entry while installing within cooldown (15s) must be rejected
        assertFalse(Updater.tryBeginInstall("0.5.5", nowMs = t0 + 5_000L + Updater.INSTALLING_RETRY_COOLDOWN_MS - 1L))

        // After cooldown elapses (e.g. user canceled installer or Android 10+ silently blocked background start), retry is allowed
        assertTrue(Updater.tryBeginInstall("0.5.5", nowMs = t0 + 5_000L + Updater.INSTALLING_RETRY_COOLDOWN_MS))
        assertEquals("downloading", Updater.currentInstallSnapshot(t0 + 5_000L + Updater.INSTALLING_RETRY_COOLDOWN_MS).state)

        // After error, retry is allowed immediately
        Updater.updateInstallState("error", 0, "Mất kết nối mạng", "0.5.5", nowMs = t0 + 30_000L)
        assertTrue(Updater.tryBeginInstall("0.5.5", nowMs = t0 + 30_001L))
        assertEquals("downloading", Updater.currentInstallSnapshot(t0 + 30_001L).state)
    }

    @Test
    fun installingStateAutoConvergesToRetryableErrorAfterTtl() {
        val t0 = 2_000_000L
        Updater.updateInstallState("installing", 100, "Vui lòng xác nhận cài đặt trên màn hình thiết bị", "0.5.5", nowMs = t0)
        // Before TTL (60s): remains installing
        assertEquals("installing", Updater.currentInstallSnapshot(t0 + Updater.INSTALLING_TTL_MS - 1L).state)
        // At/after TTL: converts to visible, retryable error so parent panel doesn't silently hide outcome
        val expired = Updater.currentInstallSnapshot(t0 + Updater.INSTALLING_TTL_MS)
        assertEquals("error", expired.state)
        assertEquals(100, expired.progress)
        assertTrue(expired.message.contains("Thử lại cập nhật"))
        assertTrue(Updater.tryBeginInstall("0.5.5", nowMs = t0 + Updater.INSTALLING_TTL_MS + 1L))
    }

    @Test
    fun restoredInstallingSnapshotRespectsHandoffGraceAndWaitingUserConfirmWindow() {
        val t0 = 5_000_000L
        val installing = Updater.InstallSnapshot(
            state = "installing",
            progress = 100,
            message = "Vui lòng xác nhận cài đặt trên màn hình thiết bị",
            version = "0.6.2",
            updatedAtMs = t0
        )

        val withinGrace = InstallStateStore.reconcile(installing, "0.5.20", t0 + 10_000L)
        assertEquals("installing", withinGrace?.state)
        assertEquals("0.6.2", withinGrace?.version)
        assertEquals(t0, withinGrace?.updatedAtMs)

        val waiting = installing.copy(waitingUser = true)
        val restoredWaiting = InstallStateStore.reconcile(waiting, "0.5.20", t0 + Updater.CONFIRM_TTL_MS - 1_000L)
        assertEquals("installing", restoredWaiting?.state)
        assertTrue(restoredWaiting?.waitingUser == true)
        assertTrue(restoredWaiting!!.message.contains("Tiếp tục cập nhật"))

        val restoredBySession = InstallStateStore.reconcile(
            installing,
            "0.5.20",
            t0 + Updater.HANDOFF_RESTORE_GRACE_MS + 60_000L,
            hasActiveSession = true
        )
        assertEquals("installing", restoredBySession?.state)
        assertTrue(restoredBySession?.waitingUser == true)

        val expiredGrace = InstallStateStore.reconcile(installing, "0.5.20", t0 + Updater.HANDOFF_RESTORE_GRACE_MS + 1_000L)
        assertEquals("error", expiredGrace?.state)
        assertEquals("0.6.2", expiredGrace?.version)
        assertTrue(expiredGrace!!.message.contains("chưa hoàn tất"))
        assertTrue(expiredGrace.message.contains("0.6.2"))

        val expiredConfirm = InstallStateStore.reconcile(waiting, "0.5.20", t0 + Updater.CONFIRM_TTL_MS + 1_000L)
        assertEquals("error", expiredConfirm?.state)
        assertFalse(expiredConfirm?.waitingUser == true)

        assertNull(InstallStateStore.reconcile(installing, "0.6.2", t0 + 10_000L))
        assertNull(InstallStateStore.reconcile(waiting, "0.6.3", t0 + 10_000L))

        val failed = installing.copy(state = "error", message = "Cài đặt đã bị hủy")
        assertEquals(failed, InstallStateStore.reconcile(failed, "0.5.20", t0 + 10_000L))
        assertNull(InstallStateStore.reconcile(failed, "0.6.2", t0 + 10_000L))

        assertNull(InstallStateStore.reconcile(Updater.InstallSnapshot(), "0.5.20", t0))
        assertNull(InstallStateStore.reconcile(installing.copy(state = "downloading"), "0.5.20", t0))
    }

    @Test
    fun waitingUserBlocksDuplicateInstallSessionsAndWorksFromIdle() {
        val t0 = 6_000_000L
        Updater.resetInstallState()
        Updater.onInstallPendingUserAction(nowMs = t0, version = "0.6.3")
        val snap = Updater.currentInstallSnapshot(t0 + 1_000L)
        assertEquals("installing", snap.state)
        assertTrue(snap.waitingUser)
        assertEquals("0.6.3", snap.version)

        assertFalse(Updater.tryBeginInstall("0.6.3", nowMs = t0 + Updater.INSTALLING_RETRY_COOLDOWN_MS + 5_000L))
        assertFalse(Updater.tryBeginInstall("0.6.3", nowMs = t0 + Updater.CONFIRM_TTL_MS - 1L))
        val expired = Updater.currentInstallSnapshot(t0 + Updater.CONFIRM_TTL_MS)
        assertEquals("error", expired.state)
        assertTrue(Updater.tryBeginInstall("0.6.3", nowMs = t0 + Updater.CONFIRM_TTL_MS + 1L))
    }

    @Test
    fun resolveSilentCapabilityCoversAllThreeModes() {
        val pkg = "com.studyontv.tv"
        // Device Owner always wins (Android 9+ / API 28+)
        assertEquals(Updater.SILENT_DEVICE_OWNER, Updater.resolveSilentCapability(true, 28, null, pkg))
        assertEquals(Updater.SILENT_DEVICE_OWNER, Updater.resolveSilentCapability(true, 34, pkg, pkg))

        // Android 12+ (API 31+) installed by self -> self_update
        assertEquals(Updater.SILENT_SELF_UPDATE, Updater.resolveSilentCapability(false, 31, pkg, pkg))
        assertEquals(Updater.SILENT_SELF_UPDATE, Updater.resolveSilentCapability(false, 34, pkg, pkg))

        // Below Android 12 -> confirm even if installer matches
        assertEquals(Updater.SILENT_CONFIRM, Updater.resolveSilentCapability(false, 30, pkg, pkg))

        // Android 12+ installed by store / adb / unknown -> confirm
        assertEquals(Updater.SILENT_CONFIRM, Updater.resolveSilentCapability(false, 34, "com.android.vending", pkg))
        assertEquals(Updater.SILENT_CONFIRM, Updater.resolveSilentCapability(false, 34, null, pkg))
        assertEquals(Updater.SILENT_CONFIRM, Updater.resolveSilentCapability(false, 34, "", ""))
    }

    @Test
    fun checkApkReadyValidatesFileVersionAndSha256() {
        val sha = "a1b2c3d4e5f6"
        // Exact match (case-insensitive SHA-256)
        assertTrue(Updater.checkApkReady(true, 1024L, "0.5.6", sha, "0.5.6", "A1B2C3D4E5F6"))
        // Empty expected SHA-256 passes when file + version match
        assertTrue(Updater.checkApkReady(true, 1024L, "0.5.6", "", "0.5.6", ""))
        // Missing or empty file fails
        assertFalse(Updater.checkApkReady(false, 1024L, "0.5.6", sha, "0.5.6", sha))
        assertFalse(Updater.checkApkReady(true, 0L, "0.5.6", sha, "0.5.6", sha))
        // Version mismatch or blank version fails
        assertFalse(Updater.checkApkReady(true, 1024L, "0.5.6", sha, "0.5.5", sha))
        assertFalse(Updater.checkApkReady(true, 1024L, "", sha, "", sha))
        // SHA-256 mismatch fails
        assertFalse(Updater.checkApkReady(true, 1024L, "0.5.6", sha, "0.5.6", "deadbeef"))
        assertFalse(Updater.checkApkReady(true, 1024L, "0.5.6", sha, "0.5.6", ""))
    }

    @Test
    fun autoDownloadAndPreDownloadEnforceLocalOnlyIsolation() {
        // EU Local-Only always forces autoDownload = false
        assertFalse(Updater.resolveAutoDownloadSetting(requested = true, localOnly = true))
        assertFalse(Updater.resolveAutoDownloadSetting(requested = false, localOnly = true))
        assertTrue(Updater.resolveAutoDownloadSetting(requested = true, localOnly = false))
        assertFalse(Updater.resolveAutoDownloadSetting(requested = false, localOnly = false))

        val info = Updater.Info(
            latest = "0.5.6",
            current = "0.5.5",
            force = false,
            notes = "notes",
            url = "https://github.com/drhuutrung91-art/StudyOnTV-vi/releases/download/v0.5.6/StudyOnTV-Android-TV-v0.5.6.apk",
            sha256 = "abc123"
        )
        assertTrue(Updater.shouldPreDownload(localOnly = false, autoDownload = true, newerInfo = info, apkReady = false))
        assertFalse(Updater.shouldPreDownload(localOnly = true, autoDownload = true, newerInfo = info, apkReady = false))
        assertFalse(Updater.shouldPreDownload(localOnly = false, autoDownload = false, newerInfo = info, apkReady = false))
        assertFalse(Updater.shouldPreDownload(localOnly = false, autoDownload = true, newerInfo = null, apkReady = false))
        assertFalse(Updater.shouldPreDownload(localOnly = false, autoDownload = true, newerInfo = info.copy(url = ""), apkReady = false))
        assertFalse(Updater.shouldPreDownload(localOnly = false, autoDownload = true, newerInfo = info, apkReady = true))
    }

    @Test
    fun installReceiverCallbacksSyncUpdaterState() {
        val t0 = 3_000_000L
        Updater.updateInstallState("installing", 100, "Đang cài đặt ngầm ở chế độ nền v0.5.6…", "0.5.6", nowMs = t0)

        Updater.onInstallPendingUserAction(nowMs = t0 + 1_000L)
        val pending = Updater.currentInstallSnapshot(t0 + 1_000L)
        assertEquals("installing", pending.state)
        assertTrue(pending.message.contains("xác nhận cài đặt"))
        assertEquals("0.5.6", pending.version)

        Updater.onInstallResult(success = false, message = "Cài đặt đã bị hủy", nowMs = t0 + 2_000L)
        val failed = Updater.currentInstallSnapshot(t0 + 2_000L)
        assertEquals("error", failed.state)
        assertEquals("Cài đặt đã bị hủy", failed.message)
        assertEquals("0.5.6", failed.version)

        Updater.updateInstallState("installing", 100, "Đang cài đặt ngầm ở chế độ nền v0.5.6…", "0.5.6", nowMs = t0 + 3_000L)
        Updater.onInstallResult(success = true, message = "Cài đặt thành công", nowMs = t0 + 4_000L)
        val done = Updater.currentInstallSnapshot(t0 + 4_000L)
        assertEquals("idle", done.state)
        assertEquals(0, done.progress)
    }

    @Test
    fun compareAndUpdateInstallStateDoesNotOverwriteEarlierReceiverCallback() {
        val t0 = 4_000_000L
        // Normal path: no receiver callback intervened -> CAS updates message
        val before1 = Updater.updateInstallState("installing", 100, "Đang cài đặt ngầm ở chế độ nền v0.5.6…", "0.5.6", nowMs = t0)
        assertTrue(Updater.compareAndUpdateInstallState(before1, "installing", 100, "Đã gửi cập nhật ngầm ở chế độ nền", "0.5.6", nowMs = t0 + 100L))
        assertEquals("Đã gửi cập nhật ngầm ở chế độ nền", Updater.currentInstallSnapshot(t0 + 100L).message)

        // Race path 1: receiver reports failure BEFORE install() returns -> CAS must NOT overwrite error back to installing
        val before2 = Updater.updateInstallState("installing", 100, "Đang cài đặt ngầm ở chế độ nền v0.5.6…", "0.5.6", nowMs = t0 + 200L)
        Updater.onInstallResult(success = false, message = "Cài đặt đã bị hủy", nowMs = t0 + 250L)
        assertFalse(Updater.compareAndUpdateInstallState(before2, "installing", 100, "Đã gửi cập nhật ngầm ở chế độ nền", "0.5.6", nowMs = t0 + 300L))
        val afterRace1 = Updater.currentInstallSnapshot(t0 + 300L)
        assertEquals("error", afterRace1.state)
        assertEquals("Cài đặt đã bị hủy", afterRace1.message)

        // Race path 2: receiver reports STATUS_PENDING_USER_ACTION BEFORE install() returns -> CAS must NOT overwrite confirm prompt
        val before3 = Updater.updateInstallState("installing", 100, "Đang cài đặt ngầm ở chế độ nền v0.5.6…", "0.5.6", nowMs = t0 + 400L)
        Updater.onInstallPendingUserAction(nowMs = t0 + 450L)
        assertFalse(Updater.compareAndUpdateInstallState(before3, "installing", 100, "Đã gửi cập nhật ngầm ở chế độ nền", "0.5.6", nowMs = t0 + 500L))
        val afterRace2 = Updater.currentInstallSnapshot(t0 + 500L)
        assertEquals("installing", afterRace2.state)
        assertTrue(afterRace2.message.contains("xác nhận cài đặt"))
    }

    @Test
    fun validateSignatureSetsAllowsMatchAndEmptyRomFallbackRejectsMismatch() {
        val certA = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        val certB = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"

        // Exact match passes
        assertNull(ApkInstaller.validateSignatureSets(setOf(certA), setOf(certA)))
        // Overlapping multi-signer / key rotation history passes
        assertNull(ApkInstaller.validateSignatureSets(setOf(certA, certB), setOf(certB)))
        // Genuine mismatch when both sides parsed certificates must be rejected
        val mismatch = ApkInstaller.validateSignatureSets(setOf(certA), setOf(certB))
        assertTrue(mismatch != null && mismatch.contains("Chữ ký gói cài đặt không khớp với phiên bản hiện tại"))
        // Android 9/10 ROM bug: archive signature parse returns empty -> defer to OS PackageInstaller instead of false rejection
        assertNull(ApkInstaller.validateSignatureSets(setOf(certA), emptySet()))
        assertNull(ApkInstaller.validateSignatureSets(emptySet(), setOf(certA)))
        assertNull(ApkInstaller.validateSignatureSets(emptySet(), emptySet()))
    }

    @Test
    fun devicePromptWaitsForReadyApkWhenAutoDownloadEnabled() {
        // Khi bật tự động tải nền: chưa tải xong thì chưa làm phiền, tải xong mới nhắc; cập nhật bắt buộc luôn nhắc ngay
        assertFalse(Updater.shouldPromptOnDevice(autoDownload = true, apkReady = false, force = false))
        assertTrue(Updater.shouldPromptOnDevice(autoDownload = true, apkReady = true, force = false))
        assertTrue(Updater.shouldPromptOnDevice(autoDownload = true, apkReady = false, force = true))
        // Khi tắt tự động tải nền thì nhắc ngay lập tức
        assertTrue(Updater.shouldPromptOnDevice(autoDownload = false, apkReady = false, force = false))
    }

    @Test
    fun preDownloadRetryRespectsCooldownAndResetsOnNewVersion() {
        val t0 = 5_000_000L
        assertTrue(Updater.canRetryPreDownload(0L, "", "0.5.13", t0))
        assertFalse(Updater.canRetryPreDownload(t0, "0.5.13", "0.5.13", t0 + UpdateDownload.PRE_DOWNLOAD_RETRY_COOLDOWN_MS - 1L))
        assertTrue(Updater.canRetryPreDownload(t0, "0.5.13", "0.5.13", t0 + UpdateDownload.PRE_DOWNLOAD_RETRY_COOLDOWN_MS))
        assertTrue(Updater.canRetryPreDownload(t0, "0.5.13", "0.5.14", t0 + 1_000L))
    }
}
