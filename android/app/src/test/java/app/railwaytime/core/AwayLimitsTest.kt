package app.railwaytime.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class AwayLimitsTest {
    private val now = LocalDateTime.of(2026, 12, 12, 2, 0)
    private val tieUp = LocalDateTime.of(2026, 12, 11, 21, 15)

    @Test fun branchOnByDefaultShape() {
        val l = AwayLimits.limits(tieUp, now, branch = true, mainline = false).single()
        assertEquals(LocalDateTime.of(2026, 12, 12, 15, 15), l.by)
        assertEquals("18h 15:15", AwayLimits.short(l, now))
        assertEquals("18 h (branch) by 15:15 today · in 13h15", AwayLimits.long(l, now))
    }

    @Test fun bothInOrder() {
        val l = AwayLimits.limits(tieUp, now, branch = true, mainline = true)
        assertEquals(listOf(14, 18), l.map { it.hours })
        assertEquals("14h 11:15", AwayLimits.short(l[0], now))
    }

    @Test fun passedAndStale() {
        val later = tieUp.plusHours(15)
        assertEquals("14h passed", AwayLimits.short(AwayLimits.limits(tieUp, later, false, true).single(), later))
        assertTrue(AwayLimits.limits(tieUp, tieUp.plusHours(31), true, true).isEmpty()) // an old trip
        assertTrue(AwayLimits.limits(null, now, true, true).isEmpty())
    }

    @Test fun pickedTimeIsInThePast() {
        assertEquals(LocalDateTime.of(2026, 12, 11, 21, 15), AwayLimits.lastAt(now, 21, 15))
        assertEquals(LocalDateTime.of(2026, 12, 12, 1, 30), AwayLimits.lastAt(now, 1, 30))
    }

    @Test fun awayWord() {
        assertTrue(AwayLimits.isAway("Away"))
        assertTrue(!AwayLimits.isAway("Home"))
    }
}

class ShortTagTest {
    @Test fun tags() {
        assertEquals("AA", app.railwaytime.shortTag("Alternate Away"))
        assertEquals("AWAY", app.railwaytime.shortTag("Away"))
        assertEquals("HOME", app.railwaytime.shortTag("Home"))
        assertEquals("WORKING", app.railwaytime.shortTag("WORKING"))
        assertEquals("EXCUSED", app.railwaytime.shortTag("EXCUSED ABSENCE"))
        assertEquals(null, app.railwaytime.shortTag(" "))
    }
}
