package com.studyontv.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApkExporterTest {

    @Test
    fun displayNameKeepsVersionAndEndsWithApk() {
        assertEquals("StudyOnTV-0.5.19.apk", ApkExporter.downloadDisplayName("0.5.19"))
        assertEquals("StudyOnTV-0.5.19.apk", ApkExporter.downloadDisplayName("  0.5.19 "))
    }

    @Test
    fun displayNameSanitizesCharactersMediaStoreWouldReject() {
        assertEquals("StudyOnTV-0.5.19-beta.apk", ApkExporter.downloadDisplayName("0.5.19 beta"))
        assertEquals("StudyOnTV-1-2.apk", ApkExporter.downloadDisplayName("1/2"))
        assertEquals("StudyOnTV-unknown.apk", ApkExporter.downloadDisplayName("   "))
    }

    @Test
    fun publicDownloadsRequiresAndroid10() {
        // Android 9 trở xuống ghi vào thư mục công cộng cần WRITE_EXTERNAL_STORAGE nên bỏ qua và dùng provider riêng
        assertFalse(ApkExporter.supportsPublicDownloads(28))
        assertTrue(ApkExporter.supportsPublicDownloads(29))
        assertTrue(ApkExporter.supportsPublicDownloads(34))
    }
}
