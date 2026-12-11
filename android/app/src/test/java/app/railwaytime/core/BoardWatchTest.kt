package app.railwaytime.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class BoardWatchTest {
    private val now = LocalDateTime.of(2026, 12, 11, 12, 0)
    private fun e(pos: Int, init: String, code: String = "A0") =
        BoardEntry(pos, init, null, code, spare = code == "**", returnAt = null)
    private fun snap(pos: Int?, board: List<BoardEntry>, rest: LocalDateTime? = null, status: String = "AVAILABLE", expected: LocalDateTime? = null) =
        BoardSnapshot(CatsInfo(status = status, boardPosition = pos, restUntil = rest, expectedReturn = expected), board, emptyList())

    private val before = snap(4, listOf(e(1, "SS", "HT"), e(2, "DF"), e(3, "R W", "HT")))

    @Test fun peopleCalledOutIsNormal() {
        val after = snap(2, listOf(e(1, "RW", "HT"))) // SS and DF went out; "R W" read as "RW"
        assertEquals(emptyList<BoardWatch.Alert>(), BoardWatch.compare(before, after, now))
    }

    @Test fun someoneJumpsAhead() {
        val after = snap(5, listOf(e(1, "SS", "HT"), e(2, "JB"), e(3, "DF"), e(4, "R W", "HT")))
        val a = BoardWatch.compare(before, after, now).single()
        assertEquals(BoardWatch.Kind.JUMPED_AHEAD, a.kind)
        assertEquals("JB jumped ahead of you", a.title)
        assertTrue(a.body, a.body.contains("JB (pos 02, A0)") && a.body.contains("You're 05 (was 04)"))
    }

    @Test fun newNameAheadWhilePositionHolds() {
        // DF went out but JB appeared: still 04.
        val after = snap(4, listOf(e(1, "SS", "HT"), e(2, "JB"), e(3, "R W", "HT")))
        assertEquals("JB jumped ahead of you", BoardWatch.compare(before, after, now).single().title)
    }

    @Test fun droppedBackWithUnreadableName() {
        val after = snap(5, listOf(e(1, "SS", "HT"), e(2, "?"), e(3, "DF"), e(4, "R W", "HT")))
        assertEquals("You went back on the board", BoardWatch.compare(before, after, now).single().title)
    }

    @Test fun restBroken() {
        val old = snap(4, before.board, rest = now.plusHours(5))
        val after = snap(4, before.board, rest = null)
        val a = BoardWatch.compare(old, after, now).single()
        assertEquals(BoardWatch.Kind.REST_BROKEN, a.kind)
        assertTrue(a.body, a.body.contains("no longer shows any rest"))
    }

    @Test fun restCutShort() {
        val old = snap(4, before.board, rest = now.plusHours(5))
        val after = snap(4, before.board, rest = now.plusHours(1))
        assertEquals("Your rest was broken", BoardWatch.compare(old, after, now).single().title)
    }

    @Test fun restRunningOutOrExtendedIsNormal() {
        val finished = snap(4, before.board, rest = now.minusMinutes(1))
        assertEquals(0, BoardWatch.compare(finished, snap(4, before.board), now).size)
        val old = snap(4, before.board, rest = now.plusHours(5))
        assertEquals(0, BoardWatch.compare(old, snap(4, before.board, rest = now.plusHours(8)), now).size)
        assertEquals(0, BoardWatch.compare(old, snap(4, before.board, rest = now.plusHours(5).minusMinutes(2)), now).size)
    }

    @Test fun excusedAbsenceCountsAsRest() {
        val old = snap(4, before.board, status = "EXCUSED ABSENCE", expected = now.plusDays(1))
        assertEquals("Your rest was broken", BoardWatch.compare(old, snap(4, before.board), now).single().title)
    }

    @Test fun workingIsIgnored() {
        val after = snap(9, listOf(e(1, "XX")), status = "WORKING")
        assertEquals(0, BoardWatch.compare(before, after, now).size)
    }
}

class TrainChangeTest {
    private val now = LocalDateTime.of(2026, 12, 11, 12, 0)
    private fun t(sym: String, h: Int, m: Int = 0) = PoolTrain(sym, 11, "Planned", now.withHour(h).withMinute(m))
    private val board = listOf(BoardEntry(1, "SS", null, "A0", false, null), BoardEntry(2, "DF", null, "A0", false, null))
    private fun snap(trains: List<PoolTrain>, pos: Int = 3) = BoardSnapshot(CatsInfo(status = "AVAILABLE", boardPosition = pos), board, trains)

    private fun trainAlerts(old: BoardSnapshot, new: BoardSnapshot) =
        BoardWatch.compare(old, new, now).filter { it.kind == BoardWatch.Kind.TRAIN_CHANGED }

    @Test fun sameTrainNoAlert() {
        val s = snap(listOf(t("A1", 15), t("B2", 16), t("C3", 17)))
        assertEquals(0, trainAlerts(s, s.copy()).size)
    }

    @Test fun newTrainSlottedInChangesMine() {
        val old = snap(listOf(t("A1", 15), t("B2", 16), t("C3", 17)))
        val new = snap(listOf(t("A1", 15), t("X9", 15, 30), t("B2", 16), t("C3", 17)))
        val a = trainAlerts(old, new).single()
        assertEquals("Likely train now B2", a.title)
        assertTrue(a.body, a.body.startsWith("Was C3 · Plan 17:00 · Call 15:00. Now B2 · Plan 16:00"))
    }

    @Test fun myTrainRetimed() {
        val old = snap(listOf(t("A1", 15), t("B2", 16), t("C3", 17)))
        val new = snap(listOf(t("A1", 15), t("B2", 16), t("C3", 18, 30)))
        assertEquals("C3 time changed", trainAlerts(old, new).single().title)
    }

    @Test fun trainDroppedOffLineup() {
        val old = snap(listOf(t("A1", 15), t("B2", 16), t("C3", 17)))
        val new = snap(listOf(t("A1", 15), t("B2", 16)))
        assertEquals("No likely train in the lineup now", trainAlerts(old, new).single().title)
    }
}
