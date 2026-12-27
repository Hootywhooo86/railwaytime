package app.railwaytime.core

import java.time.Duration
import java.time.LocalDateTime

/** How far to trust the likely train, and how early or late the call could come. */
data class Outlook(
    val grade: Grade,
    val why: String,
    val earliest: LocalDateTime?,
    val likely: LocalDateTime?,
    val latest: LocalDateTime?,
    /** It could also run past the last train in the lineup, so there's no real latest. */
    val openEnded: Boolean,
) {
    enum class Grade { SOLID, LIKELY, SHAKY }

    /** Early and late differ enough to be worth showing. */
    val hasRange: Boolean get() = openEnded || earliest != likely || latest != likely

    companion object {
        /** People ahead who might drop off, for the earliest call. */
        private const val DROPS = 2

        /**
         * Replays the lineup with things going differently. Earliest: up to two of the people who'd go
         * before you drop off. Latest: a planned train is cancelled, or planned trains slide.
         */
        fun of(s: BoardSnapshot, now: LocalDateTime, lead: Long, learned: Learned = Learned(), tracks: List<TrainTrack> = emptyList()): Outlook? {
            if (s.cats.boardPosition == null) return null
            val base = Predictor.predict(s, now, lead)
            val mine = base.myTrain
            fun call(p: Prediction) = p.myTrain?.let { maxOf(it.orderAt, now) }
            val likely = call(base)
            if (mine?.sure == true) return Outlook(Grade.SOLID, "Ordered, and you're the only one free for it.", likely, likely, likely, false)

            fun replay(board: List<BoardEntry> = s.board, trains: List<PoolTrain> = s.trains) =
                call(Predictor.predict(s.copy(board = board, trains = trains), now, lead))

            val before = base.assignments.takeWhile { !it.isMe }.mapNotNull { it.pos }.take(8)
            val drops = before.indices.flatMap { i -> (i until before.size).map { j -> setOf(before[i], before[j]) } }.filter { it.size <= DROPS }
            var earliest = (drops.map { gone -> replay(board = s.board.filter { it.pos !in gone }) } + likely).filterNotNull().minOrNull()

            // Trains still to be called that aren't ordered yet: those can move or vanish.
            val loose = base.assignments.map { it.train }.filter { !it.isOrdered && !it.planned.minusMinutes(lead).isBefore(now) }
            val open = s.trains.filter { !it.isOrdered && !it.planned.minusMinutes(lead).isBefore(now) }.toSet()
            fun slid(t: PoolTrain) = t.copy(planned = t.planned.plusMinutes(learned.slideMin))
            val late = loose.map { t -> replay(trains = s.trains - t) } +
                loose.map { t -> replay(trains = s.trains.map { if (it == t) slid(it) else it }) } +
                listOf(replay(trains = s.trains.map { if (it in open) slid(it) else it }))
            val openEnded = likely == null || late.any { it == null }
            var latest = if (likely == null) null else (late + likely).filterNotNull().max()

            // Your own trips: stretch the range to what has really happened, while the call is still far off.
            if (likely != null && Duration.between(now, likely).toHours() >= 4) {
                learned.missLow?.let { m ->
                    val floor = maxOf(now, base.myRestUntil ?: now)
                    earliest = minOf(earliest!!, maxOf(minOf(floor, likely), likely.plusMinutes(m)))
                }
                learned.missHigh?.let { m -> latest = maxOf(latest!!, likely.plusMinutes(m)) }
            }
            val (grade, why) = grade(base, s, now, lead, learned, tracks)
            return Outlook(grade, why, earliest, likely, latest, openEnded)
        }

        private fun grade(p: Prediction, s: BoardSnapshot, now: LocalDateTime, lead: Long, learned: Learned, tracks: List<TrainTrack>): Pair<Grade, String> {
            val mine = p.myTrain ?: return Grade.SHAKY to "No train in the lineup reaches you yet."
            val call = maxOf(mine.orderAt, now)
            val risks = mutableListOf<Pair<Int, String>>()
            fun risk(points: Int, why: String) { risks += points to why }

            if (p.ahead.any { it.unknown }) risk(3, "Someone ahead has a status I can't read.")
            // Still resting at your call, but not for long: a small slide hands them the train.
            p.ahead.filter { !it.spare && !it.unknown }.mapNotNull { e ->
                listOfNotNull(e.restUntil, e.returnAt).maxOrNull()?.takeIf { it.isAfter(call) && !it.isAfter(call.plusMinutes(90)) }?.let { e to it }
            }.minByOrNull { it.second }?.let { (e, at) ->
                risk(2, "${e.init} is off rest ${Span.text(Duration.between(call, at).toMinutes().coerceAtLeast(1))} after your call. If the train slides, they take it.")
            }
            // Rested just too late for an earlier train: if that one slides, it's yours instead.
            p.myRestUntil?.let { rest ->
                p.assignments.takeWhile { !it.isMe }.lastOrNull { it.orderAt.isBefore(rest) && !it.orderAt.plusMinutes(60).isBefore(rest) }
                    ?.let { risk(1, "You're rested ${Span.text(Duration.between(it.orderAt, rest).toMinutes())} after the call for ${it.train.symbol}. If it slides, it could be yours.") }
            }
            tracks.firstOrNull { it.label == mine.train.label }?.note?.let { risk(2, "$it.") }
            if (learned.enoughTrips && learned.right * 2 < learned.trips) risk(1, "I've only been right ${learned.right} of ${learned.trips} times this early.")
            if (p.goBeforeYou > 0) risk(
                if (p.goBeforeYou >= 4) 2 else 1,
                if (p.goBeforeYou == 1) "1 person has to go first." else "${p.goBeforeYou} people have to go first.",
            )
            s.cats.specialStatus?.let { risk(1, "CATS has you as ${it.lowercase()}.") }
            if (!mine.train.isOrdered) risk(1, "It isn't ordered yet.")
            if (Duration.between(now, call).toHours() >= 12) risk(1, "It's still a long way off.")

            val total = risks.sumOf { it.first }
            val grade = if (total == 0) Grade.SOLID else if (total <= 2) Grade.LIKELY else Grade.SHAKY
            val why = risks.sortedByDescending { it.first }.take(2).joinToString(" ") { it.second }
            return grade to why.ifEmpty { "Ordered, and nobody goes before you." }
        }
    }
}
