package app.railwaytime.core

import java.time.Duration
import java.time.LocalDateTime

/** How one train's planned time has moved while the app watched. */
data class TrainTrack(
    val label: String,
    val first: LocalDateTime,
    val last: LocalDateTime,
    val pushes: Int,
    val since: LocalDateTime,
    val seen: LocalDateTime,
    /** Its call time came, so how far it slid has been noted. */
    val done: Boolean = false,
) {
    val slidMin: Long get() = Duration.between(first, last).toMinutes()

    /** "Pushed back 3 times, 2h40 so far", once it has moved later more than once. */
    val note: String? get() = if (pushes < 2 || slidMin <= 0) null else "Pushed back $pushes times, ${Span.text(slidMin)} so far"
}

object Span {
    fun text(min: Long): String = if (min < 60) "$min min" else if (min % 60 == 0L) "${min / 60} h" else "%dh%02d".format(min / 60, min % 60)
}

/** The app's guess from [at] until the next one. [label] is null when no train in the lineup reached you. */
data class Guess(val at: LocalDateTime, val label: String?, val call: LocalDateTime?)

/** A trip you took, and what the app had guessed [TripLog.EARLY_H] hours before the call. */
data class Trip(val at: LocalDateTime, val label: String?, val guess: String, val missMin: Long?) {
    val right: Boolean get() = label == guess
}

/** What the history says. Nothing is drawn from it until there's enough of it. */
data class Learned(
    val trips: Int = 0,
    val right: Int = 0,
    /** Your real call against the early guess, in minutes: the usual spread. Null until [TripLog.ENOUGH_TRIPS]. */
    val missLow: Long? = null,
    val missHigh: Long? = null,
    /** How far trains here slide on a bad day. */
    val slideMin: Long = DEFAULT_SLIDE,
    val slides: Int = 0,
) {
    val enoughTrips: Boolean get() = trips >= TripLog.ENOUGH_TRIPS

    companion object { const val DEFAULT_SLIDE = 120L }
}

/**
 * The small history kept on the phone: how trains' times move, what the app guessed, and which train
 * you really got. Trains and times only, never anyone's name or initials. Lines of text, so it's easy to store.
 */
object TripLog {
    const val EARLY_H = 6L
    const val ENOUGH_TRIPS = 5
    const val ENOUGH_SLIDES = 10
    private const val MAX_TRIPS = 60
    private const val MAX_SLIDES = 200
    private const val SLACK_MIN = 5L

    /** Follows each train through a new board. Returns the tracks, and the slide of any train whose call time came. */
    fun track(old: List<TrainTrack>, trains: List<PoolTrain>, now: LocalDateTime, lead: Long): Pair<List<TrainTrack>, List<Long>> {
        val on = trains.associateBy { it.label }
        val slides = mutableListOf<Long>()
        val known = old.filter { it.seen.isAfter(now.minusHours(36)) }.map { t ->
            val planned = on[t.label]?.planned
            val moved = planned?.let { Duration.between(t.last, it).toMinutes() } ?: 0
            var next = if (planned == null) t else t.copy(
                last = if (kotlin.math.abs(moved) >= SLACK_MIN) planned else t.last,
                pushes = t.pushes + if (moved >= SLACK_MIN) 1 else 0,
                seen = now,
            )
            val call = next.last.minusMinutes(lead)
            if (!next.done && !call.isAfter(now)) {
                // Only trains watched up to their call, for a few hours, say anything about sliding.
                if (!t.seen.isBefore(now.minusHours(1)) && !next.since.isAfter(call.minusHours(3))) slides += next.slidMin.coerceAtLeast(0)
                next = next.copy(done = true)
            }
            next
        }
        val had = known.map { it.label }.toSet()
        val fresh = on.values.filter { it.label !in had }.map {
            TrainTrack(it.label, it.planned, it.planned, 0, now, now, done = !it.planned.minusMinutes(lead).isAfter(now))
        }
        return known + fresh to slides
    }

    /** Adds the guess if it changed; three days are kept. */
    fun guess(old: List<Guess>, label: String?, call: LocalDateTime?, now: LocalDateTime): List<Guess> {
        val list = old.filter { it.at.isAfter(now.minusDays(3)) }
        val last = list.lastOrNull()
        return if (last != null && last.label == label && last.call == call) list else list + Guess(now, label, call)
    }

    fun guessAt(guesses: List<Guess>, t: LocalDateTime): Guess? = guesses.lastOrNull { !it.at.isAfter(t) }

    /** Trains you could have been called for, going on duty at [at]: the closest call time first. */
    fun candidates(tracks: List<TrainTrack>, at: LocalDateTime, lead: Long): List<TrainTrack> = tracks
        .filter { it.last.minusMinutes(lead).let { c -> c.isAfter(at.minusHours(8)) && c.isBefore(at.plusHours(2)) } }
        .sortedBy { kotlin.math.abs(Duration.between(it.last, at).toMinutes()) }

    /** Scores a trip. [got] null = a train the app never saw. Null when there was no guess that early. */
    fun score(guesses: List<Guess>, got: TrainTrack?, onDutyAt: LocalDateTime, lead: Long): Trip? {
        val call = got?.last?.minusMinutes(lead) ?: onDutyAt.minusMinutes(lead)
        val g = guessAt(guesses, call.minusHours(EARLY_H)) ?: return null
        val label = g.label ?: return null
        return Trip(call, got?.label, label, if (got == null || g.call == null) null else Duration.between(g.call, call).toMinutes())
    }

    fun addTrip(old: List<Trip>, t: Trip) = (old + t).takeLast(MAX_TRIPS)
    fun addSlides(old: List<Long>, new: List<Long>) = (old + new).takeLast(MAX_SLIDES)

    fun learn(trips: List<Trip>, slides: List<Long>): Learned {
        val misses = trips.mapNotNull { it.missMin }.sorted()
        val enough = misses.size >= ENOUGH_TRIPS
        return Learned(
            trips = trips.size,
            right = trips.count { it.right },
            missLow = if (enough) pick(misses, 0.1).coerceIn(-720, 0) else null,
            missHigh = if (enough) pick(misses, 0.9).coerceIn(0, 720) else null,
            slideMin = if (slides.size >= ENOUGH_SLIDES) pick(slides.sorted(), 0.8).coerceIn(30, 360) else Learned.DEFAULT_SLIDE,
            slides = slides.size,
        )
    }

    private fun pick(sorted: List<Long>, q: Double) = sorted[Math.round((sorted.size - 1) * q).toInt()]

    // One line each, fields split by "|". A line that can't be read is skipped.
    private fun <T> read(text: String?, make: (List<String>) -> T): List<T> =
        text.orEmpty().lines().filter { it.isNotBlank() }.mapNotNull { runCatching { make(it.split('|')) }.getOrNull() }
    private fun time(s: String) = LocalDateTime.parse(s)

    fun writeTracks(l: List<TrainTrack>) = l.joinToString("\n") { "${it.label}|${it.first}|${it.last}|${it.pushes}|${it.since}|${it.seen}|${it.done}" }
    fun readTracks(s: String?) = read(s) { TrainTrack(it[0], time(it[1]), time(it[2]), it[3].toInt(), time(it[4]), time(it[5]), it[6].toBoolean()) }
    fun writeGuesses(l: List<Guess>) = l.joinToString("\n") { "${it.at}|${it.label.orEmpty()}|${it.call ?: ""}" }
    fun readGuesses(s: String?) = read(s) { Guess(time(it[0]), it[1].ifEmpty { null }, it[2].ifEmpty { null }?.let(::time)) }
    fun writeTrips(l: List<Trip>) = l.joinToString("\n") { "${it.at}|${it.label.orEmpty()}|${it.guess}|${it.missMin ?: ""}" }
    fun readTrips(s: String?) = read(s) { Trip(time(it[0]), it[1].ifEmpty { null }, it[2], it[3].toLongOrNull()) }
}
