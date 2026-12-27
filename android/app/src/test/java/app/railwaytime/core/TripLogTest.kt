package app.railwaytime.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class TripLogTest {
    private val t0 = LocalDateTime.of(2026, 12, 27, 0, 0)
    private fun h(h: Int, m: Int = 0) = t0.plusHours(h.toLong()).plusMinutes(m.toLong())
    private fun train(planned: LocalDateTime, s: String = "U76151") = listOf(PoolTrain(s, 27, "Planned", planned))

    @Test fun countsPushesAndNotesTheSlideAtItsCall() {
        var tr = TripLog.track(emptyList(), train(h(8)), h(0), 120).first
        assertNull(tr.single().note)
        for ((at, planned) in listOf(h(1) to h(9), h(2) to h(9, 3), h(3) to h(10), h(4) to h(10, 40))) {
            val (next, slides) = TripLog.track(tr, train(planned), at, 120)
            tr = next
            assertTrue(slides.isEmpty())
        }
        assertEquals("Pushed back 3 times, 2h40 so far", tr.single().note)
        tr = TripLog.track(tr, train(h(10, 40)), h(8, 30), 120).first // a gap: still followed
        val (end, slides) = TripLog.track(tr, emptyList(), h(8, 41), 120) // gone from the lineup at its call
        assertEquals(listOf(160L), slides)
        assertTrue(end.single().done)
        assertTrue(TripLog.track(end, emptyList(), h(9), 120).second.isEmpty()) // once only
    }

    @Test fun slideIsNotedOnceForATrainWatchedToItsCall() {
        val a = TripLog.track(emptyList(), train(h(8)), h(0), 120).first
        val b = TripLog.track(a, train(h(8, 30)), h(6), 120).first
        val (c, slides) = TripLog.track(b, train(h(8, 30)), h(6, 40), 120)
        assertEquals(listOf(30L), slides)
        assertTrue(TripLog.track(c, train(h(8, 30)), h(6, 50), 120).second.isEmpty())
        // Not looking for hours (on duty): the time last seen proves nothing.
        assertTrue(TripLog.track(b, emptyList(), h(12), 120).second.isEmpty())
    }

    @Test fun scoresTheGuessFromSixHoursBeforeTheCall() {
        var g = TripLog.guess(emptyList(), "A 27", h(9), h(0))
        g = TripLog.guess(g, "A 27", h(9), h(1)) // same: not stored twice
        g = TripLog.guess(g, "U76151 27", h(10), h(5))
        g = TripLog.guess(g, "B 27", h(12), h(11)) // rolled on after the call: must not count
        assertEquals(3, g.size)
        val got = TrainTrack("U76151 27", h(12), h(12), 0, h(0), h(9))
        val trip = TripLog.score(g, got, h(12), 120)!!
        assertEquals("A 27", trip.guess) // call 10:00, so the guess in force at 04:00
        assertFalse(trip.right)
        assertEquals(60L, trip.missMin)
        assertNull(TripLog.score(g, got.copy(last = h(6)), h(6), 120)) // no guess that early
        assertNull(TripLog.score(g, null, h(12), 120)!!.missMin)
        assertEquals(listOf("U76151 27"), TripLog.candidates(listOf(got, got.copy(label = "Z 28", last = h(30))), h(12), 120).map { it.label })
    }

    @Test fun learnsOnlyFromEnough() {
        val trips = (1..5).map { Trip(h(it), "A", if (it < 4) "A" else "B", it * 30L - 60) }
        assertNull(TripLog.learn(trips.take(4), emptyList()).missLow)
        val l = TripLog.learn(trips, List(9) { 200L })
        assertEquals(3, l.right)
        assertEquals(-30L, l.missLow)
        assertEquals(90L, l.missHigh)
        assertEquals(120L, l.slideMin)
        assertEquals(200L, TripLog.learn(trips, List(10) { 200L }).slideMin)
    }

    @Test fun savesAndReadsBack() {
        val tr = listOf(TrainTrack("U76151 27", h(8), h(9), 1, h(0), h(1), true))
        assertEquals(tr, TripLog.readTracks(TripLog.writeTracks(tr)))
        val g = listOf(Guess(h(0), null, null), Guess(h(1), "A 27", h(9)))
        assertEquals(g, TripLog.readGuesses(TripLog.writeGuesses(g)))
        val trips = listOf(Trip(h(1), null, "A 27", null), Trip(h(2), "A 27", "A 27", 0))
        assertEquals(trips, TripLog.readTrips(TripLog.writeTrips(trips)))
        assertTrue(TripLog.readTracks("junk").isEmpty())
    }
}
