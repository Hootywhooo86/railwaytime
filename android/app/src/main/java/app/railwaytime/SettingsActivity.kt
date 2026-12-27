package app.railwaytime

import android.app.Activity
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.EditText
import android.widget.RadioButton
import android.widget.Toast
import app.railwaytime.core.AppSettings
import app.railwaytime.core.Themes
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class SettingsActivity : Activity() {
    private val switchFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        val store = Store(this)
        val s = store.settings

        val zone = findViewById<EditText>(R.id.set_zone)
        val before = findViewById<EditText>(R.id.set_offset_before)
        val switchAt = findViewById<EditText>(R.id.set_switch_at)
        val after = findViewById<EditText>(R.id.set_offset_after)
        val boardRail = findViewById<RadioButton>(R.id.set_board_rail)
        val boardLocal = findViewById<RadioButton>(R.id.set_board_local)
        val lead = findViewById<EditText>(R.id.set_call_lead)
        val refresh = findViewById<EditText>(R.id.set_refresh)
        val ivrm = findViewById<EditText>(R.id.set_ivrm)
        val sharepoint = findViewById<EditText>(R.id.set_sharepoint)

        zone.setText(s.homeZoneId)
        zone.hint = "Phone: ${ZoneId.systemDefault().id} (e.g. America/Edmonton)"
        before.setText(s.offsetBeforeMin.toString())
        switchAt.setText(s.switchAt?.format(switchFormat) ?: "")
        after.setText(s.offsetAfterMin.toString())
        boardRail.isChecked = s.boardInRailtime
        boardLocal.isChecked = !s.boardInRailtime
        lead.setText(s.callLeadMin.toString())
        refresh.setText(s.refreshMin.toString())
        ivrm.setText(s.ivrmUrl)
        sharepoint.setText(s.sharepointUrl)

        findViewById<Button>(R.id.theme_reset).setOnClickListener {
            store.themeAccent = 0
            store.themeAccent2 = 0
            themeChanged()
        }
        buildColours()

        // Widget text size: applies at once, no Save needed.
        val sizeValue = findViewById<TextView>(R.id.text_size_value)
        fun showSize() {
            val step = store.widgetTextStep
            sizeValue.text = when {
                step == 0 -> "Normal"
                step < 0 -> "${-step} smaller (${Math.round(Widget.textScale(step) * 100)}%)"
                else -> "$step bigger (${Math.round(Widget.textScale(step) * 100)}%)"
            }
        }
        fun stepSize(d: Int) {
            store.widgetTextStep = store.widgetTextStep + d
            showSize()
            Widget.updateAll(this)
        }
        findViewById<Button>(R.id.text_smaller).setOnClickListener { stepSize(-1) }
        findViewById<Button>(R.id.text_bigger).setOnClickListener { stepSize(+1) }
        showSize()

        fun toggle(id: Int, get: () -> Boolean, set: (Boolean) -> Unit) =
            findViewById<android.widget.CheckBox>(id).apply {
                isChecked = get()
                setOnCheckedChangeListener { _, on -> set(on); BoardAlerts.Reminder.arm(this@SettingsActivity) }
            }
        toggle(R.id.set_train_alerts, { store.trainAlerts }) { store.trainAlerts = it }
        toggle(R.id.set_next_out_alerts, { store.nextOutAlerts }) { store.nextOutAlerts = it }
        toggle(R.id.set_rest_up_alerts, { store.restUpAlerts }) { store.restUpAlerts = it }
        toggle(R.id.set_heads_up_alerts, { store.headsUpAlerts }) { store.headsUpAlerts = it }
        toggle(R.id.set_sign_in_alerts, { store.signInAlerts }) { store.signInAlerts = it }
        toggle(R.id.set_stale_alerts, { store.staleAlerts }) { store.staleAlerts = it }
        toggle(R.id.set_picasso, { store.picasso }) { store.picasso = it }
        fun showTrips() {
            val l = Trips.learned(store)
            findViewById<TextView>(R.id.trips_note).text =
                "The app remembers train times, its own guesses and which train you got, to guess better. It stays on this phone, with no names or initials.\n\n" +
                    "So far: ${l.trips} of your trips (used from ${app.railwaytime.core.TripLog.ENOUGH_TRIPS}) and ${l.slides} trains watched (used from ${app.railwaytime.core.TripLog.ENOUGH_SLIDES})."
        }
        showTrips()
        findViewById<Button>(R.id.trips_forget).setOnClickListener {
            android.app.AlertDialog.Builder(this)
                .setTitle("Forget trip history?")
                .setMessage("The app starts learning again from nothing.")
                .setPositiveButton("Forget") { _, _ -> store.forgetTrips(); showTrips() }
                .setNegativeButton("Cancel", null)
                .show()
        }
        toggle(R.id.set_away_branch, { store.awayBranch }) { store.awayBranch = it; Widget.updateAll(this) }
        toggle(R.id.set_away_mainline, { store.awayMainline }) { store.awayMainline = it; Widget.updateAll(this) }
        findViewById<Button>(R.id.big_test).setOnClickListener {
            Toast.makeText(this, "Test alert in 10 seconds: try it with the phone locked, and again while using another app", Toast.LENGTH_LONG).show()
            BoardAlerts.sendTest(this)
        }
        toggle(R.id.set_big_alerts, { store.bigAlerts }) { on ->
            store.bigAlerts = on
            showBigStatus()
            // Android 14+ asks you to allow full-screen alerts for the app.
            if (on) askBigScreen()
        }
        findViewById<Button>(R.id.big_setup).setOnClickListener {
            if (bigScreenReady()) Toast.makeText(this, "Big screen is all set ✓", Toast.LENGTH_SHORT).show() else askBigScreen()
        }
        val headsUpMin = findViewById<EditText>(R.id.set_heads_up_min).apply { setText(store.headsUpMin.toString()) }
        val staleMin = findViewById<EditText>(R.id.set_stale_min).apply { setText(store.staleMin.toString()) }
        // Board alerts: also applies at once. Android 13+ needs notification permission.
        findViewById<android.widget.CheckBox>(R.id.set_alerts).apply {
            isChecked = store.boardAlerts
            setOnCheckedChangeListener { _, on ->
                store.boardAlerts = on
                if (on && android.os.Build.VERSION.SDK_INT >= 33 &&
                    checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
                ) requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 2)
            }
        }

        setUpLive()

        findViewById<Button>(R.id.btn_save).setOnClickListener {
            val zoneText = zone.text.toString().trim()
            if (zoneText.isNotEmpty() && runCatching { ZoneId.of(zoneText) }.isFailure) {
                zone.error = "Unknown time zone"
                return@setOnClickListener
            }
            val switchText = switchAt.text.toString().trim()
            val switch = if (switchText.isEmpty()) null else runCatching { LocalDateTime.parse(switchText, switchFormat) }.getOrNull()
            if (switchText.isNotEmpty() && switch == null) {
                switchAt.error = "Use YYYY-MM-DD HH:MM, or leave blank"
                return@setOnClickListener
            }
            val d = AppSettings()
            store.settings = AppSettings(
                homeZoneId = zoneText,
                offsetBeforeMin = before.text.toString().trim().toIntOrNull() ?: 0,
                switchAt = switch,
                offsetAfterMin = after.text.toString().trim().toIntOrNull() ?: 0,
                boardInRailtime = boardRail.isChecked,
                callLeadMin = lead.text.toString().trim().toIntOrNull() ?: d.callLeadMin,
                refreshMin = (refresh.text.toString().trim().toIntOrNull() ?: d.refreshMin).coerceAtLeast(5),
                ivrmUrl = ivrm.text.toString().trim().ifEmpty { d.ivrmUrl },
                sharepointUrl = sharepoint.text.toString().trim().ifEmpty { d.sharepointUrl },
            )
            store.headsUpMin = (headsUpMin.text.toString().trim().toIntOrNull() ?: 60).coerceIn(5, 600)
            store.staleMin = (staleMin.text.toString().trim().toIntOrNull() ?: 180).coerceIn(60, 24 * 60)
            RefreshScheduler.scheduleNext(this)
            BoardAlerts.Reminder.arm(this)
            Widget.updateAll(this)
            Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    /**
     * Big screen needs two Android switches: full-screen notifications (locked phone, Android 14+)
     * and "Display over other apps" (phone in use). Asks for whichever is still off, one at a time.
     */
    private fun bigScreenReady() = BoardAlerts.bigScreenChecks(this).all { it.second }

    override fun onResume() {
        super.onResume()
        Themer.apply(this)
        showBigStatus()
        handler.post(liveTick)
        if (Store(this).liveOn) LiveBoard.sync(this) // also brings back whether your AI has read it
    }

    override fun onPause() {
        handler.removeCallbacks(liveTick)
        super.onPause()
    }

    // ---------- live AI connection ----------

    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private val liveTick = object : Runnable {
        override fun run() {
            showLive()
            handler.postDelayed(this, 1_500)
        }
    }

    private fun showLive() {
        val store = Store(this)
        findViewById<android.widget.CheckBox>(R.id.live_toggle).isChecked = store.liveOn
        findViewById<View>(R.id.live_actions).visibility = if (store.liveOn) View.VISIBLE else View.GONE
        findViewById<TextView>(R.id.live_status).apply {
            val read = store.liveReadAt.takeIf { it > 0 }?.let {
                val t = java.time.Instant.ofEpochMilli(it)
                "Your AI last read it at ${app.railwaytime.core.DayTime.clock(app.railwaytime.core.RailClock.railNow(store.settings, t))} railtime"
            } ?: "No AI has opened the link yet"
            text = store.liveStatus.orEmpty() + if (store.liveOn) "\n$read" else ""
            visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
        }
    }

    private fun setUpLive() {
        val store = Store(this)
        // A click, not a change: the box only stays ticked once you're connected.
        findViewById<android.widget.CheckBox>(R.id.live_toggle).setOnClickListener {
            if (store.liveOn) LiveBoard.turnOff(this) else askLive()
            showLive()
        }
        findViewById<Button>(R.id.live_muse).setOnClickListener { copyLive(LiveBoard.museMessage(store), "Copied: paste it into Muse") }
        findViewById<Button>(R.id.live_send).setOnClickListener {
            LiveBoard.museMessage(store)?.let {
                startActivity(android.content.Intent.createChooser(
                    android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, it), "Pick Muse",
                ))
            }
        }
        findViewById<Button>(R.id.live_link).setOnClickListener { copyLive(LiveBoard.link(store), "Link copied") }
        findViewById<Button>(R.id.live_new).setOnClickListener {
            LiveBoard.turnOn(this)
            showLive()
            Toast.makeText(this, "New link made. Give it to your AI again", Toast.LENGTH_LONG).show()
        }
        if (intent.getBooleanExtra(EXTRA_LIVE, false)) {
            val heading = findViewById<View>(R.id.live_heading)
            heading.post { (heading.parent.parent as android.widget.ScrollView).scrollTo(0, heading.top) }
        }
    }

    private fun copyLive(text: String?, done: String) {
        if (text == null) return
        val clip = android.content.ClipData.newPlainText("Live board", text)
        // Android 13+: don't show the secret link in the clipboard preview.
        clip.description.extras = android.os.PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
        getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(clip)
        Toast.makeText(this, done, Toast.LENGTH_SHORT).show()
    }

    /** Says what will be sent, and asks for the pairing code the first time. */
    private fun askLive() {
        val store = Store(this)
        val paired = store.livePhoneKey != null
        val code = EditText(this).apply {
            hint = "XXXX-XXXX-XXXX-XXXX"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or
                android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        val pad = (20 * resources.displayMetrics.density).toInt()
        val dialog = android.app.AlertDialog.Builder(this)
            .setTitle("Go live?")
            .setMessage(
                "Your board will leave this phone: it goes to your 128bit server every time it updates, and whichever AI you give the link to can read it. " +
                    "Check that's OK with CN's rules first." + if (paired) "" else "\n\nEnter your pairing code (needed once):",
            )
            .apply { if (!paired) setView(android.widget.FrameLayout(this@SettingsActivity).apply { setPadding(pad, 0, pad, 0); addView(code) }) }
            .setPositiveButton("Go live", null)
            .setNegativeButton("Cancel", null)
            .create()
        dialog.setOnShowListener {
            val go = dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE)
            go.setOnClickListener {
                if (paired) {
                    LiveBoard.turnOn(this)
                    showLive()
                    dialog.dismiss()
                    return@setOnClickListener
                }
                go.isEnabled = false
                val entered = code.text.toString()
                Thread {
                    val problem = runCatching { LiveBoard.pair(Store(applicationContext), entered) }.exceptionOrNull()
                    runOnUiThread {
                        if (isDestroyed) return@runOnUiThread
                        go.isEnabled = true
                        if (problem == null) {
                            LiveBoard.turnOn(this)
                            showLive()
                            dialog.dismiss()
                        } else {
                            code.error = if (problem is LiveBoard.Refused) problem.message else "Couldn't connect. Check your internet and try again"
                        }
                    }
                }.start()
            }
        }
        dialog.show()
    }

    private fun showBigStatus() {
        findViewById<Button>(R.id.big_setup).text = if (bigScreenReady()) "Big screen allowed ✓" else "Fix what's missing"
        findViewById<TextView>(R.id.big_status).text =
            BoardAlerts.bigScreenChecks(this).joinToString("\n") { (name, ok) -> (if (ok) "✓ " else "✗ ") + name }
    }

    private fun askBigScreen() {
        val pkg = android.net.Uri.parse("package:$packageName")
        when {
            !Store(this).bigAlerts -> {
                Store(this).bigAlerts = true
                findViewById<android.widget.CheckBox>(R.id.set_big_alerts).isChecked = true
                showBigStatus()
            }
            android.os.Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED ->
                requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 3)
            !BoardAlerts.channelLoud(this) -> {
                Toast.makeText(this, "Turn on \"Pop on screen\" for Board alerts", Toast.LENGTH_LONG).show()
                startActivity(BoardAlerts.channelSettings(this))
            }
            android.os.Build.VERSION.SDK_INT >= 34 &&
                !getSystemService(android.app.NotificationManager::class.java).canUseFullScreenIntent() -> {
                Toast.makeText(this, "Allow full-screen notifications, then come back", Toast.LENGTH_LONG).show()
                startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, pkg))
            }
            !FullScreen.allowed(this) -> {
                Toast.makeText(this, "Allow \"Display over other apps\" so alerts fill the screen while you use the phone", Toast.LENGTH_LONG).show()
                startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkg))
            }
        }
    }


    /** Colours apply straight away: here, in the app and on the widget. */
    private fun themeChanged() {
        buildColours()
        Themer.apply(this)
        Widget.updateAll(this)
    }

    private fun buildColours() {
        val store = Store(this)
        val current = Themer.current(this)
        val dp = resources.displayMetrics.density

        val presets = findViewById<LinearLayout>(R.id.theme_presets)
        presets.removeAllViews()
        Themes.PRESETS.forEach { t ->
            val selected = t.id == (store.themeId ?: Themes.DEFAULT.id)
            presets.addView(TextView(this).apply {
                text = t.name
                setTextColor(t.accent)
                textSize = 9f
                typeface = resources.getFont(R.font.press_start_2p)
                setPadding((14 * dp).toInt(), (12 * dp).toInt(), (14 * dp).toInt(), (12 * dp).toInt())
                background = PixelBox(t.bg, if (selected) t.accent2 else Shade.line(t), (if (selected) 3 else 2) * dp)
                setTag(R.id.theme_orig_text, 0) // keep its own colours when the screen is themed
                setOnClickListener {
                    store.themeId = t.id
                    store.themeAccent = 0
                    store.themeAccent2 = 0
                    themeChanged()
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { marginEnd = (8 * dp).toInt() }
            })
        }

        fun swatches(row: Int, chosen: Int, pick: (Int) -> Unit) {
            val box = findViewById<LinearLayout>(row)
            box.removeAllViews()
            Themes.SWATCHES.forEach { c ->
                box.addView(View(this).apply {
                    background = PixelBox(c, if (c == chosen) current.ink else Shade.dark(c), (if (c == chosen) 3 else 2) * dp)
                    setTag(R.id.theme_orig_bg, 0)
                    contentDescription = "Colour #%06X".format(c and 0xFFFFFF)
                    setOnClickListener { pick(c); themeChanged() }
                    layoutParams = LinearLayout.LayoutParams((44 * dp).toInt(), (44 * dp).toInt())
                        .apply { marginEnd = (8 * dp).toInt() }
                })
            }
        }
        swatches(R.id.theme_accent, current.accent) { store.themeAccent = it }
        swatches(R.id.theme_accent2, current.accent2) { store.themeAccent2 = it }
    }

    companion object {
        /** Open at the live AI connection. */
        const val EXTRA_LIVE = "live"
    }
}
