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
import app.railwaytime.core.Outlook
import app.railwaytime.core.PoolTrain
import app.railwaytime.core.Prediction
import app.railwaytime.core.Predictor
import app.railwaytime.core.RailClock
import app.railwaytime.core.WidgetFit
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
    val outlook: Outlook? = null,
    /** "Pushed back 3 times, 2h40 so far", about your likely train. */
    val sliding: String? = null,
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
            val board = store.snapshot()
            val p = board?.let { Predictor.predict(it, now, lead) }

            val updatedAt = store.fetchedAt.takeIf { it > 0 }?.let {
                DayTime.clock(LocalDateTime.ofInstant(Instant.ofEpochMilli(it), settings.homeZone))
            }
            val stale = store.fetchedAt > 0 && System.currentTimeMillis() - store.fetchedAt > STALE_MS
            val updated = if (store.refreshing) "Refreshing…" else when (store.status) {
                Store.Status.SIGN_IN -> "IVRM visit expired · refresh"
                Store.Status.BLOCKED -> "CN refused · open app to sign in"
                Store.Status.ERROR -> (if (store.statusDetail?.startsWith("No signal") == true) "No signal" else "Couldn't refresh") + " · last ${updatedAt ?: "never"}"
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
                    p.ahead.count { it.unknown }.takeIf { it > 0 }?.let { "$it ?" },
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
                outlook = Outlook.of(board, now, lead, Trips.learned(store), store.tracks),
                sliding = mine?.let { m -> store.tracks.firstOrNull { it.label == m.train.label }?.note },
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

        val art = PixelText(context)
        // What fits at this height: first the extra train lines go, then the text gets smaller.
        val fit = WidgetFit.of(opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).takeIf { it > 0 } ?: 330, textScale(store.widgetTextStep) * art.scale)
        val k = fit.scale / art.scale
        fun pic(id: Int, text: String?, face: android.graphics.Typeface, size: Float, color: Int, shadow: Boolean = false) {
            v.setViewVisibility(id, if (text.isNullOrBlank()) View.GONE else View.VISIBLE)
            if (text.isNullOrBlank()) return
            v.setImageViewBitmap(id, art.draw(text, face, size * k, color, if (shadow) Shade.mix(color, p.bg, 0.68f) else null))
            v.setContentDescription(id, text)
        }
        fun label(id: Int, text: String) = pic(id, text, art.head, 8f, p.accent2)
        fun value(id: Int, text: String, size: Float) = pic(id, text, art.head, size, p.ink, shadow = true)
        fun sub(id: Int, text: String?, color: Int = p.muted) = pic(id, text, art.body, 15f, color)
        fun press(id: Int, picture: android.graphics.Bitmap, fill: Int, says: String) {
            v.setImageViewBitmap(id, art.button(picture, fill))
            v.setContentDescription(id, says)
        }

        v.setTextColor(R.id.rail_clock, p.accent)
        v.setTextColor(R.id.local_clock, p.ink)
        v.setTextViewTextSize(R.id.rail_clock, android.util.TypedValue.COMPLEX_UNIT_DIP, 44f * fit.scale)
        v.setTextViewTextSize(R.id.local_clock, android.util.TypedValue.COMPLEX_UNIT_DIP, 18f * fit.scale)
        val inner = ((wDp - 32) * density).toInt()
        val dots = Themer.dots(p, inner, density)
        listOf(R.id.div1, R.id.div2).forEach { v.setImageViewBitmap(it, dots) }
        v.setImageViewBitmap(R.id.div3, if (fit.strip) Themer.trainStrip(p, inner, density) else dots)

        v.setString(R.id.rail_clock, "setTimeZone", RailClock.railZoneId(settings, Instant.now()))
        v.setString(R.id.local_clock, "setTimeZone", settings.homeZone.id)
        pic(R.id.local_label, "LOCAL · " + settings.homeZone.shortName(), art.body, 14f, p.muted)
        // Nap Stop set? Show it next to the label.
        pic(R.id.rail_label, store.napAt.takeIf { it > System.currentTimeMillis() }?.let {
            "NAP TILL " + DayTime.clock(app.railwaytime.core.NapTime.railtimeOf(settings, Instant.ofEpochMilli(it)))
        } ?: "RAILTIME", art.head, 10f, p.accent2)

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

        press(R.id.refresh_button, art.refreshIcon(9f * k, p.ink), Shade.mix(p.panel, p.ink, 0.12f), "Refresh now")

        if (store.onDuty) {
            press(R.id.duty_button, art.draw("ON DUTY", art.head, 9f * k, Shade.on(p.alert)), p.alert, "On duty. Tap when off duty")
            v.setViewVisibility(R.id.board_block, View.GONE)
            v.setViewVisibility(R.id.on_duty_note, View.VISIBLE)
            v.setViewVisibility(R.id.line_updated, View.GONE)
            value(R.id.on_duty_title, "ON DUTY", 16f)
            sub(R.id.on_duty_sub, "Board paused · not refreshing")
            return v
        }

        val s = Summary.build(context)
        press(R.id.duty_button, art.draw("OFF DUTY", art.head, 9f * k, Shade.on(p.accent2)), p.accent2, "Off duty. Tap when on duty")
        v.setViewVisibility(R.id.board_block, View.VISIBLE)
        v.setViewVisibility(R.id.on_duty_note, View.GONE)
        label(R.id.lbl_pos, "POS")
        label(R.id.lbl_ahead, "AHEAD")
        label(R.id.lbl_before, "BEFORE YOU")
        label(R.id.lbl_rest, "YOUR REST")
        label(R.id.lbl_next, "NEXT OFF REST")
        label(R.id.lbl_train, if (s.prediction?.myTrain?.sure == true) "YOUR TRAIN" else "LIKELY TRAIN" + (s.outlook?.takeIf { s.prediction?.myTrain != null && it.grade != Outlook.Grade.LIKELY }?.let { " · ${it.grade}" } ?: ""))
        value(R.id.v_position, s.position, 20f)
        sub(R.id.sub_pos, "on board")
        value(R.id.v_ahead, s.ahead, 20f)
        sub(R.id.v_ahead_sub, s.aheadSub)
        value(R.id.v_before, s.beforeYou, 20f)
        sub(R.id.sub_before, "called first")
        value(R.id.v_rest, s.rest, 14f)
        sub(R.id.v_rest_sub, s.restSub)
        value(R.id.v_next, s.next.replace(" · ", " "), 14f)
        sub(R.id.v_next_sub, s.nextSub)
        pic(R.id.v_location, shortTag(s.location), art.head, 9f, if (s.location == "WORKING") p.accent else p.accent2)
        sub(R.id.v_train_prev, s.trainBefore.takeIf { fit.before })
        pic(R.id.v_train, s.train.replace(" · ", " "), art.head, 13f, if (s.prediction?.myTrain != null) p.accent else p.ink, shadow = true)
        sub(R.id.v_train_sub, s.trainSub, p.ink)
        sub(R.id.v_train_next1, s.trainsAfter.getOrNull(0).takeIf { fit.after >= 1 })
        sub(R.id.v_train_next2, s.trainsAfter.getOrNull(1).takeIf { fit.after >= 2 })
        // Away: the 14 h / 18 h call-by time goes on the bottom line, before "Updated".
        val updated = s.updated.replace("⟳", "").trim()
        pic(
            R.id.line_updated,
            s.awayShort?.let { "$it  ·  " + updated.replace(Regex(" · next [0-9:]+"), "") } ?: updated,
            art.body, 14f, if (s.needsAttention) p.alert else p.muted,
        )
        return v
    }

    /** Each step is about 10% (−1 = one size smaller), set in Settings → Widget. */
    fun textScale(step: Int): Float = Math.pow(1.1, step.toDouble()).toFloat()

    private fun ZoneId.shortName(): String =
        java.time.format.DateTimeFormatter.ofPattern("zzz").format(java.time.ZonedDateTime.now(this))
}
