package app.railwaytime

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import app.railwaytime.core.BoardWatch
import app.railwaytime.core.DayTime
import app.railwaytime.core.Predictor
import app.railwaytime.core.RailClock
import app.railwaytime.core.Reminders
import java.time.Instant
import java.time.LocalDateTime

/**
 * Every new board goes through here: saved, checked for WORKING, compared with the last one
 * (someone jumps ahead, rest broken, likely train changes, you're next out), and the timed
 * reminders (call heads-up, rest's up) are set from it.
 */
object BoardAlerts {
    private const val CHANNEL = "board_alerts"
    private const val ID_HEADS_UP = 110
    private const val ID_REST_UP = 111
    private const val ID_NEXT_OUT = 112
    private const val ID_STALE = 113
    private const val ID_SIGN_IN = 114

    /** What the alert's SIGN IN button does: open CN's sign-in, or clear the old sign-in first. */
    enum class SignIn { NORMAL, FRESH }

    fun save(context: Context, text: String, url: String?) {
        val store = Store(context)
        val old = store.snapshot()
        val before = store.pageText
        store.saveBoard(text, url)
        Trips.onBoard(store)
        Duty.checkWorking(context)
        context.getSystemService(NotificationManager::class.java).run { cancel(ID_STALE); cancel(ID_SIGN_IN) } // fresh board now
        val now = RailClock.boardNow(store.settings, Instant.now())
        val lead = store.settings.callLeadMin.toLong()
        val new = store.snapshot()!!
        val alerts = mutableListOf<Pending>()

        if (old != null && before != text) {
            if (old.isUsable && new.isUsable) {
                // A train that keeps sliding: say so, so you don't get up for nothing.
                val sliding = Predictor.predict(new, now, lead).myTrain?.let { m -> store.tracks.firstOrNull { it.label == m.train.label }?.note }
                BoardWatch.compare(old, new, now, lead).map { a ->
                    if (sliding != null && a.kind in listOf(BoardWatch.Kind.TRAIN_CHANGED, BoardWatch.Kind.ORDERED)) a.copy(body = "${a.body} $sliding.") else a
                }.forEach { a ->
                    store.log("alert: ${a.title} — ${a.body}")
                    val aboutTrain = a.kind == BoardWatch.Kind.TRAIN_CHANGED || a.kind == BoardWatch.Kind.ORDERED
                    val rank = when (a.kind) {
                        BoardWatch.Kind.ORDERED -> 0
                        BoardWatch.Kind.REST_BROKEN -> 1
                        BoardWatch.Kind.JUMPED_AHEAD -> 2
                        BoardWatch.Kind.TRAIN_CHANGED -> 4
                    }
                    if (if (aboutTrain) store.trainAlerts else store.boardAlerts) alerts += Pending(rank, 100 + a.kind.ordinal, a.title, a.body)
                }
            }
        }

        // You're next out: only when that becomes true, not on every refresh.
        if (new.cats.boardPosition != null && !Duty.isWorking(new.cats)) {
            val p = Predictor.predict(new, now, lead)
            val next = Reminders.isNextOut(p)
            val ordered = alerts.any { it.rank == 0 }
            if (next && !store.lastNextOut && store.nextOutAlerts && !ordered) { // "ordered" already says it
                store.log("alert: you're next out")
                alerts += Pending(3, ID_NEXT_OUT, "You're next out", Reminders.nextOutBody(p))
            }
            // The call heads-up would only repeat an order alert going out this minute.
            Reminders.headsUp(p, now, store.headsUpMin.toLong())?.let { if (ordered && !it.at.isAfter(now)) store.sentHeadsUp = it.key }
            store.lastNextOut = next
        }
        // Several at once: the one that matters most fills the screen and carries the others with it.
        alerts.sortedBy { it.rank }.let { list ->
            list.drop(1).forEach { post(context, it.id, it.title, it.body, big = false) }
            list.firstOrNull()?.let { top ->
                post(context, top.id, top.title, (listOf(top.body) + list.drop(1).map { "${it.title}. ${it.body}" }).joinToString("\n\n"))
            }
        }
        Reminder.arm(context)
        LiveBoard.sync(context)
    }

    private class Pending(val rank: Int, val id: Int, val title: String, val body: String)

    /** Shown only off duty, and only with notification permission. */
    /** [big]: also fill the screen (over the lock screen) when the phone is locked or asleep. */
    fun post(context: Context, id: Int, title: String, body: String, napButton: Boolean = false, big: Boolean = true, signIn: SignIn? = null) {
        val store = Store(context)
        if (store.onDuty) return
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            store.log("alert not shown: notifications are off for this app")
            return
        }
        val nm = context.getSystemService(NotificationManager::class.java)
        ensureChannel(context)
        val open = PendingIntent.getActivity(
            context, if (signIn == null) 3 else 5 + signIn.ordinal,
            signIn?.let { IvrmActivity.fromAlert(context, it) } ?: Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val b = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_refresh)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setContentIntent(open)
            .setAutoCancel(true)
        if (signIn != null) b.addAction(Notification.Action.Builder(null, "Sign in", open).build())
        if (napButton) {
            val nap = PendingIntent.getActivity(
                context, 4, Intent(context, NapActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            b.addAction(Notification.Action.Builder(null, "Set Nap Stop", nap).build())
        }
        val screen = Intent(context, AlertActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(AlertActivity.EXTRA_ID, id)
            .putExtra(AlertActivity.EXTRA_TITLE, title)
            .putExtra(AlertActivity.EXTRA_BODY, body)
            .putExtra(AlertActivity.EXTRA_NAP, napButton)
            .putExtra(AlertActivity.EXTRA_SIGN_IN, signIn?.name)
        if (big && store.bigAlerts) {
            val full = PendingIntent.getActivity(
                context, 1000 + id, screen,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            // Android fills the screen when the phone is locked or asleep; in use, it drops down from the top.
            b.setFullScreenIntent(full, true)
                .setCategory(Notification.CATEGORY_REMINDER)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
        }
        // One slot per kind: a newer alert of the same kind replaces the older one.
        nm.notify(id, b.build())
        // While you're using the phone Android only drops a full-screen notification down from the
        // top. With "Display over other apps" allowed, open the alert screen over whatever's showing.
        if (big && store.bigAlerts) FullScreen.open(context, screen)
    }

    private fun ensureChannel(context: Context) {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Board alerts", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Board changes, call heads-up, rest's up, next out, board out of date"
            },
        )
    }

    /** The Board alerts channel still pops up (Android lets you turn that down per channel). */
    fun channelLoud(context: Context): Boolean {
        ensureChannel(context)
        val nm = context.getSystemService(NotificationManager::class.java)
        return nm.areNotificationsEnabled() &&
            (nm.getNotificationChannel(CHANNEL)?.importance ?: 0) >= NotificationManager.IMPORTANCE_HIGH
    }

    fun channelSettings(context: Context): Intent =
        Intent(android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
            .putExtra(android.provider.Settings.EXTRA_CHANNEL_ID, CHANNEL)

    /** Everything big-screen alerts need, in the order to fix them. */
    fun bigScreenChecks(context: Context): List<Pair<String, Boolean>> {
        val nm = context.getSystemService(NotificationManager::class.java)
        return listOf(
            "Big screen switch on" to Store(context).bigAlerts,
            "Notifications allowed" to (Build.VERSION.SDK_INT < 33 ||
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED),
            "Board alerts set to pop on screen" to channelLoud(context),
            "Full-screen notifications (locked phone)" to (Build.VERSION.SDK_INT < 34 || nm.canUseFullScreenIntent()),
            "Display over other apps (phone in use)" to FullScreen.allowed(context),
        )
    }

    /** A pretend alert 10 s from now, to check big screen works locked and in use. */
    fun sendTest(context: Context) {
        val app = context.applicationContext
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            post(app, 199, "Test alert", "If this fills your screen, big screen alerts are working.")
        }, 10_000)
    }

    /** CN needs you to sign in again. Once per expiry, or whenever you [asked] for a refresh yourself. */
    fun signInNeeded(context: Context, why: app.railwaytime.core.SignInCheck.Verdict, asked: Boolean) {
        val store = Store(context)
        val at = store.fetchedAt
        if (store.onDuty || !store.signInAlerts || (!asked && (at == 0L || store.signInSentFor == at))) return
        store.signInSentFor = at
        val refused = why == app.railwaytime.core.SignInCheck.Verdict.REFUSED
        val title = when (why) {
            app.railwaytime.core.SignInCheck.Verdict.EXPIRED -> "CN sign-in expired"
            app.railwaytime.core.SignInCheck.Verdict.REFUSED -> "CN refused the old sign-in"
            else -> "CN sign-in has probably expired"
        }
        val last = if (at == 0L) "" else "Your board stopped updating at ${DayTime.clock(RailClock.railNow(store.settings, Instant.ofEpochMilli(at)))} railtime. "
        store.log("alert: $title")
        post(
            context, ID_SIGN_IN, title, "${last}Sign in again to keep your train and call alerts right.",
            signIn = if (refused) SignIn.FRESH else SignIn.NORMAL,
        )
    }

    /** Checked every 15 minutes while off duty: no fresh board means no alerts, so say so. */
    fun checkStale(context: Context) {
        val store = Store(context)
        if (store.onDuty || !store.staleAlerts) return
        val at = store.fetchedAt
        if (!Reminders.isStale(at, System.currentTimeMillis(), store.staleMin.toLong()) || store.staleSentFor == at) return
        store.staleSentFor = at
        val last = DayTime.clock(LocalDateTime.ofInstant(Instant.ofEpochMilli(at), store.settings.homeZone))
        val fix = when (store.status) {
            Store.Status.BLOCKED -> "CN refused the page: sign in again, or update from Chrome."
            Store.Status.SIGN_IN -> "Your CN sign-in expired: sign in again."
            else -> "Tap ⟳, or update from Chrome."
        }
        store.log("alert: board out of date (last $last)")
        post(context, ID_STALE, "Board not updated since $last", "Alerts can't work without a fresh board. $fix", signIn = when (store.status) {
            Store.Status.SIGN_IN -> SignIn.NORMAL
            Store.Status.BLOCKED -> SignIn.FRESH
            else -> null
        })
    }

    /** Call heads-up and rest's up: exact alarms at the right moment, worked out again when they fire. */
    object Reminder {
        const val ACTION = "app.railwaytime.REMINDER"
        private const val EARLY_OK_MS = 2 * 60_000L
        private const val OLD_BOARD_MS = 30 * 60_000L

        private fun pending(context: Context, kind: String) = PendingIntent.getBroadcast(
            context, kind.hashCode(),
            Intent(context, ReminderReceiver::class.java).setAction(ACTION).putExtra("kind", kind),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        private class Item(val kind: String, val due: Reminders.Due?, val enabled: Boolean, val sent: String?)

        private fun items(context: Context): List<Item> {
            val store = Store(context)
            val s = store.snapshot()
            val now = RailClock.boardNow(store.settings, Instant.now())
            val p = s?.takeIf { it.cats.boardPosition != null && !Duty.isWorking(it.cats) }
                ?.let { Predictor.predict(it, now, store.settings.callLeadMin.toLong()) }
            return listOf(
                Item("heads_up", p?.let { Reminders.headsUp(it, now, store.headsUpMin.toLong()) }, store.headsUpAlerts, store.sentHeadsUp),
                Item("rest_up", s?.let { Reminders.restUp(it, p, now) }, store.restUpAlerts, store.sentRestUp),
            )
        }

        /** Sets (or clears) both alarms from the current board. Sends a heads-up now if it's already due. */
        fun arm(context: Context) {
            val store = Store(context)
            val am = context.getSystemService(AlarmManager::class.java)
            items(context).forEach { item ->
                am.cancel(pending(context, item.kind))
                val due = item.due ?: return@forEach
                if (store.onDuty || !item.enabled || item.sent == due.key) return@forEach
                val at = RailClock.boardToInstant(store.settings, due.at).toEpochMilli()
                if (at <= System.currentTimeMillis() + EARLY_OK_MS) {
                    if (item.kind == "heads_up") fire(context, item.kind) // call is close already
                    return@forEach
                }
                val exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
                if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending(context, item.kind))
                else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending(context, item.kind))
            }
        }

        /** The alarm went off: send it if the board still says so, and only once. */
        fun fire(context: Context, kind: String) {
            val store = Store(context)
            val item = items(context).firstOrNull { it.kind == kind } ?: return
            val due = item.due ?: return
            if (store.onDuty || !item.enabled || item.sent == due.key) return
            val at = RailClock.boardToInstant(store.settings, due.at).toEpochMilli()
            if (at > System.currentTimeMillis() + EARLY_OK_MS) { arm(context); return } // moved later
            store.log("reminder: ${due.title}")
            // Worked out from the last board read: say so when that's not a recent one.
            val old = System.currentTimeMillis() - store.fetchedAt > OLD_BOARD_MS
            val body = due.body + if (old) " (Board last read ${DayTime.clock(RailClock.railNow(store.settings, Instant.ofEpochMilli(store.fetchedAt)))} railtime, so check it.)" else ""
            when (kind) {
                "heads_up" -> { store.sentHeadsUp = due.key; post(context, ID_HEADS_UP, due.title, body, napButton = true) }
                "rest_up" -> { store.sentRestUp = due.key; post(context, ID_REST_UP, due.title, body) }
            }
        }

        fun cancelAll(context: Context) {
            val am = context.getSystemService(AlarmManager::class.java)
            listOf("heads_up", "rest_up").forEach { am.cancel(pending(context, it)) }
        }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        BoardAlerts.Reminder.fire(context, intent.getStringExtra("kind") ?: return)
    }
}
