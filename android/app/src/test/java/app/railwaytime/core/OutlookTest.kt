package app.railwaytime.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class OutlookTest {
    private val now = LocalDateTime.of(2026, 12, 27, 6, 0)
    private fun at(h: Int, m: Int = 0) = now.withHour(h).withMinute(m)
    private fun t(sym: String, h: Int, status: String = "Planned", m: Int = 0) = PoolTrain(sym, 27, status, at(h, m))
    private fun a0(pos: Int, init: String) = BoardEntry(pos, init, null, "A0", false, null)
    private fun ht(pos: Int, init: String, back: LocalDateTime) = BoardEntry(pos, init, null, "HT", false, back)
    private fun snap(board: List<BoardEntry>, vararg trains: PoolTrain, rest: LocalDateTime? = null) =
        BoardSnapshot(CatsInfo(status = "AVAILABLE", boardPosition = board.size + 1, restUntil = rest), board, trains.toList())
    private fun of(s: BoardSnapshot, l: Learned = Learned(), tr: List<TrainTrack> = emptyList()) = Outlook.of(s, now, 120, l, tr)!!

    @Test fun earliestIsWhenPeopleAheadDropOff() {
        val s = snap(listOf(a0(1, "AA"), a0(2, "BB"), a0(3, "CC")), t("T1", 9), t("T2", 10), t("T3", 11), t("T4", 13), t("T5", 14), t("T6", 20))
        val o = of(s)
        assertEquals(at(11), o.likely)          // T4
        assertEquals(at(8), o.earliest)         // two of three gone: T2
        assertEquals(at(13), o.latest)          // T4 slides 2 h
        assertEquals(false, o.openEnded)
    }

    @Test fun restHoldsTheEarliestBack() {
        val o = of(snap(listOf(a0(1, "AA")), t("T1", 9), t("T2", 13), rest = at(10)))
        assertEquals(at(11), o.earliest)
        assertTrue(o.openEnded) // cancel one and nothing is left
    }

    @Test fun orderedAndNobodyFirstIsSolid() {
        val sure = of(snap(listOf(ht(1, "AA", at(23))), t("T1", 9, "Ordered"), t("T2", 13)))
        assertEquals(Outlook.Grade.SOLID, sure.grade)
        assertEquals(false, sure.hasRange)
        assertEquals(Outlook.Grade.LIKELY, of(snap(emptyList(), t("T1", 9), t("T2", 13))).grade)
    }

    @Test fun someoneRestedJustAfterYourCallIsShaky() {
        val o = of(snap(listOf(ht(1, "DDS", at(11, 40))), t("T1", 13), t("T2", 15)))
        assertEquals(at(11), o.likely)
        assertEquals(Outlook.Grade.SHAKY, o.grade)
        assertTrue(o.why, o.why.startsWith("DDS is off rest 40 min after your call."))
        assertEquals(at(15), o.latest) // both slide 2 h: DDS takes T1 at 13:00, T2 is yours at 15:00
    }

    @Test fun crewedTrainsDontComeBackWhenTheRestSlide() {
        val o = of(snap(emptyList(), t("GONE", 7), t("T1", 9), t("T2", 10)))
        assertEquals(at(7), o.likely)
        assertEquals(at(9), of(snap(emptyList(), t("GONE", 7), t("T1", 9), t("T2", 10))).latest)
    }

    @Test fun nothingReachesYou() {
        val o = of(snap(listOf(a0(1, "AA")), t("T1", 9)))
        assertNull(o.likely)
        assertEquals(at(7), o.earliest)
        assertNull(o.latest)
        assertNull(Outlook.of(BoardSnapshot(CatsInfo(), emptyList(), listOf(t("T1", 9))), now, 120))
    }

    @Test fun yourOwnTripsStretchTheRange() {
        val s = snap(emptyList(), t("T1", 14), t("T2", 15))
        val o = of(s, Learned(trips = 6, right = 2, missLow = -180, missHigh = 300))
        assertEquals(at(9), o.earliest)
        assertEquals(at(17), o.latest)
        assertTrue(o.why, "2 of 6" in o.why)
    }
}
