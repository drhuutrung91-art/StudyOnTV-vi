package com.studyontv.parent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TvProvisionerAndLanTest {

    @Test
    fun privateLanIpValidationRejectsPublicLoopbackAndOctal() {
        assertTrue(LanNet.isPrivateLanIp("10.0.0.1"))
        assertTrue(LanNet.isPrivateLanIp("172.16.0.1"))
        assertTrue(LanNet.isPrivateLanIp("172.31.255.254"))
        assertTrue(LanNet.isPrivateLanIp("192.168.31.85"))

        assertFalse(LanNet.isPrivateLanIp("8.8.8.8"))
        assertFalse(LanNet.isPrivateLanIp("127.0.0.1"))
        assertFalse(LanNet.isPrivateLanIp("169.254.1.10"))
        assertFalse(LanNet.isPrivateLanIp("172.15.0.1"))
        assertFalse(LanNet.isPrivateLanIp("172.32.0.1"))
        assertFalse(LanNet.isPrivateLanIp("192.168.01.1"))
        assertFalse(LanNet.isPrivateLanIp("192.168.1.256"))
        assertFalse(LanNet.isPrivateLanIp("example.com"))
    }

    @Test
    fun parsePrivateLanHostHandlesPrefixesPathsAndPorts() {
        assertEquals(LanNet.ParsedHost("192.168.31.85", 8099), LanNet.parsePrivateLanHost("192.168.31.85"))
        assertEquals(
            LanNet.ParsedHost("192.168.31.85", 5555),
            LanNet.parsePrivateLanHost("http://192.168.31.85:5555/admin/", 8099)
        )
        assertNull(LanNet.parsePrivateLanHost("192.168.31.85:80"))
        assertNull(LanNet.parsePrivateLanHost("8.8.8.8:8099"))
        assertNull(LanNet.parsePrivateLanHost("192.168.31.85:70000"))
    }

    @Test
    fun parsePeerPacketValidatesMagicAndPrivateSender() {
        val json = """{"magic":"SOTV_PEER_V1","id":"dev-1","name":"TV phòng khách","port":8099,"version":"0.5.9","isTv":true,"questions":42}"""
        val bytes = json.toByteArray(Charsets.UTF_8)

        val ok = LanNet.parsePeerPacket(bytes, bytes.size, "192.168.1.50", nowMs = 1000L)
        assertNotNull(ok)
        assertEquals("dev-1", ok!!.id)
        assertEquals("TV phòng khách", ok.name)
        assertEquals(42, ok.questions)

        assertNull(LanNet.parsePeerPacket(bytes, bytes.size, "8.8.8.8"))
        val badMagic = """{"magic":"OTHER","port":8099}""".toByteArray()
        assertNull(LanNet.parsePeerPacket(badMagic, badMagic.size, "192.168.1.50"))
    }

    @Test
    fun buildSubnetScanIpsExcludesSelfAndCovers253Hosts() {
        val ips = LanNet.buildSubnetScanIps(listOf("192.168.31.85"))
        assertEquals(253, ips.size)
        assertFalse(ips.contains("192.168.31.85"))
        assertTrue(ips.contains("192.168.31.1"))
        assertTrue(ips.contains("192.168.31.254"))
    }

    @Test
    fun deviceStoreMergeTracksIpChangeAndPreservesPin() {
        val existing = listOf(
            DeviceStore.SavedDevice(
                id = "tv-001",
                name = "TV phòng khách",
                ip = "192.168.31.10",
                port = 8099,
                version = "0.5.8",
                pinned = true,
                lastSeenAt = 100L
            ),
            DeviceStore.SavedDevice(
                id = "pad-002",
                name = "Máy tính bảng học tập",
                ip = "192.168.31.20",
                port = 8099,
                version = "0.5.9",
                pinned = false,
                lastSeenAt = 500L
            )
        )
        val discovered = listOf(
            LanNet.DiscoveredDevice("tv-001", "TV phòng khách", "192.168.31.99", 8099, "0.5.9", true, 120, lastSeenAt = 300L)
        )

        val merged = DeviceStore.mergeDiscovered(existing, discovered)
        assertEquals(2, merged.size)
        // Thiết bị được ghim vẫn xếp đầu tiên và IP tự động cập nhật thành 192.168.31.99
        assertEquals("tv-001", merged[0].id)
        assertEquals("192.168.31.99", merged[0].ip)
        assertEquals("0.5.9", merged[0].version)
        assertTrue(merged[0].pinned)
        assertEquals("pad-002", merged[1].id)
    }

    @Test
    fun mergeAccessibilityServicesPreservesExistingAndDeduplicates() {
        val target = "com.studyontv.tv/com.studyontv.tv.WatchAccessibilityService"

        assertEquals(target, TvProvisioner.mergeAccessibilityServices(null, target))
        assertEquals(target, TvProvisioner.mergeAccessibilityServices("null\n", target))

        val withTalkBack = "com.google.android.marvin.talkback/.TalkBackService"
        assertEquals(
            "$withTalkBack:$target",
            TvProvisioner.mergeAccessibilityServices(withTalkBack, target)
        )

        // Không thêm trùng nếu đã tồn tại tên lớp dạng rút gọn
        val alreadyShort = "$withTalkBack:com.studyontv.tv/.WatchAccessibilityService"
        assertEquals(alreadyShort, TvProvisioner.mergeAccessibilityServices(alreadyShort, target))
    }

    @Test
    fun detectIsTvAndResolveTargetPackage() {
        assertTrue(TvProvisioner.detectIsTv("tv,nosdcard", ""))
        assertTrue(TvProvisioner.detectIsTv("default", "feature:android.software.leanback"))
        assertFalse(TvProvisioner.detectIsTv("tablet", "feature:android.hardware.touchscreen"))

        val tvWithApp = TvProvisioner.DeviceInfo("Xiaomi", "MiTV", 28, isTv = true, tvInstalled = true, mobileInstalled = false)
        assertEquals(
            TvProvisioner.PKG_TV,
            TvProvisioner.resolveTargetPackage(TvProvisioner.Mode.FIX_PERMISSIONS_ONLY, null, tvWithApp)
        )
        val emptyTv = tvWithApp.copy(tvInstalled = false)
        assertNull(TvProvisioner.resolveTargetPackage(TvProvisioner.Mode.FIX_PERMISSIONS_ONLY, null, emptyTv))
        assertEquals(
            TvProvisioner.PKG_TV,
            TvProvisioner.resolveTargetPackage(TvProvisioner.Mode.INSTALL_AND_CONFIGURE, null, emptyTv)
        )
    }

    @Test
    fun parseInstallOutputClassifiesSuccessAndCommonFailures() {
        assertTrue(TvProvisioner.parseInstallOutput("Success\n").success)

        val cert = TvProvisioner.parseInstallOutput("Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE: signatures do not match]")
        assertFalse(cert.success)
        assertTrue(cert.message.contains("Chữ ký không khớp"))

        val storage = TvProvisioner.parseInstallOutput("Failure [INSTALL_FAILED_INSUFFICIENT_STORAGE]")
        assertFalse(storage.success)
        assertTrue(storage.message.contains("Không đủ dung lượng"))

        val restricted = TvProvisioner.parseInstallOutput("Failure [INSTALL_FAILED_USER_RESTRICTED: Install canceled by user]")
        assertFalse(restricted.success)
        assertTrue(restricted.message.contains("chặn cài đặt"))
    }

    @Test
    fun buildPermissionPlanAdaptsToAndroidSdk() {
        val api21 = TvProvisioner.buildPermissionPlan(TvProvisioner.PKG_TV, 21, "a/b", "com.studyontv.tv/com.studyontv.tv.RevivalListener")
        assertFalse(api21.any { it.id == "perm_install" })
        assertFalse(api21.any { it.id == "perm_battery" })
        assertTrue(api21.any { it.command.contains("GET_USAGE_STATS") })
        val api21Revival = api21.first { it.id == "perm_revival" }
        assertTrue(api21Revival.command.contains("enabled_notification_listeners"))

        val api29 = TvProvisioner.buildPermissionPlan(TvProvisioner.PKG_TV, 29, "a/b", "other/.L:com.studyontv.tv/com.studyontv.tv.RevivalListener")
        assertTrue(api29.any { it.id == "perm_install" })
        assertTrue(api29.any { it.id == "perm_battery" })
        assertTrue(api29.any { it.command.contains("WRITE_SECURE_SETTINGS") })
        val api29Revival = api29.first { it.id == "perm_revival" }
        assertEquals("cmd notification allow_listener com.studyontv.tv/com.studyontv.tv.RevivalListener", api29Revival.command)
        assertTrue(api29Revival.fallbackCommand!!.contains("enabled_notification_listeners"))
        assertFalse(api29.any { it.id == "perm_notify" })

        val api33 = TvProvisioner.buildPermissionPlan(TvProvisioner.PKG_TV, 33, "a/b")
        assertTrue(api33.any { it.id == "perm_notify" && it.command.contains("POST_NOTIFICATIONS") })
        assertTrue(api33.any { it.id == "perm_revival" })

        assertTrue(TvProvisioner.isCommandOutputError("Unknown command: allow_listener"))
        assertEquals(
            "com.vendor/.Listener:com.studyontv.tv/com.studyontv.tv.RevivalListener",
            TvProvisioner.mergeNotificationListeners(
                "com.vendor/.Listener:null:bad;cmd",
                "com.studyontv.tv/com.studyontv.tv.RevivalListener"
            )
        )
        assertEquals(
            "com.vendor/.Listener:com.studyontv.tv/.RevivalListener",
            TvProvisioner.mergeNotificationListeners(
                "com.vendor/.Listener:com.studyontv.tv/.RevivalListener",
                "com.studyontv.tv/com.studyontv.tv.RevivalListener"
            )
        )
    }

    @Test
    fun deviceStoreValidatesSessionTokenFormat() {
        assertTrue(DeviceStore.isValidSessionToken("a".repeat(64)))
        assertTrue(DeviceStore.isValidSessionToken("0123456789abcdef".repeat(4)))
        assertFalse(DeviceStore.isValidSessionToken(""))
        assertFalse(DeviceStore.isValidSessionToken("a".repeat(63)))
        assertFalse(DeviceStore.isValidSessionToken("g".repeat(64)))
        assertFalse(DeviceStore.isValidSessionToken("A".repeat(64)))
    }

    @Test
    fun resolveFileChooserMimeTypeNeverRestrictsDocumentOrJsonToNarrowMime() {
        assertEquals("*/*", DeviceConsoleActivity.resolveFileChooserMimeType(null))
        assertEquals("*/*", DeviceConsoleActivity.resolveFileChooserMimeType(emptyArray()))
        assertEquals(
            "*/*",
            DeviceConsoleActivity.resolveFileChooserMimeType(arrayOf(".json", ".docx", ".pdf", ".txt", "application/json"))
        )
        assertEquals(
            "*/*",
            DeviceConsoleActivity.resolveFileChooserMimeType(arrayOf(".json,.docx,.pdf,.txt,application/json"))
        )
        assertEquals("*/*", DeviceConsoleActivity.resolveFileChooserMimeType(arrayOf(".json", "application/json")))
        assertEquals("image/*", DeviceConsoleActivity.resolveFileChooserMimeType(arrayOf("image/*")))
        assertEquals("image/*", DeviceConsoleActivity.resolveFileChooserMimeType(arrayOf(".png", ".jpg", "image/webp")))
        assertEquals("audio/*", DeviceConsoleActivity.resolveFileChooserMimeType(arrayOf("audio/*")))
    }

    @Test
    fun parentDiagOssKeyRotationAndCrashRetryInvariants() {
        assertTrue(ParentDiag.isAliyunOssEndpoint("https://sotv-logs-bj.oss-cn-beijing.aliyuncs.com"))
        assertFalse(ParentDiag.isAliyunOssEndpoint("https://worker.example.com/upload"))
        assertFalse(ParentDiag.isAliyunOssEndpoint("not-a-url"))

        val key = ParentDiag.ossObjectKey("parent-crash", nowMillis = 1_764_300_000_000L)
        assertTrue(key.startsWith("logs/20251128/1764300000_"))
        assertTrue(key.contains("_parent-crash_"))
        assertTrue(key.endsWith(".zip"))

        val tmpDir = kotlin.io.path.createTempDirectory("parent-diag-test").toFile()
        try {
            val current = java.io.File(tmpDir, "parent.log")
            current.writeText("x".repeat(120))
            ParentDiag.rotateInDir(tmpDir, maxBytes = 100L, keep = 2)
            assertFalse(current.exists())
            assertTrue(java.io.File(tmpDir, "parent.log.1").exists())
        } finally {
            tmpDir.deleteRecursively()
        }

        var writtenBack = ""
        val failed = ParentDiag.runPendingCrashUpload(
            readAndClear = { "RuntimeException: boom" },
            writePending = { writtenBack = it },
            buildZip = { byteArrayOf(1, 2, 3) },
            upload = { 503 }
        )
        assertFalse(failed)
        assertEquals("RuntimeException: boom", writtenBack)

        writtenBack = ""
        val ok = ParentDiag.runPendingCrashUpload(
            readAndClear = { "RuntimeException: boom" },
            writePending = { writtenBack = it },
            buildZip = { byteArrayOf(1, 2, 3) },
            upload = { 200 }
        )
        assertTrue(ok)
        assertEquals("", writtenBack)
    }

    @Test
    fun parentUpdaterSemVerAndManifestGitHubRelease() {
        assertTrue(ParentUpdater.isNewer("0.5.15", "0.5.14"))
        assertTrue(ParentUpdater.isNewer("0.5.14", "0.5.14-beta"))
        assertFalse(ParentUpdater.isNewer("0.5.14", "0.5.14"))
        assertFalse(ParentUpdater.isNewer("0.5.13", "0.5.14"))

        val releaseUrl = "https://github.com/drhuutrung91-art/StudyOnTV-vi/releases/download/v0.5.15/StudyOnTV-Parent-v0.5.15.apk"
        val manifest = """
            {
              "version": "0.5.15",
              "versionCode": 62,
              "notes": "Sửa một số lỗi",
              "assets": {
                "parent": {
                  "url": "$releaseUrl"
                }
              }
            }
        """.trimIndent()
        val parsed = ParentUpdater.parseManifestUpdate(manifest, "0.5.14", 61)
        assertNotNull(parsed)
        assertEquals("0.5.15", parsed!!.version)
        assertEquals(releaseUrl, parsed.pageUrl)
        assertEquals(ParentUpdater.RELEASES_FALLBACK_URL, parsed.fallbackUrl)
        assertEquals("GitHub Release", parsed.source)

        // Khi phiên bản hiện tại bằng hoặc mới hơn thì trả về null
        assertNull(ParentUpdater.parseManifestUpdate(manifest, "0.5.15", 62))
        assertNull(ParentUpdater.parseManifestUpdate(manifest, "0.5.16", 63))

        // Hỗ trợ fallback về trang GitHub Releases khi link asset không hợp lệ
        assertEquals(releaseUrl, ParentUpdater.resolveDownloadUrl(releaseUrl))
        assertEquals(
            ParentUpdater.RELEASES_FALLBACK_URL,
            ParentUpdater.resolveDownloadUrl("http://insecure.example")
        )
    }

    @Test
    fun parseManualHostSupportsAnySubnetAndDomainWhileAutoScanStaysPrivateLan() {
        // Cho phép Tailscale / CGNAT, IP công cộng, tên miền, reverse proxy HTTPS, IPv6
        assertEquals(LanNet.ParsedHost("100.64.12.34", 8099, "http"), LanNet.parseManualHost("100.64.12.34", localOnly = false))
        assertEquals(LanNet.ParsedHost("47.92.1.2", 18099, "http"), LanNet.parseManualHost("47.92.1.2:18099", localOnly = false))
        assertEquals(LanNet.ParsedHost("tv.myhome.example", 8099, "http"), LanNet.parseManualHost("tv.myhome.example", localOnly = false))
        assertEquals(LanNet.ParsedHost("tv.myhome.example", 443, "https"), LanNet.parseManualHost("https://tv.myhome.example/admin/", localOnly = false))
        assertEquals("https://tv.myhome.example/admin/", LanNet.parseManualHost("https://tv.myhome.example", localOnly = false)!!.adminUrl)
        assertEquals(LanNet.ParsedHost("tv.myhome.example", 8443, "https"), LanNet.parseManualHost("https://tv.myhome.example:8443", localOnly = false))
        assertEquals(LanNet.ParsedHost("[fd7a:115c::1]", 8099, "http"), LanNet.parseManualHost("[fd7a:115c::1]", localOnly = false))

        // Vẫn từ chối loopback, cloud metadata, giao thức không hợp lệ, userinfo và IP bát phân giả mạo
        for (bad in listOf("127.0.0.1", "0.0.0.0:8099", "169.254.169.254:8099", "localhost:8099", "[::1]:8099", "[fe80::1]:8099", "192.168.01.1:8099", "ftp://tv.example.com", "user@tv.example.com")) {
            assertNull("Should reject $bad", LanNet.parseManualHost(bad, localOnly = false))
        }

        // EU Local-Only bắt buộc giới hạn trong mạng LAN riêng RFC1918
        assertNull(LanNet.parseManualHost("100.64.12.34", localOnly = true))
        assertNull(LanNet.parseManualHost("https://tv.myhome.example", localOnly = true))
        assertNotNull(LanNet.parseManualHost("192.168.31.85", localOnly = true))

        // Lưu trữ và gộp trong DeviceStore hỗ trợ tên miền / Tailscale / HTTPS thêm thủ công
        val remote = LanNet.DiscoveredDevice("ts-1", "TV ở quê", "tv.myhome.example", 443, "0.5.14", true, 66, lastSeenAt = 2000L, scheme = "https")
        val merged = DeviceStore.mergeDiscovered(emptyList(), listOf(remote))
        assertEquals(1, merged.size)
        assertEquals("https://tv.myhome.example/admin/", merged[0].adminUrl)
        val reloaded = DeviceStore.SavedDevice.fromJson(merged[0].toJson())
        assertNotNull(reloaded)
        assertEquals("https", reloaded!!.scheme)
        assertEquals(443, reloaded.port)
    }
}
