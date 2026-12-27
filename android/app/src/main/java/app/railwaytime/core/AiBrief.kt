package app.railwaytime.core

import java.time.LocalDateTime

/**
 * The board written out for an AI assistant: the rules, the board, the lineup and this app's own
 * guess, as plain text you paste or share into a chat. Nothing is sent anywhere by the app.
 * Co-workers' initials are left out: their place on the board is all the reasoning needs.
 */
object AiBrief {
    fun build(
        s: BoardSnapshot,
        p: Prediction,
        now: LocalDateTime,
        callLeadMin: Long,
        away: List<String> = emptyList(),
        /** For the live connection: describes the user instead of speaking as them. */
        live: Boolean = false,
        boardReadAt: LocalDateTime? = null,
    ): String = buildString {
        if (live) {
            appendLine("The user is a CN railway crew member in a pool; \"me\" and \"I\" below are the user. Work out which train they'll most likely be called for and when, from the rules and the board. The app's own estimate is at the end: check it, and say what could change it. It's an estimate, not a call from the crew office.")
        } else appendLine("I'm a CN railway crew member in a pool. Help me work out which train I'll most likely be called for, and when. Use the rules below, check the app's estimate at the end, and tell me what could change it.")
        appendLine()
        appendLine("RULES")
        appendLine("- Times are railtime, written DD HH:MM. ${if (live) "\"Right now\"" else "Right now it"} is ${DayTime.format(now)}.")
        boardReadAt?.let { appendLine("- The board was last read from CN at ${DayTime.format(it)}.") }
        appendLine("- A crew is called ${callLeadMin / 60.0} h before a train's planned time (\"Call\"). \"Ordered\" only means the train's time is set, not that it's crewed. A train whose call time has passed counts as already crewed, unless it's marked JUST ORDERED: that one is being called right now, and goes to the first free turn.")
        appendLine("- An Ordered train that only I am free for is mine, not just likely.")
        if (p.ahead.any { it.unknown }) appendLine("- Off status \"?\": the app couldn't read it, so that turn may or may not go before me.")
        appendLine("- Trains go to the board in position order, top first, to the first turn that's free at the call time.")
        appendLine("- A0: available (but not before any time in its Rest column).")
        appendLine("- HT (also shown \"** HT\"): hold turn. Keeps its spot, can't go before its Return time; trains can pass it meanwhile.")
        appendLine("- \"**\" alone: spare turn. A spare works it, so it goes out ahead of me, right away.")
        appendLine("- I can't go before my own rest ends.")
        appendLine()
        appendLine("ME (CATS)")
        val c = s.cats
        appendLine("- Board position: ${c.boardPosition?.let { "%02d".format(it) } ?: "?"}")
        appendLine("- Status: ${c.status ?: "?"} · location: ${c.location ?: "?"}")
        appendLine("- Rest until: ${c.restUntil?.let(DayTime::format) ?: "none"}" + (c.expectedReturn?.let { " · Expected Return ${DayTime.format(it)}" } ?: ""))
        away.forEach { appendLine("- $it") }
        appendLine()
        appendLine("AHEAD OF ME ON THE BOARD")
        if (p.ahead.isEmpty()) appendLine("- nobody")
        p.ahead.forEach { e ->
            appendLine(
                "- pos %02d: %s".format(e.pos, if (e.spare) "** (spare turn)" else e.offStatus) +
                    (e.restUntil?.let { " · rest until ${DayTime.format(it)}" } ?: "") +
                    (e.returnAt?.let { " · return ${DayTime.format(it)}" } ?: ""),
            )
        }
        appendLine()
        appendLine("POOL LINEUP (in planned order)")
        if (s.trains.isEmpty()) appendLine("- no trains listed")
        s.trains.sortedBy { it.planned }.forEach { t ->
            appendLine("- ${t.label} · ${t.status} ${DayTime.format(t.planned)} · call ${DayTime.format(t.planned.minusMinutes(callLeadMin))}" +
                if (OrderWatch.isOpen(t, s.justOrdered, now, callLeadMin)) " · JUST ORDERED" else "")
        }
        appendLine()
        appendLine("THE APP'S ESTIMATE")
        p.assignments.forEach { a ->
            val who = when {
                a.isMe -> "ME"
                a.pos != null -> "pos %02d".format(a.pos)
                else -> "someone behind me"
            }
            appendLine("- ${a.train.label} (call ${DayTime.clock(a.orderAt)}) → $who")
        }
        appendLine(
            p.myTrain?.let { (if (it.sure) "Mine (ordered, and nobody ahead can take it)" else "Likely mine") + ": ${it.train.label}, call ${DayTime.format(it.orderAt)}." }
                ?: "None of these reach me: ${p.trainsBeyondLineup} more train(s) needed.",
        )
    }
}
