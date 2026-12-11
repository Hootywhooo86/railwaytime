package app.railwaytime.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime

class RemindersTest {
    private val now = LocalDateTime.of(2026, 12, 11, 12, 0)
    private fun t(sym: String, h: Int) = PoolTrain(sym, 11, "Planned", now.withHour(h))
    private fun a0(pos: Int, init: String) = BoardEntry(pos, init, null, "A0", false, null)
    private fun ht(pos: Int, init: String, back: LocalDateTime) = BoardEntry(pos, init, null, "HT", false, back)
    private val trains = listOf(t("A1", 15), t("B2", 16), t("C3", 17))

    @Test fun headsUpAnHourBeforeCall() {
        val s = BoardSnapshot(CatsInfo(boardPosition = 3), listOf(a0(1, "SS"), a0(2, "DF")), trains)
        val d = Reminders.headsUp(Predictor.predict(s, now), now, 60)!!
        assertEquals(now.withHour(14), d.at) // C3: plan 17:00, call 15:00, heads-up 14:00
        assertTrue(d.title, d.title.contains("C3"))
        assertTrue(d.body, d.body.contains("Call 15:00"))
    }

    @Test fun restUpAtOffUntil() {
        val s = BoardSnapshot(CatsInfo(boardPosition = 3, restUntil = now.plusHours(3)), emptyList(), trains)
        assertEquals(now.plusHours(3), Reminders.restUp(s, null, now)!!.at)
        assertNull(Reminders.restUp(s.copy(cats = CatsInfo(boardPosition = 3, restUntil = now.minusHours(1))), null, now))
    }

    @Test fun nextOut() {
        val first = BoardSnapshot(CatsInfo(boardPosition = 2), listOf(ht(1, "SS", now.plusHours(10))), trains)
        assertTrue(Reminders.isNextOut(Predictor.predict(first, now)))
        val notYet = BoardSnapshot(CatsInfo(boardPosition = 2), listOf(a0(1, "SS")), trains)
        assertFalse(Reminders.isNextOut(Predictor.predict(notYet, now)))
    }

    @Test fun stale() {
        assertTrue(Reminders.isStale(0L + 1, 1 + 181 * 60_000L, 180))
        assertFalse(Reminders.isStale(1, 1 + 179 * 60_000L, 180))
        assertFalse(Reminders.isStale(0, 999_999_999L, 180)) // never loaded: not "stale"
    }

    @Test fun boardTimeToInstant() {
        val s = AppSettings(homeZoneId = "America/Edmonton") // railtime = local − 60 after Nov 1
        // Railtime 12:00 on Dec 11 is 13:00 local (Alberta stays on UTC−6 now, so 19:00 UTC).
        val at = RailClock.boardToInstant(s, now)
        assertEquals(now.plusHours(1), RailClock.localNow(s, at))
        assertEquals(now, RailClock.boardNow(s, at))
    }
}
