package com.oneuiclone.home.icons

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class DynamicCalendarIconTest {

    @Test
    fun dayIndexMapsOneToThirtyOneIntoZeroToThirtyAndClampsOutOfRange() {
        assertEquals(0, DynamicCalendarIcon.dayIndex(1))
        assertEquals(7, DynamicCalendarIcon.dayIndex(8))
        assertEquals(30, DynamicCalendarIcon.dayIndex(31))
        assertEquals(0, DynamicCalendarIcon.dayIndex(0))
        assertEquals(0, DynamicCalendarIcon.dayIndex(-5))
        assertEquals(30, DynamicCalendarIcon.dayIndex(32))
    }

    @Test
    fun dateStampDistinguishesConsecutiveDaysMonthJumpsAndYearRollover() {
        fun cal(year: Int, month: Int, day: Int): Calendar = Calendar.getInstance().apply {
            clear()
            set(year, month, day)
        }

        val dec8 = DynamicCalendarIcon.dateStamp(cal(2026, Calendar.DECEMBER, 8))
        val dec9 = DynamicCalendarIcon.dateStamp(cal(2026, Calendar.DECEMBER, 9))
        val nov8 = DynamicCalendarIcon.dateStamp(cal(2026, Calendar.NOVEMBER, 8))
        val dec31 = DynamicCalendarIcon.dateStamp(cal(2026, Calendar.DECEMBER, 31))
        val jan1 = DynamicCalendarIcon.dateStamp(cal(2027, Calendar.JANUARY, 1))

        assertNotEquals(dec8, dec9)
        assertNotEquals(dec8, nov8)
        assertNotEquals(dec31, jan1)
        assertEquals(dec8, DynamicCalendarIcon.dateStamp(cal(2026, Calendar.DECEMBER, 8)))
    }

    @Test
    fun candidatePackageMatchesCalendarAppsAndSkipsUnrelatedPackages() {
        assertTrue(DynamicCalendarIcon.isCandidatePackage("com.google.android.calendar"))
        assertTrue(DynamicCalendarIcon.isCandidatePackage("com.samsung.android.calendar"))
        assertTrue(DynamicCalendarIcon.isCandidatePackage("ws.xsoh.etar"))
        assertTrue(DynamicCalendarIcon.isCandidatePackage("org.fossify.calendar"))
        assertTrue(DynamicCalendarIcon.isCandidatePackage("org.withouthat.acalendar"))
        assertFalse(DynamicCalendarIcon.isCandidatePackage("com.google.android.gm"))
        assertFalse(DynamicCalendarIcon.isCandidatePackage("com.android.chrome"))
        assertFalse(DynamicCalendarIcon.isCandidatePackage("com.instagram.android"))
    }

    @Test
    fun metadataKeysOrderAdaptiveIconsFirstThenRoundAndGoogleFallback() {
        assertEquals(
            listOf(
                "com.google.android.calendar.dynamic_icons",
                "com.google.android.calendar.dynamic_icons_nexus_round",
            ),
            DynamicCalendarIcon.metadataKeysFor("com.google.android.calendar"),
        )
        assertEquals(
            listOf(
                "ws.xsoh.etar.dynamic_icons",
                "ws.xsoh.etar.dynamic_icons_nexus_round",
                "com.google.android.calendar.dynamic_icons",
            ),
            DynamicCalendarIcon.metadataKeysFor("ws.xsoh.etar"),
        )
    }

    @Test
    fun resolveTargetClassNameHandlesAbsoluteRelativeAndBareActivityNames() {
        assertEquals(
            "com.android.calendar.AllInOneActivity",
            DynamicCalendarIcon.resolveTargetClassName(
                "com.google.android.calendar",
                "com.android.calendar.AllInOneActivity",
            ),
        )
        assertEquals(
            "com.example.cal.MainActivity",
            DynamicCalendarIcon.resolveTargetClassName("com.example.cal", ".MainActivity"),
        )
        assertEquals(
            "com.example.cal.MainActivity",
            DynamicCalendarIcon.resolveTargetClassName("com.example.cal", "MainActivity"),
        )
        assertNull(DynamicCalendarIcon.resolveTargetClassName("com.example.cal", null))
        assertNull(DynamicCalendarIcon.resolveTargetClassName("com.example.cal", "   "))
    }
}
