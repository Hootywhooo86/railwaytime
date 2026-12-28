package app.railwaytime.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class BoardSettleTest {
    private val cats = "My current CATS information:\nCATS Status\tAVAILABLE\nBoard Position\t02\n"
    private val board = "Additional Board Information\nPos\tInit\tRest\tOff St\tReturn\n01\tAA\t\tA0\t\n"
    private val pool = "Pool Lineup\nMy Pool Lineup:\nU76151 27\tPlanned 27 18:30\n"
    private fun settle() = BoardSettle(LocalDate.of(2026, 12, 27))

    @Test fun waitsForTheRestOfThePage() {
        val s = settle()
        assertFalse(s.ready("Loading", 0))
        assertFalse(s.waiting)
        assertFalse(s.ready(cats, 300))
        assertFalse(s.ready(cats, 600)) // still, but no people or trains yet
        assertTrue(s.waiting)
        assertFalse(s.ready(cats + board + pool, 900)) // just changed
        assertTrue(s.ready(cats + board + pool, 1200))
    }

    @Test fun aSectionThatNeverComesDoesntBlockIt() {
        val s = settle()
        assertFalse(s.ready(cats + board, 0))
        assertFalse(s.ready(cats + board, 2900))
        assertTrue(s.ready(cats + board, 3000))
    }

    @Test fun aPageThatKeepsChangingIsTakenInTheEnd() {
        val s = settle()
        assertFalse(s.ready(cats + board + pool + "1", 0))
        assertFalse(s.ready(cats + board + pool + "2", 3000))
        assertTrue(s.ready(cats + board + pool + "3", 6000))
    }
}
