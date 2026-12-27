package app.railwaytime

import android.app.Activity
import android.content.ClipboardManager
import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Button
import android.widget.TextClock
import android.widget.TextView
import android.widget.Toast
import app.railwaytime.core.DayTime
import app.railwaytime.core.RailClock
import java.time.Instant

class MainActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            render()
            handler.postDelayed(this, if (Store(this@MainActivity).refreshing) 2_000 else 15_000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        // Board alerts are on by default; they need notification permission on Android 13+.
        if (Build.VERSION.SDK_INT >= 33 && Store(this).boardAlerts &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 7)
        else if (Store(this).bigAlerts && !FullScreen.allowed(this) && !Store(this).askedBigScreen) {
            Store(this).askedBigScreen = true
            android.app.AlertDialog.Builder(this)
                .setTitle("Full-screen alerts")
                .setMessage("To have alerts fill the screen even while you're using the phone, allow \"Display over other apps\" for When Do I Work. You can do it later in Settings → ALERTS.")
                .setPositiveButton("Allow") { _, _ ->
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                }
                .setNegativeButton("Not now", null)
                .show()
        }
        findViewById<Button>(R.id.btn_duty).setOnClickListener { Duty.toggle(this); render() }
        findViewById<TextView>(R.id.away).setOnClickListener { pickTieUp() }
        findViewById<Button>(R.id.btn_signin).setOnClickListener {
            // CN refusing the in-app browser? Go the quick way instead of a slow, failing sign-in.
            if (Store(this).status == Store.Status.BLOCKED) {
                android.app.AlertDialog.Builder(this)
                    .setTitle("CN is blocking the in-app browser")
                    .setMessage("IVRM refused this app's browser last time (403). Updating from Chrome with the ${ChromeShortcut.NAME} shortcut is quicker.")
                    .setPositiveButton("Update from Chrome") { _, _ -> updateFromChrome() }
                    .setNeutralButton("Try in-app anyway") { _, _ -> startActivity(Intent(this, IvrmActivity::class.java)) }
                    .setNegativeButton("Cancel", null)
                    .show()
            } else {
                startActivity(Intent(this, IvrmActivity::class.java))
            }
        }
        findViewById<Button>(R.id.btn_settings).setOnClickListener { startActivity(Intent(this, SettingsActivity::class.java)) }
        findViewById<Button>(R.id.btn_share).setOnClickListener { shareDebug() }
        findViewById<Button>(R.id.btn_ask_ai).setOnClickListener { askAi() }
        findViewById<Button>(R.id.btn_chrome_update).setOnClickListener { updateFromChrome() }
        findViewById<Button>(R.id.btn_nap).setOnClickListener { startActivity(Intent(this, NapActivity::class.java)) }
        findViewById<Button>(R.id.btn_refresh).setOnClickListener {
            Store(this).refreshing = true
            RefreshScheduler.refreshNow(this, manual = true)
            render()
        }
        findViewById<Button>(R.id.btn_battery).setOnClickListener {
            @SuppressLint("BatteryLife")
            val ask = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
            runCatching { startActivity(ask) }.onFailure { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
        }
        findViewById<Button>(R.id.btn_screenshot).setOnClickListener {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), PICK_IMAGE)
        }
        findViewById<Button>(R.id.btn_paste).setOnClickListener {
            val clip = getSystemService(ClipboardManager::class.java).primaryClip
            val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()
            Importer.toast(this, text != null && Importer.importText(this, text, "paste"))
            render()
        }
        RefreshScheduler.ensure(this)
    }

    override fun onResume() {
        super.onResume()
        Themer.apply(this)
        handler.post(tick)
    }

    override fun onPause() {
        handler.removeCallbacks(tick)
        super.onPause()
    }

    /** Tie-up time, in railtime like the board: the most recent time with that clock reading. */
    private fun pickTieUp() {
        val store = Store(this)
        val settings = store.settings
        val now = RailClock.boardNow(settings, Instant.now())
        val current = store.tieUpAt.takeIf { it > 0 }?.let { RailClock.boardNow(settings, Instant.ofEpochMilli(it)) } ?: now
        android.app.TimePickerDialog(this, { _, h, min ->
            val t = app.railwaytime.core.AwayLimits.lastAt(now, h, min)
            store.tieUpAt = RailClock.boardToInstant(settings, t).toEpochMilli()
            Widget.updateAll(this)
            render()
        }, current.hour, current.minute, true).apply { setTitle("Tied up at (railtime)") }.show()
    }

    private fun render() {
        val store = Store(this)
        val settings = store.settings
        val instant = Instant.now()
        findViewById<TextClock>(R.id.rail_clock).timeZone = RailClock.railZoneId(settings, instant)
        findViewById<TextClock>(R.id.local_clock).timeZone = settings.homeZone.id
        val offset = RailClock.offsetMinutes(settings, instant)
        findViewById<TextView>(R.id.rail_offset).text =
            if (offset == 0) "Railtime = local time" else "Railtime = local ${if (offset > 0) "+" else ""}${offset} min"

        // Battery optimisation can hold the automatic refresh back for hours.
        findViewById<Button>(R.id.btn_battery).visibility =
            if (getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)) View.GONE else View.VISIBLE

        findViewById<Button>(R.id.btn_nap).text = store.napAt.takeIf { it > System.currentTimeMillis() }?.let {
            "NAP STOP  ⏰ " + DayTime.clock(app.railwaytime.core.NapTime.railtimeOf(settings, Instant.ofEpochMilli(it)))
        } ?: "NAP STOP  💤🚂"

        val onDuty = store.onDuty
        findViewById<Button>(R.id.btn_duty).text = if (onDuty) "ON DUTY — tap when off duty" else "OFF DUTY — tap when on duty"
        findViewById<Button>(R.id.btn_duty).setBackgroundResource(if (onDuty) R.drawable.duty_on else R.drawable.duty_off)
        findViewById<View>(R.id.board_section).visibility = if (onDuty) View.GONE else View.VISIBLE
        findViewById<View>(R.id.on_duty_note).visibility = if (onDuty) View.VISIBLE else View.GONE
        if (onDuty) return

        val s = Summary.build(this)
        findViewById<TextView>(R.id.status).text =
            if (store.status == Store.Status.ERROR || store.status == Store.Status.BLOCKED) {
                "${s.updated}\nWhy: ${store.statusDetail.orEmpty()}"
            } else s.updated
        findViewById<TextView>(R.id.summary).text = if (!s.hasBoard) "No board yet" else listOf(
            "Position ${s.position} · ${s.ahead} ahead (${s.aheadSub})" + (s.location?.let { " · $it" } ?: ""),
            "${s.beforeYou} likely called before you",
            "Your rest: ${s.rest} (${s.restSub})" + (s.status?.let { " · $it" } ?: ""),
            "Next off rest: ${s.next} (${s.nextSub})",
        ).joinToString("\n")
        findViewById<TextView>(R.id.train).text = trainTable(s)
        findViewById<TextView>(R.id.away).apply {
            visibility = if (s.awayLong != null) View.VISIBLE else View.GONE
            text = s.awayLong.orEmpty() + if (s.awayShort != null) "\n(tap to change tie-up time)" else ""
        }

        val p = s.prediction
        val snapshot = store.snapshot()
        findViewById<TextView>(R.id.order).text = p?.assignments?.joinToString("\n\n") { a ->
            "%-11s → %s\n  %s %s · Call %s".format(
                a.train.label,
                if (a.isMe) "YOU" else a.who ?: "behind you",
                a.train.statusWord,
                DayTime.format(a.train.planned),
                DayTime.clock(a.orderAt),
            )
        }?.ifEmpty { "No upcoming trains in the pool lineup" } ?: "—"
        findViewById<TextView>(R.id.board).text = snapshot?.board?.joinToString("\n") { e ->
            val status = if (e.spare) "spare" else e.offStatus
            val back = listOfNotNull(
                e.restUntil?.let { "rest ${DayTime.format(it)}" },
                e.returnAt?.let { "back ${DayTime.format(it)}" },
            ).joinToString(" · ")
            "%02d  %-5s %-6s %s".format(e.pos, e.init, status, back).trimEnd()
        }?.ifEmpty { "No board rows found" } ?: "—"
        findViewById<TextView>(R.id.cats).text = snapshot?.cats?.let { c ->
            listOfNotNull(
                c.name, c.terminal?.let { "Terminal $it" }, c.status, c.assignment,
                c.location?.let { "Location $it" },
            ).joinToString("\n")
        } ?: "Sign in to IVRM to load your board."
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (requestCode != PICK_IMAGE || resultCode != RESULT_OK || uri == null) return
        Importer.importImage(this, uri) { ok ->
            Importer.toast(this, ok)
            render()
        }
    }

    /**
     * The likely train and its neighbours as one lined-up table:
     *   U76151   Plan 15:01   Call 13:01
     * ▶ E21751   Plan 15:30   Call 13:30
     *            today · in 4h20
     */
    private fun trainTable(s: Summary): CharSequence {
        val p = s.prediction ?: return s.train
        val mine = p.myTrain ?: return "${s.train}\n${s.trainSub}"
        val palette = Themer.current(this)
        val lead = Store(this).settings.callLeadMin.toLong()
        val out = android.text.SpannableStringBuilder()
        fun row(t: app.railwaytime.core.PoolTrain, isMine: Boolean) {
            val start = out.length
            out.append("%s %-8s %-4s %s   Call %s\n".format(
                if (isMine) "▶" else " ", t.symbol, t.statusWord,
                DayTime.clock(t.planned), DayTime.clock(t.planned.minusMinutes(lead)),
            ))
            val color = if (isMine) palette.accent else palette.muted
            out.setSpan(android.text.style.ForegroundColorSpan(color), start, out.length, 0)
            if (isMine) out.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), start, out.length, 0)
        }
        p.trainBefore?.let { row(it, false) }
        row(mine.train, true)
        val subStart = out.length
        val railNow = app.railwaytime.core.RailClock.boardNow(Store(this).settings, java.time.Instant.now())
        out.append("  %-8s %s · call %s\n".format("", DayTime.dayWord(railNow, mine.train.planned), DayTime.until(railNow, mine.orderAt)))
        out.setSpan(android.text.style.ForegroundColorSpan(palette.ink), subStart, out.length, 0)
        p.trainsAfter.forEach { row(it, false) }
        return out.trimEnd('\n')
    }

    /**
     * When CN won't let the app's browser in: open IVRM in Chrome (an approved browser) and send
     * the board back here — the text by Share, or a screenshot.
     */
    private fun updateFromChrome() {
        android.app.AlertDialog.Builder(this)
            .setTitle("Update from Chrome")
            .setMessage(
                "Quickest: on the IVRM page in Chrome, tap the address bar, type ${ChromeShortcut.NAME} and tap the " +
                    "${ChromeShortcut.NAME} bookmark. The board comes straight here (sections don't need to be open).\n\n" +
                    "No shortcut yet? Tap SET UP SHORTCUT (once).\n\n" +
                    "Or: Select all → Copy in Chrome and come back here — it's picked up by itself. " +
                    "A screenshot → Share → When Do I Work board works too.",
            )
            .setPositiveButton("Open IVRM in Chrome") { _, _ -> openIvrmInChrome() }
            .setNeutralButton("Set up shortcut") { _, _ -> setUpShortcut() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun openIvrmInChrome() {
        val uri = Uri.parse(Store(this).settings.ivrmUrl)
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, uri).setPackage("com.android.chrome")) }
            .onFailure { startActivity(Intent(Intent.ACTION_VIEW, uri)) }
    }

    /** One-time: copies the shortcut and explains how to save it as a Chrome bookmark. */
    private fun setUpShortcut() {
        getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(android.content.ClipData.newPlainText("${ChromeShortcut.NAME} shortcut", ChromeShortcut.BOOKMARKLET))
        android.app.AlertDialog.Builder(this)
            .setTitle("Set up the ${ChromeShortcut.NAME} shortcut")
            .setMessage(
                "The shortcut is copied. In Chrome:\n\n" +
                    "1. Open IVRM, tap ⋮ → the ☆ star to bookmark it.\n" +
                    "2. Tap Edit on the bookmark (or ⋮ → Bookmarks → long-press it → Edit).\n" +
                    "3. Name: ${ChromeShortcut.NAME}\n" +
                    "4. URL: clear it, then paste.\n" +
                    "5. Save.\n\n" +
                    "From then on: on the IVRM page, type ${ChromeShortcut.NAME} in the address bar and tap the bookmark.",
            )
            .setPositiveButton("Open IVRM in Chrome") { _, _ -> openIvrmInChrome() }
            .setNegativeButton("Done", null)
            .show()
    }

    /** Copied the IVRM page in Chrome? Pick it up when you come back, once per copy. */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) return
        val text = runCatching {
            getSystemService(ClipboardManager::class.java).primaryClip
                ?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()
        }.getOrNull() ?: return
        val store = Store(this)
        val hash = text.hashCode()
        if (hash == store.lastClipHash || !app.railwaytime.core.BoardParser.looksLikeBoard(text)) return
        store.lastClipHash = hash
        if (Importer.importText(this, text, "clipboard")) {
            Toast.makeText(this, "Board picked up from what you copied ✓", Toast.LENGTH_SHORT).show()
            render()
        }
    }

    /** Sign-in steps and the last page text, to send over if something doesn't work. No passwords or cookies. */
    /**
     * Hands the board to an AI chat app of your choosing (Share → Claude, ChatGPT…), with the rules
     * and this app's estimate. Only when you tap it; co-workers' initials are left out.
     */
    private fun askAi() {
        val store = Store(this)
        val settings = store.settings
        val snapshot = store.snapshot()?.takeIf { it.isUsable }
        if (snapshot == null) {
            android.widget.Toast.makeText(this, "No board yet: refresh or update from Chrome first", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        val now = RailClock.boardNow(settings, Instant.now())
        val lead = settings.callLeadMin.toLong()
        val p = app.railwaytime.core.Predictor.predict(snapshot, now, lead)
        val away = Summary.build(this).awayLong?.lines()?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()
        val text = app.railwaytime.core.AiBrief.build(snapshot, p, now, lead, away)
        android.app.AlertDialog.Builder(this)
            .setTitle("Ask AI about my board")
            .setMessage("This shares your board (positions, statuses, times and the pool lineup, without co-workers' initials) with the app you pick next. Check that sharing CN board info with an AI service is OK with CN's rules.")
            .setPositiveButton("Share") { _, _ ->
                startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Ask which AI?"))
            }
            .setNeutralButton("Copy") { _, _ ->
                getSystemService(android.content.ClipboardManager::class.java)
                    .setPrimaryClip(android.content.ClipData.newPlainText("Board for AI", text))
                store.lastClipHash = text.hashCode() // don't re-import our own copy
                android.widget.Toast.makeText(this, "Copied: paste it into your AI chat", android.widget.Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun shareDebug() {
        val store = Store(this)
        val text = buildString {
            appendLine("When Do I Work ${packageManager.getPackageInfo(packageName, 0).versionName} · Android ${android.os.Build.VERSION.RELEASE}")
            appendLine("Board page: ${CnWeb.safeUrl(store.boardUrl)} · status ${store.status} ${store.statusDetail.orEmpty()}")
            appendLine()
            appendLine("--- log ---")
            store.log.forEach { appendLine(it) }
            appendLine()
            appendLine("--- last page text ---")
            append(store.pageText ?: "(none)")
        }
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Share debug info"))
    }

    private companion object {
        const val PICK_IMAGE = 1
    }
}
