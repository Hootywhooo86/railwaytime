package app.railwaytime

import android.content.Context
import app.railwaytime.core.Predictor
import app.railwaytime.core.RailClock
import app.railwaytime.core.TrainTrack
import app.railwaytime.core.TripLog
import java.time.Instant

/** Keeps the trip history from boards that were read anyway. Never fetches anything, never leaves the phone. */
object Trips {
    private const val ASK_FOR_H = 48L

    /** After each new board: how trains moved, and what the app guesses now. */
    fun onBoard(store: Store) {
        val s = store.snapshot()?.takeIf { it.trains.isNotEmpty() } ?: return
        val lead = store.settings.callLeadMin.toLong()
        val now = RailClock.boardNow(store.settings, Instant.now())
        val (tracks, slides) = TripLog.track(store.tracks, s.trains, now, lead)
        store.tracks = tracks
        if (slides.isNotEmpty()) store.slides = TripLog.addSlides(store.slides, slides)
        if (store.onDuty || s.cats.boardPosition == null || Duty.isWorking(s.cats)) return
        val mine = Predictor.predict(s, now, lead).myTrain
        store.guesses = TripLog.guess(store.guesses, mine?.train?.label, mine?.orderAt, now)
    }

    /** Going on duty: if CATS names the train, note it; otherwise ask once you're off duty again. */
    fun onDuty(store: Store) {
        val lead = store.settings.callLeadMin.toLong()
        val now = RailClock.boardNow(store.settings, Instant.now())
        val could = TripLog.candidates(store.tracks, now, lead)
        if (could.isEmpty() || store.guesses.isEmpty()) return
        store.askTripAt = now
        store.askTripTrains = could
        val cats = store.snapshot()?.cats?.takeIf(Duty::isWorking)?.assignment ?: return
        could.singleOrNull { it.label.substringBefore(' ') in cats.split(Regex("\\s+")) }?.let { answer(store, it) }
    }

    /** The trains to choose from, or null when there's nothing to ask. */
    fun question(store: Store): List<TrainTrack>? {
        val at = store.askTripAt ?: return null
        val now = RailClock.boardNow(store.settings, Instant.now())
        return if (at.isBefore(now.minusHours(ASK_FOR_H))) null else store.askTripTrains.takeIf { it.isNotEmpty() }
    }

    /** [got] null = a train that wasn't in the list. */
    fun answer(store: Store, got: TrainTrack?) {
        val at = store.askTripAt ?: return
        TripLog.score(store.guesses, got, at, store.settings.callLeadMin.toLong())?.let { store.trips = TripLog.addTrip(store.trips, it) }
        store.askTripAt = null
    }

    fun learned(store: Store) = TripLog.learn(store.trips, store.slides)
}
