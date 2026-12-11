package app.railwaytime.core

import java.time.LocalDateTime

/** Timed reminders worked out from the board. Times are board times. */
object Reminders {
    /** [key] says which event this is, so each one is only sent once. */
    data class Due(val key: String, val at: LocalDateTime, val title: String, val body: String)

    /** [headsUpMin] before your likely call. */
    fun headsUp(p: Prediction, now: LocalDateTime, headsUpMin: Long): Due? {
        val mine = p.myTrain ?: return null
        if (!mine.orderAt.isAfter(now)) return null
        val t = mine.train
        return Due(
            key = "${t.label}@${mine.orderAt}",
            at = mine.orderAt.minusMinutes(headsUpMin),
            title = "Likely call ${DayTime.until(now, mine.orderAt)}: ${t.symbol}",
            body = "${t.symbol} · ${t.statusWord} ${DayTime.clock(t.planned)} · Call ${DayTime.clock(mine.orderAt)}. Time for a nap or to get ready.",
        )
    }

    /** When your rest (or Expected Return) ends. */
    fun restUp(s: BoardSnapshot, p: Prediction?, now: LocalDateTime): Due? {
        val until = s.cats.offUntil ?: return null
        if (!until.isAfter(now)) return null
        val pos = s.cats.boardPosition?.let { "You're %02d on the board".format(it) }
        val train = p?.myTrain?.let { "likely ${it.train.symbol}, call ${DayTime.clock(it.orderAt)}" }
        return Due(
            key = "rest@$until",
            at = until,
            title = "Rest's up: you're available",
            body = listOfNotNull(pos, train).joinToString(", ").ifEmpty { "You're off rest." } + ".",
        )
    }

    /** Nobody who can go before you: the next train to be called is yours. */
    fun isNextOut(p: Prediction): Boolean = p.assignments.firstOrNull()?.isMe == true

    fun nextOutBody(p: Prediction): String = p.myTrain?.let {
        "Nobody available ahead of you. ${it.train.symbol} · Plan ${DayTime.clock(it.train.planned)} · Call ${DayTime.clock(it.orderAt)}."
    } ?: "Nobody available ahead of you."

    /** Board older than [staleMin] while off duty: alerts can't fire without fresh boards. */
    fun isStale(fetchedAtMs: Long, nowMs: Long, staleMin: Long): Boolean =
        fetchedAtMs > 0 && nowMs - fetchedAtMs > staleMin * 60_000L
}
