package com.studyontv.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

class StoreConfigThemeTest {

    @Test
    fun defaultConfigUsesKidsTheme() {
        assertEquals("kids", DEFAULT_THEME)
        assertEquals("kids", defaultConfigJson().getString("theme"))
    }

    @Test
    fun normalizeThemeMapsLegacyAndUnknownValuesCleanly() {
        assertEquals("kids", normalizeTheme(null))
        assertEquals("kids", normalizeTheme(""))
        assertEquals("kids", normalizeTheme("unknown"))
        assertEquals("kids", normalizeTheme("kids"))

        assertEquals("light", normalizeTheme("light"))
        assertEquals("light", normalizeTheme("daylight"))

        assertEquals("system", normalizeTheme("system"))

        assertEquals("dark", normalizeTheme("dark"))
        assertEquals("dark", normalizeTheme("midnight"))
        assertEquals("dark", normalizeTheme("nord"))
        assertEquals("dark", normalizeTheme("amber"))
    }

    @Test
    fun validateThemeAcceptsAllSupportedThemesAndRejectsOthers() {
        for (theme in listOf("kids", "dark", "light", "system")) {
            assertEquals(theme, validateTheme(theme))
        }
        val err = assertThrows(IllegalArgumentException::class.java) {
            validateTheme("midnight")
        }
        assertEquals("Giao diện phải là tiểu học (kids), tối, sáng hoặc theo hệ thống", err.message)
    }

    @Test
    fun tvUiPaletteForSelectsKidsLightDarkAndSystemCorrectly() {
        assertSame(TvUi.KIDS, TvUi.paletteFor("kids", systemNight = false))
        assertSame(TvUi.KIDS, TvUi.paletteFor("kids", systemNight = true))
        assertSame(TvUi.KIDS, TvUi.paletteFor("", systemNight = true))

        assertSame(TvUi.LIGHT, TvUi.paletteFor("light", systemNight = true))
        assertSame(TvUi.DARK, TvUi.paletteFor("dark", systemNight = false))

        assertSame(TvUi.LIGHT, TvUi.paletteFor("system", systemNight = false))
        assertSame(TvUi.DARK, TvUi.paletteFor("system", systemNight = true))
    }
}
