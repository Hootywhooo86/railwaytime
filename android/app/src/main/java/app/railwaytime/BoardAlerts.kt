package app.railwaytime

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import app.railwaytime.core.BoardParser
import app.railwaytime.core.BoardWatch
import app.railwaytime.core.RailClock
import java.time.Instant
import java.time.LocalDate

/**
 * Every new board goes through here: saved, checked for WORKING, and compared with the last
 * one so you get a notification when something odd happens (someone jumps ahead, rest broken).
 */
object BoardAlerts {
    private const val CHANNEL = "board_alerts"

    fun save(context: Context, text: String, url: String?) {
        val store = Store(context)
        val before = store.pageText
        store.saveBoard(text, url)
        Duty.checkWorking(context)
        if (before == null || before == text) return
        val today = LocalDate.now()
        val old = BoardParser.parse(before, today)
        val new = BoardParser.parse(text, today)
        if (!old.isUsable || !new.isUsable) return
        val now = RailClock.boardNow(store.settings, Instant.now())
        BoardWatch.compare(old, new, now, store.settings.callLeadMin.toLong()).forEach { a ->
            store.log("alert: ${a.title} — ${a.body}")
            val wanted = if (a.kind == BoardWatch.Kind.TRAIN_CHANGED) store.trainAlerts else store.boardAlerts
            if (wanted && !store.onDuty) notify(context, a)
        }
    }

    private fun notify(context: Context, a: BoardWatch.Alert) {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            Store(context).log("alert not shown: notifications are off for this app")
            return
        }
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Board alerts", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Someone jumps ahead of you, your rest is broken, or your likely train changes"
            },
        )
        val open = PendingIntent.getActivity(
            context, 3, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_refresh)
            .setContentTitle(a.title)
            .setContentText(a.body)
            .setStyle(Notification.BigTextStyle().bigText(a.body))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        // One slot per kind: a newer alert of the same kind replaces the older one.
        nm.notify(100 + a.kind.ordinal, n)
    }
}
