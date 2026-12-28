package app.railwaytime.core

/**
 * When a background read of the board fails, is it the CN sign-in? Losing signal or one slow page
 * isn't worth a full-screen alert, so a page that merely doesn't show the board has to do it three times (the first retry comes after 2 minutes).
 */
object SignInCheck {
    enum class Read { SIGN_IN_PAGE, REFUSED, NO_BOARD }
    enum class Verdict { WAIT, EXPIRED, REFUSED, PROBABLY_EXPIRED }

    private const val MISSES_NEEDED = 3

    /** [misses]: failed reads in a row, this one included, not counting those without internet. */
    fun verdict(read: Read, online: Boolean, misses: Int): Verdict = when {
        !online -> Verdict.WAIT
        read == Read.SIGN_IN_PAGE -> Verdict.EXPIRED
        read == Read.REFUSED -> Verdict.REFUSED
        misses >= MISSES_NEEDED -> Verdict.PROBABLY_EXPIRED
        else -> Verdict.WAIT
    }
}
