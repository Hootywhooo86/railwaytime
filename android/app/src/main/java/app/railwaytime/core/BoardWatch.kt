package app.railwaytime.core

import java.time.LocalDateTime

/**
 * Compares the board before and after a refresh and picks out things that shouldn't happen
 * on their own: someone turning up ahead of you, or your rest being cut short.
 * People ahead of you leaving (called out) is normal and isn't reported.
 */
object BoardWatch {
    data class Alert(val kind: Kind, val title: String, val body: String)
    enum class Kind { JUMPED_AHEAD, REST_BROKEN }

    /** Rest times can shift a few minutes between reads; ignore changes smaller than this. */
    private const val SLACK_MIN = 5L

    private fun working(c: CatsInfo) = c.status?.contains("WORK", ignoreCase = true) == true

    /** "R W" and "RW" are the same person. */
    private fun key(init: String) = init.replace(" ", "").uppercase()

    fun compare(old: BoardSnapshot, new: BoardSnapshot, now: LocalDateTime): List<Alert> {
        // Out working, or just back: the whole board around you changes. Nothing to compare.
        if (working(old.cats) || working(new.cats)) return emptyList()
        val alerts = mutableListOf<Alert>()
        jumpedAhead(old, new)?.let(alerts::add)
        restBroken(old, new, now)?.let(alerts::add)
        return alerts
    }

    private fun jumpedAhead(old: BoardSnapshot, new: BoardSnapshot): Alert? {
        val oldPos = old.cats.boardPosition ?: return null
        val newPos = new.cats.boardPosition ?: return null
        val wasAhead = old.board.filter { it.pos < oldPos }.map { key(it.init) }.toSet()
        // Names that weren't ahead of you before (unreadable "?" initials can't be compared).
        val newcomers = new.board.filter { it.pos < newPos && it.init != "?" && key(it.init) !in wasAhead }
        val droppedBack = newPos > oldPos
        if (newcomers.isEmpty() && !droppedBack) return null

        val who = newcomers.joinToString(", ") { "${it.init} (pos %02d, ${it.offStatus})".format(it.pos) }
        val title = when {
            newcomers.size == 1 -> "${newcomers[0].init} jumped ahead of you"
            newcomers.size > 1 -> "${newcomers.size} people jumped ahead of you"
            else -> "You went back on the board"
        }
        val body = listOfNotNull(
            who.takeIf { it.isNotEmpty() }?.let { "Now ahead of you: $it." },
            if (newPos != oldPos) "You're %02d (was %02d).".format(newPos, oldPos) else "You're still %02d.".format(newPos),
        ).joinToString(" ")
        return Alert(Kind.JUMPED_AHEAD, title, body)
    }

    private fun restBroken(old: BoardSnapshot, new: BoardSnapshot, now: LocalDateTime): Alert? {
        val wasUntil = old.cats.offUntil ?: return null
        // Only while you should still be resting.
        if (!wasUntil.isAfter(now.plusMinutes(SLACK_MIN))) return null
        val nowUntil = new.cats.offUntil
        if (nowUntil != null && !nowUntil.isBefore(wasUntil.minusMinutes(SLACK_MIN))) return null
        val body = if (nowUntil == null || !nowUntil.isAfter(now)) {
            "You were resting until ${DayTime.format(wasUntil)}, but CATS no longer shows any rest. You may be callable now."
        } else {
            "Your rest was until ${DayTime.format(wasUntil)}; CATS now says ${DayTime.format(nowUntil)}."
        }
        return Alert(Kind.REST_BROKEN, "Your rest was broken", body)
    }
}
