package app.railwaytime.core

import java.time.LocalDate

/**
 * IVRM draws its page in pieces. Taking it the moment something shows can give a board with no
 * people or no trains, and false alerts. So the page has to stop changing first, and a page with a
 * section missing gets a few more seconds in case the rest is still coming.
 */
class BoardSettle(private val today: LocalDate = LocalDate.now()) {
    private var last: String? = null
    private var usableSince: Long? = null

    /** True while a board is showing but isn't ready to be taken yet. */
    val waiting: Boolean get() = usableSince != null

    /** Call with each look at the page; true once this text can be taken. */
    fun ready(text: String, nowMs: Long): Boolean {
        val s = BoardParser.parse(text, today)
        if (!s.isUsable) {
            last = null
            usableSince = null
            return false
        }
        val since = usableSince ?: nowMs.also { usableSince = it }
        val still = text == last
        last = text
        if (nowMs - since >= GIVE_UP_MS) return true // a page that never sits still, e.g. a ticking clock
        return still && (isWhole(s) || nowMs - since >= PARTIAL_MS)
    }

    private fun isWhole(s: BoardSnapshot): Boolean {
        val pos = s.cats.boardPosition ?: return false
        return s.trains.isNotEmpty() && (pos <= 1 || s.board.isNotEmpty())
    }

    companion object {
        const val PARTIAL_MS = 3_000L
        const val GIVE_UP_MS = 6_000L
    }
}
