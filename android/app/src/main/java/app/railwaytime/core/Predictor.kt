package app.railwaytime.core

import java.time.LocalDateTime

/**
 * Who is expected to take a train. [who] is null when nobody at or ahead of you can take it,
 * so it goes to someone behind you.
 */
data class Assignment(
    val train: PoolTrain,
    val orderAt: LocalDateTime,
    val who: String?,
    val pos: Int?,
    val isMe: Boolean = false,
    /** Yours, ordered, and nobody ahead of you could take it: that call is coming to you. */
    val sure: Boolean = false,
)

data class Prediction(
    val myPosition: Int?,
    val ahead: List<BoardEntry>,
    /** A0 turns ahead of you. */
    val availableAhead: Int,
    /** HT ahead of you, still on rest: they hold their turn and go once rested. */
    val heldAhead: Int,
    /** "**" ahead of you: spare turns, which go out ahead of you. */
    val spareAhead: Int,
    /** The next person ahead of you to come off rest (Rest or Return column, whichever is later). */
    val nextBack: BoardEntry?,
    /** When [nextBack] comes off rest. */
    val nextBackAt: LocalDateTime? = null,
    val myRestUntil: LocalDateTime?,
    val assignments: List<Assignment>,
    val myTrain: Assignment?,
    /** How many people are expected to be called before you. */
    val goBeforeYou: Int,
    /** When the lineup runs out first: how many more trains until your turn. */
    val trainsBeyondLineup: Int,
    /** The train just before yours in the lineup (crews aren't always called in order). */
    val trainBefore: PoolTrain? = null,
    /** The two trains just after yours in the lineup. */
    val trainsAfter: List<PoolTrain> = emptyList(),
)

/**
 * Walks the pool lineup in order. Each train is called [callLeadMinutes] before its planned
 * time and goes to the first turn on the board, top down, that is off rest by then:
 *  - A0: available now.
 *  - HT: holds the turn but doesn't go until the Return time; a train can pass them while
 *    they rest and they're still ahead of you after.
 *  - ** (on its own): spare turn — a spare works it, so it goes out ahead of you, starting now.
 *    "** HT" is still HT: a hold turn.
 *  - You: off rest at "Rest until"; a train that comes up before that passes you.
 * Trains whose call time has passed count as already crewed, unless they were only just ordered
 * (see [OrderWatch]): those are being called right now.
 */
object Predictor {
    private class Candidate(val label: String, val pos: Int?, val freeAt: LocalDateTime?, val isMe: Boolean) {
        fun freeBy(t: LocalDateTime) = freeAt != null && !freeAt.isAfter(t)
    }

    fun predict(snapshot: BoardSnapshot, now: LocalDateTime, callLeadMinutes: Long = 120): Prediction {
        val myPos = snapshot.cats.boardPosition
        val ahead = snapshot.board.filter { myPos == null || it.pos < myPos }
        val myRest = snapshot.cats.offUntil

        val queue = ahead.map { e ->
            val freeAt = when {
                e.spare -> now // a spare works the turn: it goes out ahead of you, now
                e.available -> maxOf(now, e.restUntil ?: now)
                else -> e.returnAt?.let { maxOf(now, it) } // HT: holds the spot until rested
            }
            Candidate(if (e.spare) "${e.init} (spare)" else e.init, e.pos, freeAt, isMe = false)
        }.toMutableList()
        queue += Candidate("YOU", myPos, maxOf(now, myRest ?: now), isMe = true)

        val everyoneAhead = queue.filter { !it.isMe }

        fun uncrewed(t: PoolTrain) = !t.planned.minusMinutes(callLeadMinutes).isBefore(now) ||
            OrderWatch.isOpen(t, snapshot.justOrdered, now, callLeadMinutes)

        val assignments = mutableListOf<Assignment>()
        var mine: Assignment? = null
        for (train in snapshot.trains.sortedBy { it.planned }) {
            val orderAt = train.planned.minusMinutes(callLeadMinutes)
            // Its call time has passed: already crewed. ("Ordered" on IVRM only means the train's
            // time is set; the crew still isn't called until 2 h before, so that alone doesn't count.)
            if (!uncrewed(train)) continue
            val callAt = maxOf(orderAt, now)
            val c = queue.firstOrNull { it.freeBy(callAt) }
            val sure = c?.isMe == true && train.isOrdered && myPos != null && snapshot.cats.specialStatus == null &&
                everyoneAhead.none { it.freeBy(callAt) } && ahead.none { it.unknown }
            val a = Assignment(train, orderAt, c?.label, c?.pos, c?.isMe == true, sure)
            assignments += a
            if (c == null) continue
            queue.remove(c)
            if (c.isMe) {
                mine = a
                break
            }
        }

        val stillAhead = queue.takeWhile { !it.isMe }.count { it.freeAt != null }
        // Next off rest: someone still resting by the Rest column (A0 with a rest time) or Return column.
        val nextOff = ahead.mapNotNull { e ->
            listOfNotNull(e.restUntil, e.returnAt).maxOrNull()?.takeIf { it.isAfter(now) }?.let { e to it }
        }.minByOrNull { it.second }

        // Neighbours of your train among the trains not yet called, in planned order.
        val open = snapshot.trains.sortedBy { it.planned }.filter(::uncrewed)
        val mineAt = mine?.let { m -> open.indexOfFirst { it == m.train } } ?: -1

        return Prediction(
            trainBefore = if (mineAt > 0) open[mineAt - 1] else null,
            trainsAfter = if (mineAt >= 0) open.drop(mineAt + 1).take(2) else emptyList(),
            myPosition = myPos,
            ahead = ahead,
            availableAhead = ahead.count { !it.spare && it.available },
            heldAhead = ahead.count { !it.spare && !it.available && !it.unknown && (it.returnAt == null || it.returnAt.isAfter(now)) },
            spareAhead = ahead.count { it.spare },
            nextBack = nextOff?.first,
            nextBackAt = nextOff?.second,
            myRestUntil = myRest,
            assignments = assignments,
            myTrain = mine,
            goBeforeYou = assignments.count { it.who != null && !it.isMe } + if (mine == null) stillAhead else 0,
            trainsBeyondLineup = if (mine != null) 0 else stillAhead + 1,
        )
    }
}
