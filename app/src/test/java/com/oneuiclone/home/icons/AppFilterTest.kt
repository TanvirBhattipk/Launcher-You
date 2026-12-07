package com.oneuiclone.home.icons

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppFilterTest {

    @Test
    fun parsesExactComponentRelativeClassAndPackageFallback() {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <resources>
                <item component="ComponentInfo{com.whatsapp/com.whatsapp.Main}" drawable="whatsapp" />
                <item component="ComponentInfo{com.whatsapp/.SettingsActivity}" drawable="whatsapp_alt" />
                <item component="ComponentInfo{com.spotify.music/.MainActivity}" drawable="spotify" />
                <item component="ComponentInfo{com.example.pkgonly}" drawable="pkg_only" />
            </resources>
        """.trimIndent()

        val filter = AppFilterParser.parseXml(xml)

        // Exact component match wins
        assertEquals("whatsapp", filter.drawableFor("com.whatsapp", "com.whatsapp.Main"))
        // Relative .Class expanded against package
        assertEquals("whatsapp_alt", filter.drawableFor("com.whatsapp", "com.whatsapp.SettingsActivity"))
        assertEquals("whatsapp_alt", filter.drawableFor("com.whatsapp", ".SettingsActivity"))
        assertEquals("spotify", filter.drawableFor("com.spotify.music", "com.spotify.music.MainActivity"))
        // Unknown activity falls back to package's first entry
        assertEquals("whatsapp", filter.drawableFor("com.whatsapp", "com.whatsapp.SomeNewLauncherActivity"))
        assertEquals("spotify", filter.drawableFor("com.spotify.music", "com.spotify.music.AliasActivity"))
        // Package-only entry resolves for any activity in that package
        assertEquals("pkg_only", filter.drawableFor("com.example.pkgonly", "com.example.pkgonly.Home"))
        // Unthemed package returns null
        assertNull(filter.drawableFor("com.unthemed.app", "com.unthemed.app.Main"))
    }

    @Test
    fun parsesDynamicCalendarsWithExactAndPackageFallbackAndZeroPadding() {
        val xml = """
            <resources>
                <calendar component="ComponentInfo{com.google.android.calendar/com.android.calendar.AllInOneActivity}" prefix="gcal_" />
                <calendar component="ComponentInfo{com.samsung.android.calendar/.Main}" prefix="scal_" />
                <item component="ComponentInfo{com.google.android.calendar/com.android.calendar.AllInOneActivity}" drawable="gcal_static" />
            </resources>
        """.trimIndent()

        val filter = AppFilterParser.parseXml(xml)

        // Single-digit day offers unpadded then zero-padded
        assertEquals(
            listOf("gcal_6", "gcal_06"),
            filter.calendarCandidates("com.google.android.calendar", "com.android.calendar.AllInOneActivity", 6),
        )
        // Two-digit day offers unpadded only
        assertEquals(
            listOf("gcal_24"),
            filter.calendarCandidates("com.google.android.calendar", "com.android.calendar.AllInOneActivity", 24),
        )
        // Different activity in same calendar package falls back to calendar package prefix
        assertEquals(
            listOf("scal_9", "scal_09"),
            filter.calendarCandidates("com.samsung.android.calendar", "com.samsung.android.calendar.OtherEntry", 9),
        )
        // Static <item> fallback still preserved if calendar drawable is missing in pack resources
        assertEquals("gcal_static", filter.drawableFor("com.google.android.calendar", "com.android.calendar.AllInOneActivity"))
    }

    @Test
    fun parsesDynamicClockAndComputesRotateLevels() {
        val xml = """
            <resources>
                <item component="ComponentInfo{com.google.android.deskclock/com.android.deskclock.DeskClock}" drawable="clock_dynamic" />
                <dynamic-clock drawable="clock_dynamic"
                    hourLayerIndex="1" minuteLayerIndex="2" secondLayerIndex="3"
                    defaultHour="10" defaultMinute="10" defaultSecond="0" />
            </resources>
        """.trimIndent()

        val filter = AppFilterParser.parseXml(xml)
        val clock = filter.clockFor("clock_dynamic")
        assertNotNull(clock)
        assertEquals(1, clock!!.hourLayerIndex)
        assertEquals(2, clock.minuteLayerIndex)
        assertEquals(3, clock.secondLayerIndex)

        // At default time (10:10:00), all levels are 0
        assertEquals(Triple(0, 0, 0), clock.levels(10, 10, 0))

        // At 1:10:30 (3 hours = 1/4 turn on hour hand, 0 on minute, 1/2 turn on second)
        val (hLvl, mLvl, sLvl) = clock.levels(13, 10, 30)
        assertEquals(2500, hLvl)
        assertEquals(0, mLvl)
        assertEquals(5000, sLvl)

        // At 10:25:15 (minute hand +15m = 2500, second hand +15s = 2500)
        val (hLvl2, mLvl2, sLvl2) = clock.levels(10, 25, 15)
        assertEquals(15 * 10000 / 720, hLvl2)
        assertEquals(2500, mLvl2)
        assertEquals(2500, sLvl2)
    }

    @Test
    fun parsesMaskingTagsAndSelectsDeterministicIconBack() {
        val xml = """
            <resources>
                <iconback img1="back_red" img2="back_blue" img3="back_green" img4="back_gold" />
                <iconback img1="back_violet" />
                <iconmask img1="icon_mask" />
                <iconupon img1="icon_gloss" />
                <scale factor="0.72" />
            </resources>
        """.trimIndent()

        val filter = AppFilterParser.parseXml(xml)

        assertTrue(filter.hasMasking())
        assertEquals(listOf("back_red", "back_blue", "back_green", "back_gold", "back_violet"), filter.iconBacks)
        assertEquals(listOf("icon_mask"), filter.iconMasks)
        assertEquals(listOf("icon_gloss"), filter.iconUpons)
        assertEquals(0.72f, filter.scale, 0.0001f)

        // Deterministic selection: same app seed always yields the exact same iconback across repeated lookups
        val first = filter.iconBackFor("com.example.app/.Main")
        assertNotNull(first)
        repeat(50) {
            assertEquals(first, filter.iconBackFor("com.example.app/.Main"))
        }

        // Distribution across distinct apps hits more than a single bucket
        val picked = (0 until 40).map { filter.iconBackFor("com.example.app$it/.Main") }.toSet()
        assertTrue("Expected deterministic hash to spread across iconbacks, got $picked", picked.size >= 3)
    }

    @Test
    fun handlesMalformedAssetsXmlViaLenientFallbackAndClampsScale() {
        // Contains UTF-8 BOM, unescaped & in attribute/comment, and out-of-range scale
        val malformed = "\uFEFF" + """
            <resources>
                <!-- A & B icons -->
                <item component="ComponentInfo{com.broken.app/com.broken.app.Main&Extra}" drawable="broken_ok" />
                <item component="ComponentInfo{com.good.app/.Launch}" drawable="good_icon" />
                <iconback img1="bg_one" img2="bg_two" />
                <scale factor="9.5" />
        """.trimIndent() // intentionally unclosed </resources>

        val filter = AppFilterParser.parseXml(malformed)

        assertEquals("good_icon", filter.drawableFor("com.good.app", "com.good.app.Launch"))
        assertEquals("broken_ok", filter.drawableFor("com.broken.app", "com.broken.app.Main&Extra"))
        assertEquals(listOf("bg_one", "bg_two"), filter.iconBacks)
        assertEquals(2.0f, filter.scale, 0.0001f)
    }

    @Test
    fun emptyFilterReportsNoMaskingAndEmpty() {
        val filter = AppFilterParser.parseXml("<resources></resources>")
        assertTrue(filter.isEmpty)
        assertFalse(filter.hasMasking())
        assertNull(filter.iconBackFor("com.any.app"))
        assertEquals(1f, filter.scale, 0.0001f)
    }

    @Test
    fun packFallbackGlassDetectionMatchesGlassLooksAndSeeThroughPlates() {
        assertFalse(IconFactory.PackFallback().enabled)
        assertFalse(IconFactory.PackFallback().needsGlass)

        // Solid Themed
        val themed = IconFactory.PackFallback(themed = true, plateAlpha = 1f)
        assertTrue(themed.enabled)
        assertFalse(themed.needsGlass)

        // Frosted (see-through plate)
        val frosted = IconFactory.PackFallback(themed = true, plateAlpha = 0.5f)
        assertTrue(frosted.enabled)
        assertTrue(frosted.needsGlass)

        // Clear Colour / Puffy / Stencil
        for (glassLook in IconFactory.GLASS_LOOKS) {
            val fb = IconFactory.PackFallback(themed = true, look = glassLook)
            assertTrue("Expected $glassLook fallback to need glass", fb.needsGlass)
        }

        // Dark fallback
        val dark = IconFactory.PackFallback(dark = true)
        assertTrue(dark.enabled)
        assertFalse(dark.needsGlass)
    }

    @Test
    fun lookNightResolvesAutoLightAndDarkModes() {
        assertFalse(IconFactory.lookNight(IconFactory.MODE_AUTO, systemNight = false))
        assertTrue(IconFactory.lookNight(IconFactory.MODE_AUTO, systemNight = true))

        assertFalse(IconFactory.lookNight(IconFactory.MODE_LIGHT, systemNight = false))
        assertFalse(IconFactory.lookNight(IconFactory.MODE_LIGHT, systemNight = true))

        assertTrue(IconFactory.lookNight(IconFactory.MODE_DARK, systemNight = false))
        assertTrue(IconFactory.lookNight(IconFactory.MODE_DARK, systemNight = true))

        // Unknown mode falls back to Auto
        assertFalse(IconFactory.lookNight("unknown", systemNight = false))
        assertTrue(IconFactory.lookNight("unknown", systemNight = true))
    }
}
