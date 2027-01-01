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
import app.railwaytime.core.Outlook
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
        findViewById<Button>(R.id.trip_ask).setOnClickListener { askTrip() }
        findViewById<View>(R.id.picasso).setOnClickListener { explainPicasso() }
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
        findViewById<Button>(R.id.btn_need_sign_in).setOnClickListener {
            val how = if (Store(this).status == Store.Status.BLOCKED) BoardAlerts.SignIn.FRESH else BoardAlerts.SignIn.NORMAL
            startActivity(IvrmActivity.fromAlert(this, how))
        }
        findViewById<Button>(R.id.btn_reset).setOnClickListener { resetSignIn() }
        fold(R.id.h_picasso, true, R.id.picasso)
        fold(R.id.h_board, true, R.id.board)
        fold(R.id.h_order, true, R.id.order)
        fold(R.id.h_cats, false, R.id.cats)
        fold(R.id.h_ai, true, R.id.btn_ask_ai, R.id.btn_live)
        fold(R.id.h_backup, false, R.id.backup_note, R.id.btn_chrome_update, R.id.btn_screenshot, R.id.btn_paste)
        findViewById<Button>(R.id.btn_settings).setOnClickListener { startActivity(Intent(this, SettingsActivity::class.java)) }
        findViewById<Button>(R.id.btn_share).setOnClickListener { shareDebug() }
        findViewById<Button>(R.id.btn_ask_ai).setOnClickListener { askAi() }
        findViewById<Button>(R.id.btn_live).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_LIVE, true))
        }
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
        renewVisit()
        handler.post(tick)
    }

    /**
     * The IVRM visit ended and you've opened the app: do what tapping REFRESH NOW does, once per
     * expiry. Often the CN sign-in itself is still good and that's all it takes.
     */
    private fun renewVisit() {
        val store = Store(this)
        if (store.onDuty || store.status != Store.Status.SIGN_IN || store.renewedFor == store.fetchedAt) return
        store.renewedFor = store.fetchedAt
        store.log("app opened with the visit expired: starting a fresh one")
        store.refreshing = true
        RefreshScheduler.refreshNow(this, manual = true)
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
        android.app.TimePickerDialog(this, android.R.style.Theme_DeviceDefault_Dialog, { _, h, min ->
            val t = app.railwaytime.core.AwayLimits.lastAt(now, h, min)
            store.tieUpAt = RailClock.boardToInstant(settings, t).toEpochMilli()
            LiveBoard.sync(this)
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
            "NAP STOP · " + DayTime.clock(app.railwaytime.core.NapTime.railtimeOf(settings, Instant.ofEpochMilli(it)))
        } ?: "NAP STOP"

        val onDuty = store.onDuty
        findViewById<PixelSceneView>(R.id.scene).hour = instant.atZone(settings.homeZone).hour
        findViewById<Button>(R.id.btn_duty).apply {
            text = if (onDuty) "ON DUTY\nTAP WHEN OFF" else "OFF DUTY\nTAP WHEN ON"
            val look = if (onDuty) "alert" else "accent2"
            if (tag != look) { tag = look; Themer.box(this, Themer.current(this@MainActivity)) }
        }
        findViewById<Button>(R.id.btn_live).text = if (store.liveOn) "LIVE CONNECTION: ON" else "LIVE CONNECTION"
        findViewById<View>(R.id.board_section).visibility = if (onDuty) View.GONE else View.VISIBLE
        findViewById<View>(R.id.on_duty_note).visibility = if (onDuty) View.VISIBLE else View.GONE
        if (onDuty) return

        val s = Summary.build(this)
        findViewById<TextView>(R.id.status).text =
            if (store.status == Store.Status.ERROR || store.status == Store.Status.BLOCKED) {
                "${s.updated}\nWhy: ${store.statusDetail.orEmpty()}"
            } else s.updated + (store.signedInSince.takeIf { it > 0 && store.status == Store.Status.OK }?.let {
                "\nCN sign-in good for ${app.railwaytime.core.Span.text((System.currentTimeMillis() - it) / 60_000)} so far"
            } ?: "")
        fun put(id: Int, text: CharSequence) { findViewById<TextView>(id).text = text }
        put(R.id.t_pos, s.position)
        put(R.id.t_pos_sub, s.location?.lowercase()?.replaceFirstChar { it.uppercase() } ?: "on board")
        put(R.id.t_ahead, s.ahead)
        put(R.id.t_ahead_sub, s.aheadSub)
        put(R.id.t_before, s.beforeYou)
        put(R.id.t_before_sub, "called first")
        put(R.id.t_rest, s.rest)
        put(R.id.t_rest_sub, s.restSub + (s.status?.let { "\n$it" } ?: ""))
        put(R.id.t_next, s.next.replace(" · ", " "))
        put(R.id.t_next_sub, s.nextSub)
        put(R.id.train_heading, if (s.prediction?.myTrain?.sure == true) "YOUR TRAIN" else "YOUR LIKELY TRAIN")
        put(R.id.train_name, s.prediction?.myTrain?.train?.symbol ?: s.train)
        put(R.id.train_call, s.trainSub)
        showOutlook(s)
        findViewById<View>(R.id.btn_need_sign_in).visibility =
            if (!store.refreshing && store.status in listOf(Store.Status.SIGN_IN, Store.Status.BLOCKED)) View.VISIBLE else View.GONE
        findViewById<View>(R.id.trip_ask).visibility = if (Trips.question(store) != null) View.VISIBLE else View.GONE
        findViewById<TextView>(R.id.train).apply {
            text = trainTable(s)
            visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
        }
        findViewById<TextView>(R.id.away).apply {
            visibility = if (s.awayLong != null) View.VISIBLE else View.GONE
            text = s.awayLong.orEmpty() + if (s.awayShort != null) "\n(tap to change tie-up time)" else ""
        }

        val p = s.prediction
        val snapshot = store.snapshot()
        val palette = Themer.current(this)
        put(R.id.order, p?.assignments?.takeIf { it.isNotEmpty() }?.let { list ->
            colored(list.map { a ->
                val who = if (a.isMe) "YOU" else a.who ?: "behind you"
                "%-11s %s\n  %s %s · Call %s".format(
                    a.train.label, who, a.train.statusWord, DayTime.format(a.train.planned), DayTime.clock(a.orderAt),
                ) to if (a.isMe) palette.accent else palette.ink
            })
        } ?: if (p == null) "—" else "No upcoming trains in the pool lineup")
        put(R.id.board, snapshot?.board?.takeIf { it.isNotEmpty() }?.let { list ->
            colored(list.map { e ->
                val back = listOfNotNull(
                    e.restUntil?.let { "rest ${DayTime.format(it)}" },
                    e.returnAt?.let { "back ${DayTime.format(it)}" },
                ).joinToString(" · ")
                "%02d %-4s %-5s %s".format(e.pos, e.init, if (e.spare) "spare" else e.offStatus, back).trimEnd() to when {
                    e.spare -> palette.alert
                    e.available && e.restUntil == null -> palette.ink
                    else -> palette.muted
                }
            })
        } ?: if (snapshot == null) "—" else "No board rows found")
        findViewById<TextView>(R.id.cats).text = snapshot?.cats?.let { c ->
            listOfNotNull(
                c.name, c.terminal?.let { "Terminal $it" }, c.status, c.assignment,
                c.location?.let { "Location $it" },
            ).joinToString("\n")
        } ?: "Sign in to IVRM to load your board."
    }

    /** Tap a heading to fold its section away; remembered. */
    private fun fold(heading: Int, openAtFirst: Boolean, vararg parts: Int) {
        val store = Store(this)
        val h = findViewById<TextView>(heading)
        val key = resources.getResourceEntryName(heading)
        val title = h.text.toString()
        fun show() {
            val open = store.isOpen(key, openAtFirst)
            h.text = (if (open) "- " else "+ ") + title
            h.contentDescription = "$title, " + if (open) "open. Tap to close" else "closed. Tap to open"
            parts.forEach { findViewById<View>(it).visibility = if (open) View.VISIBLE else View.GONE }
        }
        h.setOnClickListener { store.setOpen(key, !store.isOpen(key, openAtFirst)); show() }
        show()
    }

    private fun resetSignIn() {
        android.app.AlertDialog.Builder(this)
            .setTitle("Reset CN sign-in?")
            .setMessage("This wipes the app's browser and opens Microsoft's sign-in from scratch. Have your password and Authenticator ready. Your board, settings and trip history stay.")
            .setPositiveButton("Reset") { _, _ -> startActivity(IvrmActivity.fromAlert(this, BoardAlerts.SignIn.FRESH)) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** How sure it is, how early or late it could come, and how the app has done so far. */
    private fun showOutlook(s: Summary) {
        val o = s.outlook
        val now = RailClock.boardNow(Store(this).settings, Instant.now())
        val palette = Themer.current(this)
        val grade = o?.takeIf { s.prediction?.myTrain != null }?.grade
        findViewById<TextView>(R.id.grade).apply {
            visibility = if (grade != null) View.VISIBLE else View.GONE
            text = grade?.name
            setTextColor(when (grade) { Outlook.Grade.SOLID -> palette.accent2; Outlook.Grade.SHAKY -> palette.alert; else -> palette.accent })
        }
        findViewById<TextView>(R.id.grade_why).apply {
            visibility = if (o != null) View.VISIBLE else View.GONE
            text = listOfNotNull(o?.why, s.sliding?.let { "$it." }?.takeIf { o?.why?.contains(it) != true }).joinToString("\n")
        }
        val range = o != null && o.hasRange && (o.likely != null || o.earliest != null)
        findViewById<View>(R.id.range).visibility = if (range) View.VISIBLE else View.GONE
        fun put(id: Int, sub: Int, t: java.time.LocalDateTime?, more: Boolean = false) {
            findViewById<TextView>(id).text = t?.let { DayTime.clock(it) + if (more) "+" else "" } ?: "—"
            findViewById<TextView>(sub).text = t?.let { DayTime.dayWord(now, it) } ?: "past lineup"
        }
        if (range) {
            put(R.id.r_early, R.id.r_early_sub, o!!.earliest)
            put(R.id.r_likely, R.id.r_likely_sub, o.likely)
            put(R.id.r_late, R.id.r_late_sub, o.latest, more = o.openEnded)
        }
        val learned = Trips.learned(Store(this))
        val record = if (learned.trips == 0) null else
            "I've had your train right ${learned.right} of ${learned.trips} times, 6 hours ahead."
        findViewById<TextView>(R.id.range_note).apply {
            text = listOfNotNull("Call times. Early if people ahead drop off, late if trains slide or get cancelled.".takeIf { range }, record).joinToString("\n")
            visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
        }
        val show = Store(this).picasso && o != null
        findViewById<View>(R.id.picasso_block).visibility = if (show) View.VISIBLE else View.GONE
        if (show) findViewById<PicassoView>(R.id.picasso).show(Picasso.of(s.prediction!!, o!!, now))
    }

    private fun askTrip() {
        val store = Store(this)
        val trains = Trips.question(store) ?: return
        val lead = store.settings.callLeadMin.toLong()
        val rows = trains.map { "${it.label.substringBefore(' ')} · Call ${DayTime.clock(it.last.minusMinutes(lead))}" } + "Another train" + "I didn't go out"
        android.app.AlertDialog.Builder(this)
            .setTitle("Which train did you get?")
            .setItems(rows.toTypedArray()) { _, i ->
                when (i) {
                    in trains.indices -> Trips.answer(store, trains[i])
                    trains.size -> Trips.answer(store, null)
                    else -> store.askTripAt = null
                }
                render()
            }
            .setNegativeButton("Later", null)
            .show()
    }

    private fun explainPicasso() {
        android.app.AlertDialog.Builder(this)
            .setTitle("How to read it")
            .setMessage(
                "It's your board, painted fresh every time it changes.\n\n" +
                    "THE FACE: straight and smiling = your train is solid. The more it falls apart, the shakier the guess.\n\n" +
                    "THE EYES: both shut = over 6 hours to your call, go to sleep. One open = 2 to 6 hours. Both wide open = under 2 hours.\n\n" +
                    "THE BRIGHT SHARDS: everyone ahead of you. The button colour (REFRESH NOW) = available, grey = holding a turn, the alert colour (ON DUTY) = spare turn.",
            )
            .setPositiveButton("Got it", null)
            .setNegativeButton("Hide it") { _, _ -> Store(this).picasso = false; render() }
            .show()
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

    /** One line (or two) per entry, each in its own colour. */
    private fun colored(rows: List<Pair<String, Int>>): CharSequence {
        val out = android.text.SpannableStringBuilder()
        rows.forEachIndexed { i, (text, color) ->
            if (i > 0) out.append("\n")
            val start = out.length
            out.append(text)
            out.setSpan(android.text.style.ForegroundColorSpan(color), start, out.length, 0)
        }
        return out
    }

    /**
     * The likely train and its neighbours as one lined-up table (crews aren't always called in order):
     *   U76151   Plan 15:01  Call 13:01
     * > E21751   Plan 15:30  Call 13:30
     */
    private fun trainTable(s: Summary): CharSequence {
        val p = s.prediction ?: return ""
        val mine = p.myTrain ?: return ""
        val palette = Themer.current(this)
        val lead = Store(this).settings.callLeadMin.toLong()
        fun row(t: app.railwaytime.core.PoolTrain, isMine: Boolean) = "%s %-8s %-4s %s  Call %s".format(
            if (isMine) ">" else " ", t.symbol, t.statusWord,
            DayTime.clock(t.planned), DayTime.clock(t.planned.minusMinutes(lead)),
        ) to if (isMine) palette.accent else palette.muted
        return colored(listOfNotNull(p.trainBefore?.let { row(it, false) }, row(mine.train, true)) + p.trainsAfter.map { row(it, false) })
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

    /** Sign-in steps and the last page text, to send over if something doesn't work. No passwords or cookies. */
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
