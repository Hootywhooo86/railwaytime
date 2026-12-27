package app.railwaytime.core

import java.time.LocalDateTime

/**
 * Compares the board before and after a refresh and picks out things that shouldn't happen
 * on their own: someone turning up ahead of you, or your rest being cut short.
 * People ahead of you leaving (called out) is normal and isn't reported.
 */
object BoardWatch {
    data class Alert(val kind: Kind, val title: String, val body: String)
    enum class Kind { JUMPED_AHEAD, REST_BROKEN, TRAIN_CHANGED, ORDERED }

    /** Rest times can shift a few minutes between reads; ignore changes smaller than this. */
    private const val SLACK_MIN = 5L

    private fun working(c: CatsInfo) = c.status?.contains("WORK", ignoreCase = true) == true

    fun compare(old: BoardSnapshot, new: BoardSnapshot, now: LocalDateTime, callLeadMin: Long = 120): List<Alert> {
        // Out working, or just back: the whole board around you changes. Nothing to compare.
        if (working(old.cats) || working(new.cats)) return emptyList()
        val alerts = mutableListOf<Alert>()
        jumpedAhead(old, new)?.let(alerts::add)
        restBroken(old, new, now)?.let(alerts::add)
        (ordered(old, new, now, callLeadMin) ?: trainChanged(old, new, now, callLeadMin))?.let(alerts::add)
        return alerts
    }

    private fun jumpedAhead(old: BoardSnapshot, new: BoardSnapshot): Alert? {
        val oldPos = old.cats.boardPosition ?: return null
        val newPos = new.cats.boardPosition ?: return null
        val wasAhead = old.board.filter { it.pos < oldPos }.map { it.key }.toSet()
        // Names that weren't ahead of you before (unreadable "?" initials can't be compared).
        val newcomers = new.board.filter { it.pos < newPos && it.init != "?" && it.key !in wasAhead }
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

    /** The train that's yours just got ordered, or an ordered one just became yours. */
    private fun ordered(old: BoardSnapshot, new: BoardSnapshot, now: LocalDateTime, lead: Long): Alert? {
        if (old.cats.boardPosition == null || new.cats.boardPosition == null) return null
        val p = Predictor.predict(new, now, lead)
        val mine = p.myTrain?.takeIf { it.train.isOrdered } ?: return null
        val was = Predictor.predict(old, now, lead).myTrain
        val knew = was != null && was.train.isOrdered && was.train.label == mine.train.label && was.train.planned == mine.train.planned
        if (knew && (was!!.sure || !mine.sure)) return null
        val t = mine.train
        val call = if (mine.orderAt.isAfter(now)) {
            "Call ${DayTime.clock(mine.orderAt)} ${DayTime.dayWord(now, mine.orderAt)}."
        } else "The call could come any minute."
        val time = "Ordered for ${DayTime.clock(t.planned)} ${DayTime.dayWord(now, t.planned)}."
        return if (mine.sure) {
            Alert(Kind.ORDERED, "${t.symbol} is yours", "$time You're the only one available for it. $call")
        } else {
            val why = when {
                p.ahead.any { it.unknown } -> "Someone ahead of you has a status I can't read."
                p.goBeforeYou > 0 -> "${turns(p.goBeforeYou)} ahead of you should go out first."
                else -> ""
            }
            Alert(Kind.ORDERED, "${t.symbol} ordered, likely yours", listOf(time, why, call).filter { it.isNotEmpty() }.joinToString(" "))
        }
    }

    private fun turns(n: Int) = if (n == 1) "1 turn" else "$n turns"

    /** What on the board moved your likely train. */
    private fun reason(old: BoardSnapshot, new: BoardSnapshot, was: PoolTrain?, until: LocalDateTime?): String? {
        val had = old.trains.map { it.label }.toSet()
        val added = new.trains.filter { it.label !in had && (until == null || !it.planned.isAfter(until)) }
        val still = new.board.map { it.key }.toSet()
        val gone = old.board.filter { it.pos < (old.cats.boardPosition ?: 0) && it.init != "?" && it.key !in still }
        return when {
            was != null && new.trains.none { it.label == was.label } -> "${was.symbol} left the lineup."
            added.isNotEmpty() -> "Added to the lineup: ${added.joinToString(", ") { it.symbol }}."
            gone.isNotEmpty() -> "Gone from ahead of you: ${gone.joinToString(", ") { it.init }}."
            else -> null
        }
    }

    /**
     * Both boards are predicted at the same moment, so a different answer comes from the board
     * itself (new trains, changed times, people moving), not from the clock moving on.
     */
    private fun trainChanged(old: BoardSnapshot, new: BoardSnapshot, now: LocalDateTime, lead: Long): Alert? {
        if (old.cats.boardPosition == null || new.cats.boardPosition == null) return null
        val was = Predictor.predict(old, now, lead).myTrain?.train
        val p = Predictor.predict(new, now, lead)
        val isNow = p.myTrain?.train
        if (was?.label == isNow?.label &&
            (was == null || kotlin.math.abs(java.time.Duration.between(was.planned, isNow!!.planned).toMinutes()) < SLACK_MIN)
        ) return null
        val why = reason(old, new, was, isNow?.planned)
        fun say(vararg parts: String?) = parts.filterNotNull().joinToString(" ")
        val nowText = isNow?.let { "${describe(it, lead)} ${DayTime.dayWord(now, it.planned.minusMinutes(lead))}." }
        return when {
            isNow == null -> Alert(
                Kind.TRAIN_CHANGED, "No likely train in the lineup now",
                say("Was ${describe(was!!, lead)}.", why, "Now ${p.trainsBeyondLineup} more train(s) needed to reach you."),
            )
            was == null -> Alert(Kind.TRAIN_CHANGED, "Likely train: ${isNow.symbol}", say(nowText, why))
            was.label == isNow.label -> Alert(
                Kind.TRAIN_CHANGED, "${isNow.symbol} time changed",
                "Was ${was.statusWord} ${DayTime.clock(was.planned)}. Now $nowText",
            )
            else -> Alert(
                Kind.TRAIN_CHANGED, "Likely train now ${isNow.symbol}",
                say("Was ${describe(was, lead)}.", "Now $nowText", why),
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
