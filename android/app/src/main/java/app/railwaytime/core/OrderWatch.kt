package app.railwaytime.core

import java.time.LocalDateTime

/**
 * Trains that turned Ordered while the app was watching. Normally a train whose call time has
 * passed is taken as crewed, but one ordered a moment ago (often on short notice, inside the
 * 2 hours) is still being crewed: whoever is first and free gets that call.
 */
object OrderWatch {
    /** With a longer gap between reads, "wasn't ordered before" says nothing: it may be crewed already. */
    private const val MAX_GAP_MIN = 45L
    /** Nobody visibly went out for it by then: it was crewed some other way. */
    private const val OPEN_MIN = 30L

    fun key(t: PoolTrain) = "${t.label}@${t.planned}"

    /** Still waiting for a crew at [now], though its call time may have passed. */
    fun isOpen(t: PoolTrain, since: Map<String, LocalDateTime>, now: LocalDateTime, callLeadMin: Long): Boolean {
        val seen = since[key(t)] ?: return false
        val from = maxOf(seen, t.planned.minusMinutes(callLeadMin))
        return t.isOrdered && t.planned.isAfter(now) && !now.isAfter(from.plusMinutes(OPEN_MIN))
    }

    /** The trains seen turning Ordered, after reading [new] at [now]. [old] was read at [oldAt]. */
    fun update(old: BoardSnapshot?, oldAt: LocalDateTime?, new: BoardSnapshot, now: LocalDateTime, callLeadMin: Long): Map<String, LocalDateTime> {
        if (old == null || oldAt == null || !old.isUsable || oldAt.isBefore(now.minusMinutes(MAX_GAP_MIN))) return emptyMap()
        val before = old.trains.associateBy { it.label }
        val open = new.trains.filter { it.isOrdered }.sortedBy { it.planned }.mapNotNull { t ->
            val was = before[t.label]
            val seen = when {
                was == null || !was.isOrdered -> now
                else -> old.justOrdered[key(was)] // null: it was ordered before we were watching
            }
            seen?.let { t to it }
        }.toMutableList()
        // Free turns that left the board went out on the first trains being called.
        val oldPos = old.cats.boardPosition ?: Int.MAX_VALUE
        val still = new.board.map { it.key }.toSet()
        val wentOut = old.board.count {
            it.pos < oldPos && it.init != "?" && it.key !in still && (it.spare || it.available)
        }
        repeat(wentOut) {
            val i = open.indexOfFirst { (t, _) -> !t.planned.minusMinutes(callLeadMin).isAfter(now) }
            if (i >= 0) open.removeAt(i)
        }
        return open.associate { (t, seen) -> key(t) to seen }
    }
}
