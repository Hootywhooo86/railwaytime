package app.railwaytime

import android.content.Context
import app.railwaytime.core.AppSettings
import app.railwaytime.core.BoardParser
import app.railwaytime.core.BoardSnapshot
import app.railwaytime.core.OrderWatch
import app.railwaytime.core.Guess
import app.railwaytime.core.RailClock
import app.railwaytime.core.TrainTrack
import app.railwaytime.core.Trip
import app.railwaytime.core.TripLog
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime

/** The app's private preferences, on the phone. Only [LiveBoard] sends anything out, and only when you turn it on. */
class Store(context: Context) {
    companion object {
        val WIDGET_TEXT_STEPS = -4..3
    }

    private val prefs = context.applicationContext.getSharedPreferences("railwaytime", Context.MODE_PRIVATE)

    /** BLOCKED: IVRM refuses the app's browser (HTTP 403) — CN's security only lets approved browsers in. */
    enum class Status { NONE, OK, SIGN_IN, ERROR, BLOCKED }

    var onDuty: Boolean
        get() = prefs.getBoolean("on_duty", false)
        set(v) = prefs.edit().putBoolean("on_duty", v).apply()

    /** Last good page text from IVRM; parsed again whenever it's shown. */
    val pageText: String? get() = prefs.getString("page_text", null)
    val fetchedAt: Long get() = prefs.getLong("fetched_at", 0)
    val status: Status get() = runCatching { Status.valueOf(prefs.getString("status", null)!!) }.getOrDefault(Status.NONE)
    val statusDetail: String? get() = prefs.getString("status_detail", null)
    val statusAt: Long get() = prefs.getLong("status_at", 0)

    /** The page the board was last read from (often reached via SharePoint → Mobile Crew). */
    val boardUrl: String? get() = prefs.getString("board_url", null)

    fun saveBoard(text: String, url: String?) {
        val now = System.currentTimeMillis()
        val s = settings
        fun boardTime(ms: Long) = RailClock.boardNow(s, Instant.ofEpochMilli(ms))
        val open = OrderWatch.update(
            snapshot(), fetchedAt.takeIf { it > 0 }?.let(::boardTime),
            BoardParser.parse(text, LocalDate.now()), boardTime(now), s.callLeadMin.toLong(),
        )
        if (signedInSince == 0L) signedInSince = now
        val edit = prefs.edit()
            .putString("just_ordered", open.entries.joinToString("\n") { "${it.key}=${it.value}" })
        if (url != null && url.startsWith("http")) edit.putString("board_url", url)
        edit
            .putString("page_text", text)
            .putLong("fetched_at", now)
            .putString("status", Status.OK.name)
            .putInt("misses", 0)
            .remove("status_detail")
            .putLong("status_at", now)
            .apply()
    }

    /** First board read since the last CN sign-in (0 = signed out), to see how long sign-ins last. */
    var signedInSince: Long
        get() = prefs.getLong("signed_in_since", 0)
        set(v) = prefs.edit().putLong("signed_in_since", v).apply()

    /** No signal says nothing about the sign-in, so an expired or refused one stays marked. */
    fun setStatusOffline() {
        if (status == Status.OK || status == Status.ERROR) setStatus(Status.ERROR, "No signal. I'll read it as soon as it's back.")
    }

    fun setStatus(status: Status, detail: String? = null) {
        if ((status == Status.SIGN_IN || status == Status.BLOCKED) && signedInSince > 0) {
            log("the CN sign-in lasted ${app.railwaytime.core.Span.text((fetchedAt - signedInSince) / 60_000)}")
            signedInSince = 0
        }
        prefs.edit()
            .putString("status", status.name)
            .putString("status_detail", detail)
            .putLong("status_at", System.currentTimeMillis())
            .apply()
    }

    /** Recent sign-in/refresh steps (addresses without query strings, errors) for "Share debug info". */
    val log: List<String> get() = prefs.getString("log", "")!!.lines().filter { it.isNotBlank() }

    fun log(line: String) {
        val stamp = java.time.LocalTime.now().withNano(0)
        prefs.edit().putString("log", (log + "$stamp $line").takeLast(80).joinToString("\n")).apply()
    }

    /** A refresh is running (shown as "Refreshing…"); ignored if older than two minutes. */
    var refreshing: Boolean
        get() = System.currentTimeMillis() - prefs.getLong("refreshing_since", 0) < 2 * 60_000L
        set(v) = prefs.edit().putLong("refreshing_since", if (v) System.currentTimeMillis() else 0).apply()

    /** When the next automatic refresh is due (0 = none armed). */
    var nextRefreshAt: Long
        get() = prefs.getLong("next_refresh_at", 0)
        set(v) = prefs.edit().putLong("next_refresh_at", v).apply()

    /** When a refresh last started, successful or not. */
    var lastAttemptAt: Long
        get() = prefs.getLong("last_attempt_at", 0)
        set(v) = prefs.edit().putLong("last_attempt_at", v).apply()

    /** CATS said WORKING on the last board (to switch on duty only when that changes). */
    var lastWorking: Boolean
        get() = prefs.getBoolean("last_working", false)
        set(v) = prefs.edit().putBoolean("last_working", v).apply()

    /** Nap Stop alarm time (0 = none). */
    var napAt: Long
        get() = prefs.getLong("nap_at", 0)
        set(v) = prefs.edit().putLong("nap_at", v).apply()

    enum class NapSound { HORN, PHONE }

    var napSound: NapSound
        get() = runCatching { NapSound.valueOf(prefs.getString("nap_sound", null)!!) }.getOrDefault(NapSound.HORN)
        set(v) = prefs.edit().putString("nap_sound", v.name).apply()

    /** Last clipboard text checked for a board (so a copy is only imported once). */
    var lastClipHash: Int
        get() = prefs.getInt("last_clip_hash", 0)
        set(v) = prefs.edit().putInt("last_clip_hash", v).apply()

    /** Colours: a preset id, plus your own accents (0 = the preset's). */
    var themeId: String?
        get() = prefs.getString("theme_id", null)
        set(v) = prefs.edit().putString("theme_id", v).apply()
    var themeAccent: Int
        get() = prefs.getInt("theme_accent", 0)
        set(v) = prefs.edit().putInt("theme_accent", v).apply()
    var themeAccent2: Int
        get() = prefs.getInt("theme_accent2", 0)
        set(v) = prefs.edit().putInt("theme_accent2", v).apply()

    /** Widget text size: steps from normal (−1 = one size smaller). */
    var widgetTextStep: Int
        get() = prefs.getInt("widget_text_step", 0).coerceIn(WIDGET_TEXT_STEPS)
        set(v) = prefs.edit().putInt("widget_text_step", v.coerceIn(WIDGET_TEXT_STEPS)).apply()

    /** Notify when someone jumps ahead of you or your rest is broken. */
    var boardAlerts: Boolean
        get() = prefs.getBoolean("board_alerts", true)
        set(v) = prefs.edit().putBoolean("board_alerts", v).apply()

    /** Notify when the likely train changes. */
    var trainAlerts: Boolean
        get() = prefs.getBoolean("train_alerts", true)
        set(v) = prefs.edit().putBoolean("train_alerts", v).apply()

    /** Reminder switches (all on by default) and what was already sent, so nothing repeats. */
    var headsUpAlerts: Boolean
        get() = prefs.getBoolean("heads_up_alerts", true)
        set(v) = prefs.edit().putBoolean("heads_up_alerts", v).apply()
    var headsUpMin: Int
        get() = prefs.getInt("heads_up_min", 60)
        set(v) = prefs.edit().putInt("heads_up_min", v).apply()
    /** Show alerts full screen over the lock screen. */
    var bigAlerts: Boolean
        get() = prefs.getBoolean("big_alerts", true)
        set(v) = prefs.edit().putBoolean("big_alerts", v).apply()
    var askedBigScreen: Boolean
        get() = prefs.getBoolean("asked_big_screen", false)
        set(v) = prefs.edit().putBoolean("asked_big_screen", v).apply()
    var staleAlerts: Boolean
        get() = prefs.getBoolean("stale_alerts", true)
        set(v) = prefs.edit().putBoolean("stale_alerts", v).apply()
    var staleMin: Int
        get() = prefs.getInt("stale_min", 180)
        set(v) = prefs.edit().putInt("stale_min", v).apply()
    var restUpAlerts: Boolean
        get() = prefs.getBoolean("rest_up_alerts", true)
        set(v) = prefs.edit().putBoolean("rest_up_alerts", v).apply()
    var nextOutAlerts: Boolean
        get() = prefs.getBoolean("next_out_alerts", true)
        set(v) = prefs.edit().putBoolean("next_out_alerts", v).apply()
    var sentHeadsUp: String?
        get() = prefs.getString("sent_heads_up", null)
        set(v) = prefs.edit().putString("sent_heads_up", v).apply()
    var sentRestUp: String?
        get() = prefs.getString("sent_rest_up", null)
        set(v) = prefs.edit().putString("sent_rest_up", v).apply()
    /** Full-screen alert when CN needs you to sign in again; sent once per board (its read time). */
    var signInAlerts: Boolean
        get() = prefs.getBoolean("sign_in_alerts", true)
        set(v) = prefs.edit().putBoolean("sign_in_alerts", v).apply()
    var signInSentFor: Long
        get() = prefs.getLong("sign_in_sent_for", 0)
        set(v) = prefs.edit().putLong("sign_in_sent_for", v).apply()
    /** The expiry (by its last board) for which opening the app already tried CN's sign-in by itself. */
    var renewedFor: Long
        get() = prefs.getLong("renewed_for", 0)
        set(v) = prefs.edit().putLong("renewed_for", v).apply()
    /** Background reads in a row, with internet, that didn't get the board. */
    var misses: Int
        get() = prefs.getInt("misses", 0)
        set(v) = prefs.edit().putInt("misses", v).apply()
    var staleSentFor: Long
        get() = prefs.getLong("stale_sent_for", 0)
        set(v) = prefs.edit().putLong("stale_sent_for", v).apply()
    var lastNextOut: Boolean
        get() = prefs.getBoolean("last_next_out", false)
        set(v) = prefs.edit().putBoolean("last_next_out", v).apply()

    /** When you tied up (epoch ms, 0 = unknown): set when you switch to off duty, or by hand. */
    var tieUpAt: Long
        get() = prefs.getLong("tie_up_at", 0)
        set(v) = prefs.edit().putLong("tie_up_at", v).apply()

    /** Away from home: show the 18 h (branch) and/or 14 h (mainline) call-by time. */
    var awayBranch: Boolean
        get() = prefs.getBoolean("away_branch", true)
        set(v) = prefs.edit().putBoolean("away_branch", v).apply()
    var awayMainline: Boolean
        get() = prefs.getBoolean("away_mainline", false)
        set(v) = prefs.edit().putBoolean("away_mainline", v).apply()

    /** Live AI connection (see [LiveBoard]): off by default. */
    var liveOn: Boolean
        get() = prefs.getBoolean("live_on", false)
        set(v) = prefs.edit().putBoolean("live_on", v).apply()
    /** This phone's own key for sending, once paired. */
    var livePhoneKey: String?
        get() = prefs.getString("live_phone_key", null)
        set(v) = prefs.edit().putString("live_phone_key", v).apply()
    /** The key inside the link you give your AI. */
    var liveReadKey: String?
        get() = prefs.getString("live_read_key", null)
        set(v) = prefs.edit().putString("live_read_key", v).apply()
    var liveStatus: String?
        get() = prefs.getString("live_status", null)
        set(v) = prefs.edit().putString("live_status", v).apply()

    /** When an AI last read the board through the link (epoch ms, 0 = not yet). */
    var liveReadAt: Long
        get() = prefs.getLong("live_read_at", 0)
        set(v) = prefs.edit().putLong("live_read_at", v).apply()

    /** The trip history (see [TripLog]): on this phone only, never backed up or sent. */
    var tracks: List<TrainTrack>
        get() = TripLog.readTracks(prefs.getString("trip_tracks", null))
        set(v) = prefs.edit().putString("trip_tracks", TripLog.writeTracks(v)).apply()
    var guesses: List<Guess>
        get() = TripLog.readGuesses(prefs.getString("trip_guesses", null))
        set(v) = prefs.edit().putString("trip_guesses", TripLog.writeGuesses(v)).apply()
    var trips: List<Trip>
        get() = TripLog.readTrips(prefs.getString("trip_trips", null))
        set(v) = prefs.edit().putString("trip_trips", TripLog.writeTrips(v)).apply()
    var slides: List<Long>
        get() = prefs.getString("trip_slides", "")!!.split(',').mapNotNull { it.toLongOrNull() }
        set(v) = prefs.edit().putString("trip_slides", v.joinToString(",")).apply()
    /** You went on duty and the app doesn't know for which train: when (board time), and the trains it could be. */
    var askTripAt: LocalDateTime?
        get() = prefs.getString("trip_ask_at", null)?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }
        set(v) = prefs.edit().putString("trip_ask_at", v?.toString()).apply()
    var askTripTrains: List<TrainTrack>
        get() = TripLog.readTracks(prefs.getString("trip_ask_trains", null))
        set(v) = prefs.edit().putString("trip_ask_trains", TripLog.writeTracks(v)).apply()

    fun forgetTrips() {
        val edit = prefs.edit()
        listOf("trip_tracks", "trip_guesses", "trip_trips", "trip_slides", "trip_ask_at", "trip_ask_trains").forEach(edit::remove)
        edit.apply()
    }

    /** Folded sections on the main screen. */
    fun isOpen(section: String, default: Boolean) = prefs.getBoolean("open_$section", default)
    fun setOpen(section: String, open: Boolean) = prefs.edit().putBoolean("open_$section", open).apply()

    /** The Picasso painted from your board. */
    var picasso: Boolean
        get() = prefs.getBoolean("picasso", true)
        set(v) = prefs.edit().putBoolean("picasso", v).apply()

    /** The device certificate you picked for CN, reused by background refreshes. */
    var certAlias: String?
        get() = prefs.getString("cert_alias", null)
        set(v) = prefs.edit().putString("cert_alias", v).apply()

    fun snapshot(): BoardSnapshot? = pageText?.let { BoardParser.parse(it, LocalDate.now()).copy(justOrdered = justOrdered) }

    private val justOrdered: Map<String, LocalDateTime>
        get() = prefs.getString("just_ordered", "")!!.lines().filter { '=' in it }
            .associate { it.substringBefore('=') to LocalDateTime.parse(it.substringAfter('=')) }

    var settings: AppSettings
        get() {
            val d = AppSettings()
            return AppSettings(
                homeZoneId = prefs.getString("home_zone", d.homeZoneId)!!,
                offsetBeforeMin = prefs.getInt("offset_before", d.offsetBeforeMin),
                switchAt = if (prefs.contains("switch_at")) {
                    prefs.getString("switch_at", null)?.takeIf { it.isNotBlank() }?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }
                } else d.switchAt,
                offsetAfterMin = prefs.getInt("offset_after", d.offsetAfterMin),
                boardInRailtime = prefs.getBoolean("board_in_railtime", d.boardInRailtime),
                callLeadMin = prefs.getInt("call_lead", d.callLeadMin),
                refreshMin = prefs.getInt("refresh_min_v3", d.refreshMin),
                ivrmUrl = prefs.getString("ivrm_url", d.ivrmUrl)!!,
                sharepointUrl = prefs.getString("sharepoint_url", d.sharepointUrl)!!,
            )
        }
        set(s) {
            prefs.edit()
                .putString("home_zone", s.homeZoneId)
                .putInt("offset_before", s.offsetBeforeMin)
                .putString("switch_at", s.switchAt?.toString() ?: "")
                .putInt("offset_after", s.offsetAfterMin)
                .putBoolean("board_in_railtime", s.boardInRailtime)
                .putInt("call_lead", s.callLeadMin)
                .putInt("refresh_min_v3", s.refreshMin)
                .putString("ivrm_url", s.ivrmUrl)
                .putString("sharepoint_url", s.sharepointUrl)
                .apply()
        }
}
