package app.railwaytime.core

import app.railwaytime.core.SignInCheck.Read
import app.railwaytime.core.SignInCheck.Verdict
import app.railwaytime.core.SignInCheck.verdict
import org.junit.Assert.assertEquals
import org.junit.Test

class SignInCheckTest {
    @Test fun noSignalIsNeverASignInProblem() {
        for (r in Read.entries) assertEquals(Verdict.WAIT, verdict(r, online = false, misses = 9))
    }

    @Test fun cnAskingYouToSignInOrRefusingIsCertain() {
        assertEquals(Verdict.EXPIRED, verdict(Read.SIGN_IN_PAGE, online = true, misses = 1))
        assertEquals(Verdict.REFUSED, verdict(Read.REFUSED, online = true, misses = 1))
    }

    @Test fun aPageWithoutTheBoardHasToHappenThreeTimes() {
        assertEquals(Verdict.WAIT, verdict(Read.NO_BOARD, online = true, misses = 2))
        assertEquals(Verdict.PROBABLY_EXPIRED, verdict(Read.NO_BOARD, online = true, misses = 3))
    }
}
