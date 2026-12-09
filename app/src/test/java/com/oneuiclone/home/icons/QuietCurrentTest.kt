package com.oneuiclone.home.icons

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuietCurrentTest {

    @Test
    fun mapsBrandColoursToCuratedHueShiftedRamps() {
        assertEquals(QuietCurrent.HueRamp.RED, QuietCurrent.pickRamp(0xFFFF0000.toInt()))
        assertEquals(QuietCurrent.HueRamp.ORANGE, QuietCurrent.pickRamp(0xFFFF6600.toInt()))
        assertEquals(QuietCurrent.HueRamp.YELLOW, QuietCurrent.pickRamp(0xFFFFC400.toInt()))
        assertEquals(QuietCurrent.HueRamp.GREEN, QuietCurrent.pickRamp(0xFF00B85C.toInt()))
        assertEquals(QuietCurrent.HueRamp.CYAN, QuietCurrent.pickRamp(0xFF28C8F6.toInt()))
        assertEquals(QuietCurrent.HueRamp.BLUE, QuietCurrent.pickRamp(0xFF1A73E8.toInt()))
        assertEquals(QuietCurrent.HueRamp.VIOLET, QuietCurrent.pickRamp(0xFF6B42FF.toInt()))
        assertEquals(QuietCurrent.HueRamp.MAGENTA, QuietCurrent.pickRamp(0xFFE1306C.toInt()))
        assertEquals(QuietCurrent.HueRamp.PLUM, QuietCurrent.pickRamp(0xFF7D195E.toInt()))
        assertEquals(QuietCurrent.HueRamp.GRAPHITE, QuietCurrent.pickRamp(0xFF16171C.toInt()))
        assertEquals(QuietCurrent.HueRamp.GRAPHITE, QuietCurrent.pickRamp(0xFF888A92.toInt()))
    }

    @Test
    fun composesPlateLessTwoPlaneIconWithThirdHueOverlapAndWhiteMark() {
        val size = 100
        val front = FloatArray(size * size)
        val back = FloatArray(size * size)
        val glyph = FloatArray(size * size)

        for (y in 0 until size) {
            for (x in 0 until size) {
                val i = y * size + x
                if (x in 15..70 && y in 15..70) front[i] = 1f
                if (x in 45..88 && y in 45..88) back[i] = 1f
                if (x in 30..42 && y in 30..42) glyph[i] = 1f
            }
        }

        val px = QuietCurrent.composeTwoPlane(front, back, glyph, QuietCurrent.HueRamp.YELLOW, size, contour = true)

        // Far corner outside silhouettes & shadow stays completely transparent (plate-less)
        assertEquals(0, px[0] ushr 24)
        assertEquals(0, px[size - 1] ushr 24)

        // Back-only pixel (80, 80) carries the light end of yellow -> blossom pink (#FFB6E6)
        val backOnly = px[80 * size + 80]
        assertTrue("Back plane should be mostly opaque", (backOnly ushr 24) > 200)
        assertTrue("Yellow back plane should bend pink (high blue channel)", (backOnly and 0xFF) > 180)

        // Front-only top-left pixel (22, 22) is rich yellow (high red & green, low blue)
        val frontOnly = px[22 * size + 22]
        assertTrue("Front top-left should have strong red", ((frontOnly ushr 16) and 0xFF) > 230)
        assertTrue("Front top-left should have low blue", (frontOnly and 0xFF) < 120)

        // Overlap pixel (58, 58) inside both planes shifts strongly pink (higher blue than non-overlap front)
        val overlap = px[58 * size + 58]
        val nonOverlap = px[22 * size + 58]
        assertTrue(
            "Overlap should ignite pink third hue (higher blue channel than non-overlap)",
            (overlap and 0xFF) > (nonOverlap and 0xFF) + 35,
        )

        // Crisp white mark at (36, 36)
        val mark = px[36 * size + 36]
        assertTrue(((mark ushr 16) and 0xFF) > 245)
        assertTrue(((mark ushr 8) and 0xFF) > 245)
        assertTrue((mark and 0xFF) > 245)
    }

    @Test
    fun lookPlateAndLookCardHandleQuietCurrentAsPlateLess() {
        assertEquals(null, IconFactory.lookCard(IconFactory.LOOK_QUIET_CURRENT, night = false))
        assertEquals(null, IconFactory.lookCard(IconFactory.LOOK_QUIET_CURRENT, night = true))
        assertTrue(IconFactory.LOOK_QUIET_CURRENT !in IconFactory.GLASS_LOOKS)
    }
}
