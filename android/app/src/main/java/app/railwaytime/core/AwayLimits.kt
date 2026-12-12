package app.railwaytime.core

import java.time.Duration
import java.time.LocalDateTime

/**
 * Away from home: you should be called within 14 h of tying up on the mainline, 18 h on a branch.
 * Times are board times (railtime).
 */
object AwayLimits {
    data class Limit(val hours: Int, val name: String, val by: LocalDateTime)

    /** A tie-up older than this is from an earlier trip and isn't used. */
    private const val MAX_AGE_H = 30L

    fun isAway(location: String?) = location?.contains("AWAY", ignoreCase = true) == true

    fun limits(tieUp: LocalDateTime?, now: LocalDateTime, branch: Boolean, mainline: Boolean): List<Limit> {
        if (tieUp == null || tieUp.isAfter(now) || Duration.between(tieUp, now).toHours() >= MAX_AGE_H) return emptyList()
        return listOfNotNull(
            Limit(14, "mainline", tieUp.plusHours(14)).takeIf { mainline },
            Limit(18, "branch", tieUp.plusHours(18)).takeIf { branch },
        )
    }

    /** "18h 04:30", or "18h passed". */
    fun short(l: Limit, now: LocalDateTime) = if (l.by.isAfter(now)) "${l.hours}h ${DayTime.clock(l.by)}" else "${l.hours}h passed"

    /** "18 h (branch) by 04:30 tmrw · in 7h10". */
    fun long(l: Limit, now: LocalDateTime) =
        "${l.hours} h (${l.name}) by ${DayTime.clock(l.by)} ${DayTime.dayWord(now, l.by)}" +
            if (l.by.isAfter(now)) " · ${DayTime.until(now, l.by)}" else " · passed"

    /** The latest moment before [now] showing [hour]:[minute] (a tie-up time you pick is in the past). */
    fun lastAt(now: LocalDateTime, hour: Int, minute: Int): LocalDateTime {
        val today = now.toLocalDate().atTime(hour, minute)
        return if (today.isAfter(now)) today.minusDays(1) else today
    }
}
