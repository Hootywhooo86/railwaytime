package app.railwaytime.core

import java.time.LocalDateTime

/**
 * Compares the board before and after a refresh and picks out things that shouldn't happen
 * on their own: someone turning up ahead of you, or your rest being cut short.
 * People ahead of you leaving (called out) is normal and isn't reported.
 */
object BoardWatch {
    data class Alert(val kind: Kind, val title: String, val body: String)
    enum class Kind { JUMPED_AHEAD, REST_BROKEN, TRAIN_CHANGED }

    /** Rest times can shift a few minutes between reads; ignore changes smaller than this. */
    private const val SLACK_MIN = 5L

    private fun working(c: CatsInfo) = c.status?.contains("WORK", ignoreCase = true) == true

    /** "R W" and "RW" are the same person. */
    private fun key(init: String) = init.replace(" ", "").uppercase()

    fun compare(old: BoardSnapshot, new: BoardSnapshot, now: LocalDateTime, callLeadMin: Long = 120): List<Alert> {
        // Out working, or just back: the whole board around you changes. Nothing to compare.
        if (working(old.cats) || working(new.cats)) return emptyList()
        val alerts = mutableListOf<Alert>()
        jumpedAhead(old, new)?.let(alerts::add)
        restBroken(old, new, now)?.let(alerts::add)
        trainChanged(old, new, now, callLeadMin)?.let(alerts::add)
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

    private fun describe(t: PoolTrain, lead: Long) =
        "${t.symbol} · ${t.statusWord} ${DayTime.clock(t.planned)} · Call ${DayTime.clock(t.planned.minusMinutes(lead))}"

    /**
     * Both boards are predicted at the same moment, so a different answer comes from the board
     * itself (new trains, changed times, people moving), not from the clock moving on.
     */
    private fun trainChanged(old: BoardSnapshot, new: BoardSnapshot, now: LocalDateTime, lead: Long): Alert? {
        if (old.cats.boardPosition == null || new.cats.boardPosition == null) return null
        val was = Predictor.predict(old, now, lead).myTrain?.train
        val p = Predictor.predict(new, now, lead)
        val isNow = p.myTrain?.train
        if (was?.label == isNow?.label && was?.planned == isNow?.planned) return null
        return when {
            isNow == null -> Alert(
                Kind.TRAIN_CHANGED, "No likely train in the lineup now",
                "Was ${describe(was!!, lead)}. Now ${p.trainsBeyondLineup} more train(s) needed to reach you.",
            )
            was == null -> Alert(Kind.TRAIN_CHANGED, "Likely train: ${isNow.symbol}", describe(isNow, lead))
            was.label == isNow.label -> Alert(
                Kind.TRAIN_CHANGED, "${isNow.symbol} time changed",
                "Was Plan ${DayTime.clock(was.planned)}. Now ${describe(isNow, lead)}.",
            )
            else -> Alert(
                Kind.TRAIN_CHANGED, "Likely train now ${isNow.symbol}",
                "Was ${describe(was, lead)}. Now ${describe(isNow, lead)}.",
            )
        }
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
