package app.railwaytime

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import app.railwaytime.core.DayTime
import app.railwaytime.core.PoolTrain
import app.railwaytime.core.Prediction
import app.railwaytime.core.Predictor
import app.railwaytime.core.RailClock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** What the widget and the top of the app show, already formatted. */
/** Widget tag: one short word. "ALTERNATE AWAY" → "AA", "EXCUSED ABSENCE" → "EXCUSED". */
fun shortTag(tag: String?): String? {
    val t = tag?.trim()?.uppercase()?.takeIf { it.isNotEmpty() } ?: return null
    val words = t.split(Regex("\\s+"))
    return when {
        t.length <= 8 || words.size == 1 -> t
        words[0] == "ALTERNATE" -> words.joinToString("") { it.take(1) }
        else -> words[0]
    }
}

data class Summary(
    val hasBoard: Boolean,
    val position: String = "—",
    val ahead: String = "—",
    val aheadSub: String = "",
    val beforeYou: String = "—",
    val rest: String = "—",
    val restSub: String = "",
    val next: String = "—",
    val nextSub: String = "",
    val train: String = "No board yet",
    val trainSub: String = "Tap to sign in to IVRM",
    /** CATS status when it isn't plain AVAILABLE, e.g. "EXCUSED ABSENCE". */
    val status: String? = null,
    /** CATS assignment location ("HOME", "AWAY"), "WORKING", or a special status like EXCUSED ABSENCE. */
    val location: String? = null,
    /** Small lines around the likely train: one before, two after. */
    val trainBefore: String? = null,
    val trainsAfter: List<String> = emptyList(),
    /** Away from home: "18h 04:30" (and/or 14h), for the widget's bottom line. */
    val awayShort: String? = null,
    /** Away from home: tie-up and each call-by time, for the app. */
    val awayLong: String? = null,
    val updated: String,
    val needsAttention: Boolean,
    val prediction: Prediction? = null,
) {
    companion object {
        private const val STALE_MS = 60 * 60_000L

        /** "SK79151 · Plan 02:00 · Call 00:00" */
        private fun neighbour(t: PoolTrain, callLead: Long): String =
            "${t.symbol} · ${t.statusWord} ${DayTime.clock(t.planned)} · Call ${DayTime.clock(t.planned.minusMinutes(callLead))}"

        fun build(context: Context): Summary {
            val store = Store(context)
            val settings = store.settings
            val instant = Instant.now()
            val now = RailClock.boardNow(settings, instant)
            val lead = settings.callLeadMin.toLong()
            val p = store.snapshot()?.let { Predictor.predict(it, now, lead) }

            val updatedAt = store.fetchedAt.takeIf { it > 0 }?.let {
                DayTime.clock(LocalDateTime.ofInstant(Instant.ofEpochMilli(it), settings.homeZone))
            }
            val stale = store.fetchedAt > 0 && System.currentTimeMillis() - store.fetchedAt > STALE_MS
            val updated = if (store.refreshing) "Refreshing…" else when (store.status) {
                Store.Status.SIGN_IN -> "IVRM visit expired · tap ⟳"
                Store.Status.BLOCKED -> "CN blocking app access · update via Chrome"
                Store.Status.ERROR -> "Couldn't refresh · last ${updatedAt ?: "never"}"
                else -> if (updatedAt == null) "Not loaded yet" else "Updated $updatedAt" + if (stale) " · old" else ""
            } + if (store.refreshing) "" else {
                val next = store.nextRefreshAt.takeIf { it > System.currentTimeMillis() }?.let {
                    " · next " + DayTime.clock(LocalDateTime.ofInstant(Instant.ofEpochMilli(it), settings.homeZone))
                }.orEmpty()
                "$next  ⟳"
            }
            val attention = store.status in listOf(Store.Status.SIGN_IN, Store.Status.ERROR, Store.Status.BLOCKED) ||
                updatedAt == null || stale
            if (p == null) return Summary(hasBoard = false, updated = updated, needsAttention = attention)

            val cats = store.snapshot()?.cats
            val away = cats?.let { !Duty.isWorking(it) && app.railwaytime.core.AwayLimits.isAway(it.location) } == true
            val tieUp = store.tieUpAt.takeIf { it > 0 }?.let { RailClock.boardNow(settings, Instant.ofEpochMilli(it)) }
            val limits = if (away) app.railwaytime.core.AwayLimits.limits(tieUp, now, store.awayBranch, store.awayMainline) else emptyList()
            val awayShort = limits.takeIf { it.isNotEmpty() }?.joinToString(" · ") { app.railwaytime.core.AwayLimits.short(it, now) }
            val awayLong = if (!away) null else if (limits.isEmpty()) {
                if (store.awayBranch || store.awayMainline) "Away · tie-up time not set — tap to set it" else null
            } else {
                "Tied up ${DayTime.clock(tieUp!!)} ${DayTime.dayWord(now, tieUp)} — be called by:\n" +
                    limits.joinToString("\n") { "  " + app.railwaytime.core.AwayLimits.long(it, now) }
            }

            fun whenSub(t: LocalDateTime) = "${DayTime.dayWord(now, t)} · ${DayTime.until(now, t)}"
            val rest = p.myRestUntil?.takeIf { it.isAfter(now) }
            val next = p.nextBack
            val mine = p.myTrain
            return Summary(
                hasBoard = true,
                position = p.myPosition?.let { "%02d".format(it) } ?: "?",
                ahead = p.ahead.size.toString(),
                aheadSub = listOfNotNull(
                    "${p.availableAhead} A0",
                    p.heldAhead.takeIf { it > 0 }?.let { "$it HT" },
                    p.spareAhead.takeIf { it > 0 }?.let { "$it spare" },
                ).joinToString(" · "),
                beforeYou = if (mine != null) p.goBeforeYou.toString() else "${p.goBeforeYou}+",
                rest = rest?.let { DayTime.clock(it) } ?: "Rested",
                restSub = rest?.let { whenSub(it) } ?: "ready to go",
                status = store.snapshot()?.cats?.specialStatus,
                next = p.nextBackAt?.let { "${next!!.init} · ${DayTime.clock(it)}" } ?: "—",
                nextSub = p.nextBackAt?.let { whenSub(it) } ?: "nobody ahead resting",
                location = store.snapshot()?.cats?.let { c ->
                    when {
                        Duty.isWorking(c) -> "WORKING"
                        c.specialStatus != null -> c.specialStatus!!.uppercase()
                        else -> c.location?.uppercase()
                    }
                },
                awayShort = awayShort,
                awayLong = awayLong,
                train = mine?.let { "${it.train.symbol} · ${it.train.statusWord} ${DayTime.clock(it.train.planned)}" } ?: "Past the lineup",
                trainSub = mine?.let {
                    "${DayTime.dayWord(now, it.train.planned)} · Call ${DayTime.clock(it.orderAt)} · ${DayTime.until(now, it.orderAt)}"
                } ?: "${p.trainsBeyondLineup} more train(s) needed to reach you",
                trainBefore = p.trainBefore?.let { neighbour(it, lead) },
                trainsAfter = p.trainsAfter.map { neighbour(it, lead) },
                updated = updated,
                needsAttention = attention,
                prediction = p,
            )
        }
    }
}

class RailWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        Widget.updateAll(context)
        RefreshScheduler.ensure(context)
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, newOptions: android.os.Bundle) {
        Widget.update(context, manager, id)
    }

    override fun onEnabled(context: Context) {
        RefreshScheduler.refreshNow(context)
        RefreshScheduler.scheduleNext(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Widget.ACTION_TOGGLE_DUTY -> Duty.toggle(context)
            Widget.ACTION_REFRESH -> {
                Store(context).refreshing = true
                Widget.updateAll(context)
                RefreshScheduler.refreshNow(context, manual = true)
            }
            else -> super.onReceive(context, intent)
        }
    }
}

object Widget {
    const val ACTION_TOGGLE_DUTY = "app.railwaytime.TOGGLE_DUTY"
    const val ACTION_REFRESH = "app.railwaytime.REFRESH_NOW"

    fun updateAll(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(ComponentName(context, RailWidget::class.java))
        ids.forEach { update(context, manager, it) }
    }

    /** One widget: rendered per widget so its background card matches its size. */
    fun update(context: Context, manager: AppWidgetManager, id: Int) {
        manager.updateAppWidget(id, render(context, manager, id))
    }

    private fun render(context: Context, manager: AppWidgetManager, widgetId: Int): RemoteViews {
        val store = Store(context)
        val settings = store.settings
        val p = Themer.current(context)
        val v = RemoteViews(context.packageName, R.layout.widget)

        // Background card in your colours, at this widget's size (portrait: min width × max height).
        val opts = manager.getAppWidgetOptions(widgetId)
        val density = context.resources.displayMetrics.density
        val wDp = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).takeIf { it > 0 } ?: 250
        val hDp = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).takeIf { it > 0 } ?: 180
        v.setImageViewBitmap(R.id.widget_bg, Themer.widgetBackground(p, (wDp * density).toInt(), (hDp * density).toInt(), density))

        applyTextSize(v, store.widgetTextStep)

        // Text colours.
        listOf(R.id.rail_label, R.id.lbl_pos, R.id.lbl_ahead, R.id.lbl_before, R.id.lbl_rest, R.id.lbl_next, R.id.lbl_train)
            .forEach { v.setTextColor(it, p.accent2) }
        listOf(R.id.local_clock, R.id.v_position, R.id.v_ahead, R.id.v_before, R.id.v_rest, R.id.v_next, R.id.duty_button, R.id.refresh_button)
            .forEach { v.setTextColor(it, p.ink) }
        listOf(R.id.local_label, R.id.on_duty_note, R.id.sub_pos, R.id.sub_before, R.id.v_ahead_sub, R.id.v_rest_sub, R.id.v_next_sub, R.id.v_train_sub)
            .forEach { v.setTextColor(it, p.muted) }
        listOf(R.id.v_train_prev, R.id.v_train_next1, R.id.v_train_next2).forEach { v.setTextColor(it, Themer.withAlpha(p.ink, 0xB3)) }
        v.setTextColor(R.id.rail_clock, p.accent)
        listOf(R.id.div1, R.id.div2, R.id.div3).forEach { v.setInt(it, "setBackgroundColor", Themer.withAlpha(p.ink, 0x26)) }

        v.setString(R.id.rail_clock, "setTimeZone", RailClock.railZoneId(settings, Instant.now()))
        v.setString(R.id.local_clock, "setTimeZone", settings.homeZone.id)
        v.setTextViewText(R.id.local_label, "LOCAL · " + settings.homeZone.shortName())
        // Nap Stop set? Show it next to the label.
        v.setTextViewText(R.id.rail_label, store.napAt.takeIf { it > System.currentTimeMillis() }?.let {
            "RAILTIME  ⏰ " + DayTime.clock(app.railwaytime.core.NapTime.railtimeOf(settings, Instant.ofEpochMilli(it)))
        } ?: "RAILTIME")

        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        v.setOnClickPendingIntent(R.id.widget_root, open)
        val toggle = PendingIntent.getBroadcast(
            context, 1, Intent(context, RailWidget::class.java).setAction(ACTION_TOGGLE_DUTY),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        v.setOnClickPendingIntent(R.id.duty_button, toggle)
        // Tap ⟳ (or "Updated …") to refresh now.
        val refresh = PendingIntent.getBroadcast(
            context, 2, Intent(context, RailWidget::class.java).setAction(ACTION_REFRESH),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        v.setOnClickPendingIntent(R.id.line_updated, refresh)
        v.setOnClickPendingIntent(R.id.refresh_button, refresh)
        v.setViewVisibility(R.id.refresh_button, if (store.onDuty) View.GONE else View.VISIBLE)

        if (store.onDuty) {
            v.setTextViewText(R.id.duty_button, "ON DUTY")
            v.setInt(R.id.duty_button, "setBackgroundResource", R.drawable.duty_on)
            v.setViewVisibility(R.id.board_block, View.GONE)
            v.setViewVisibility(R.id.on_duty_note, View.VISIBLE)
            return v
        }

        val s = Summary.build(context)
        v.setTextViewText(R.id.duty_button, "OFF DUTY")
        v.setInt(R.id.duty_button, "setBackgroundResource", R.drawable.duty_off)
        v.setViewVisibility(R.id.board_block, View.VISIBLE)
        v.setViewVisibility(R.id.on_duty_note, View.GONE)
        v.setTextViewText(R.id.v_position, s.position)
        v.setTextViewText(R.id.v_ahead, s.ahead)
        v.setTextViewText(R.id.v_ahead_sub, s.aheadSub)
        v.setTextViewText(R.id.v_before, s.beforeYou)
        v.setTextViewText(R.id.v_rest, s.rest)
        v.setTextViewText(R.id.v_rest_sub, s.restSub)
        v.setTextViewText(R.id.v_next, s.next)
        v.setTextViewText(R.id.v_next_sub, s.nextSub)
        v.setTextViewText(R.id.v_train, s.train)
        v.setTextViewText(R.id.v_train_sub, s.trainSub)
        v.setTextViewText(R.id.v_location, shortTag(s.location).orEmpty())
        v.setTextColor(R.id.v_location, if (s.location == "WORKING") p.accent else p.accent2)
        fun small(id: Int, text: String?) {
            v.setTextViewText(id, text.orEmpty())
            v.setViewVisibility(id, if (text == null) View.GONE else View.VISIBLE)
        }
        small(R.id.v_train_prev, s.trainBefore)
        small(R.id.v_train_next1, s.trainsAfter.getOrNull(0))
        small(R.id.v_train_next2, s.trainsAfter.getOrNull(1))
        v.setTextColor(R.id.v_train, if (s.prediction?.myTrain != null) p.accent else p.ink)
        // Away: the 14 h / 18 h call-by time goes on the bottom line, before "Updated".
        v.setTextViewText(R.id.line_updated, s.awayShort?.let { "$it  ·  " + s.updated.replace(Regex(" · next [0-9:]+"), "") } ?: s.updated)
        v.setTextColor(R.id.line_updated, if (s.needsAttention) p.alert else p.muted)
        return v
    }

    /** Each step is about 10% (−1 = one size smaller), set in Settings → Widget. */
    fun textScale(step: Int): Float = Math.pow(1.1, step.toDouble()).toFloat()

    /** Text sizes in widget.xml / styles.xml, scaled together so the layout keeps its shape. */
    private val BASE_SP = mapOf(
        R.id.rail_label to 11f, R.id.refresh_button to 14f, R.id.duty_button to 11f,
        R.id.rail_clock to 46f, R.id.local_label to 9f, R.id.local_clock to 18f, R.id.on_duty_note to 13f,
        R.id.lbl_pos to 9f, R.id.lbl_ahead to 9f, R.id.lbl_before to 9f, R.id.lbl_rest to 9f, R.id.lbl_next to 9f, R.id.lbl_train to 9f,
        R.id.v_position to 26f, R.id.v_ahead to 26f, R.id.v_before to 26f,
        R.id.v_rest to 18f, R.id.v_next to 18f,
        R.id.sub_pos to 11f, R.id.v_ahead_sub to 11f, R.id.sub_before to 11f, R.id.v_rest_sub to 11f, R.id.v_next_sub to 11f, R.id.v_train_sub to 11f,
        R.id.v_location to 13f, R.id.v_train to 20f,
        R.id.v_train_prev to 10f, R.id.v_train_next1 to 10f, R.id.v_train_next2 to 10f,
        R.id.line_updated to 10f,
    )

    private fun applyTextSize(v: RemoteViews, step: Int) {
        val k = textScale(step)
        BASE_SP.forEach { (id, sp) -> v.setTextViewTextSize(id, android.util.TypedValue.COMPLEX_UNIT_SP, sp * k) }
    }

    private fun ZoneId.shortName(): String =
        java.time.format.DateTimeFormatter.ofPattern("zzz").format(java.time.ZonedDateTime.now(this))
}
