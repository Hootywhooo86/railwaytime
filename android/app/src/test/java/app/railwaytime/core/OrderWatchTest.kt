package app.railwaytime.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class OrderWatchTest {
    private val now = LocalDateTime.of(2026, 12, 27, 12, 0)
    private fun t(sym: String, h: Int, m: Int = 0, status: String = "Planned") = PoolTrain(sym, 27, status, now.withHour(h).withMinute(m))
    private fun ht(pos: Int, init: String) = BoardEntry(pos, init, null, "HT", false, now.plusDays(1))
    private fun a0(pos: Int, init: String) = BoardEntry(pos, init, null, "A0", false, null)
    private fun snap(board: List<BoardEntry>, vararg trains: PoolTrain) =
        BoardSnapshot(CatsInfo(status = "AVAILABLE", boardPosition = board.size + 1), board, trains.toList())

    /** Reads [new] 10 minutes after [old], as the app does. */
    private fun read(old: BoardSnapshot, new: BoardSnapshot, at: LocalDateTime = now, gap: Long = 10) =
        new.copy(justOrdered = OrderWatch.update(old, at.minusMinutes(gap), new, at, 120))

    private fun alerts(old: BoardSnapshot, new: BoardSnapshot) = BoardWatch.compare(old, new, now)

    @Test fun plannedTurnsOrderedAndOnlyIAmAvailable() {
        val board = listOf(ht(1, "SS"), ht(2, "DF"))
        val old = snap(board, t("G84551", 16))
        val new = read(old, snap(board, t("G84551", 16, status = "Ordered")))
        assertTrue(Predictor.predict(new, now).myTrain!!.sure)
        val a = alerts(old, new).single()
        assertEquals("G84551 is yours", a.title)
        assertEquals("Ordered for 16:00 today. You're the only one available for it. Call 14:00 today.", a.body)
    }

    @Test fun shortNoticeOrderInsideTwoHoursIsStillMine() {
        val board = listOf(ht(1, "SS"))
        val old = snap(board, t("B2", 18))
        val new = read(old, snap(board, t("X9", 13, 15, "Ordered"), t("B2", 18)))
        val a = alerts(old, new).single()
        assertEquals("X9 is yours", a.title)
        assertTrue(a.body, a.body.endsWith("The call could come any minute."))
        // Still open on the next read, with no repeat alert; given up on after half an hour.
        val next = read(new, new, now.plusMinutes(10))
        assertEquals("X9", Predictor.predict(next, now.plusMinutes(10)).myTrain!!.train.symbol)
        assertEquals(0, BoardWatch.compare(new, next, now.plusMinutes(10)).size)
        assertEquals("B2", Predictor.predict(next, now.plusMinutes(31)).myTrain!!.train.symbol)
    }

    @Test fun someoneAheadIsFreeSoItIsTheirs() {
        val board = listOf(a0(1, "SS"))
        val old = snap(board, t("X9", 13, 15), t("B2", 18))
        val new = read(old, snap(board, t("X9", 13, 15, "Ordered"), t("B2", 18)))
        val p = Predictor.predict(new, now)
        assertEquals("SS", p.assignments.first().who)
        assertEquals("B2", p.myTrain!!.train.symbol)
        assertFalse(p.myTrain!!.sure)
        // SS leaves the board: they took X9, so it isn't offered to me.
        val after = read(new, snap(emptyList(), t("X9", 13, 15, "Ordered"), t("B2", 18)))
        assertEquals("B2", Predictor.predict(after, now).myTrain!!.train.symbol)
    }

    @Test fun orderedButSomeoneGoesFirstIsOnlyLikely() {
        val board = listOf(a0(1, "SS"))
        val old = snap(board, t("A1", 15), t("B2", 18))
        val new = read(old, snap(board, t("A1", 15), t("B2", 18, status = "Ordered")))
        val a = alerts(old, new).single()
        assertEquals("B2 ordered, likely yours", a.title)
        assertTrue(a.body, a.body.contains("1 turn ahead of you should go out first."))
    }

    @Test fun notMineWhileIAmResting() {
        val new = read(snap(emptyList(), t("X9", 13, 15)), snap(emptyList(), t("X9", 13, 15, "Ordered")))
        val resting = new.copy(cats = new.cats.copy(restUntil = now.plusHours(3)))
        assertNull(Predictor.predict(resting, now).myTrain)
    }

    @Test fun orderedBeforeTheAppWasWatchingCountsAsCrewed() {
        val old = snap(emptyList(), t("X9", 13, 15))
        val new = snap(emptyList(), t("X9", 13, 15, "Ordered"))
        assertNull(Predictor.predict(read(old, new, gap = 300), now).myTrain)
        assertNull(Predictor.predict(read(new, new), now).myTrain)
        assertEquals(emptyMap<String, LocalDateTime>(), OrderWatch.update(null, null, new, now, 120))
    }

    @Test fun unreadableStatusAheadIsKeptAndStopsItBeingSure() {
        val text = "Board Position\t03\nAdditional Board Information\nPos\tInit\tRest\tOff St\tReturn\n01\tSS\t\t** HT\t28 0559\n02\tJDL\t\t\t\nPool Lineup\nX9 27\tOrdered 27 16:00"
        val s = BoardParser.parse(text, LocalDate.of(2026, 12, 27))
        assertEquals(listOf("HT", "?"), s.board.map { it.offStatus })
        val mine = Predictor.predict(s, now).myTrain!!
        assertEquals("X9", mine.train.symbol)
        assertFalse(mine.sure)
    }
}
