package app.railwaytime

import android.app.Activity
import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView
import app.railwaytime.core.DayTime
import app.railwaytime.core.RailClock
import java.time.Instant

/** A board alert filling the screen, shown over the lock screen (the "big screen" notification). */
class AlertActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        setContentView(R.layout.activity_alert)
        Themer.apply(this)
        show(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        show(intent)
    }

    private fun show(i: Intent) {
        val id = i.getIntExtra(EXTRA_ID, 0)
        val settings = Store(this).settings
        findViewById<PixelSceneView>(R.id.alert_scene).hour = Instant.now().atZone(settings.homeZone).hour
        findViewById<TextView>(R.id.alert_clock).text = "RAILTIME " + DayTime.clock(RailClock.railNow(settings, Instant.now()))
        findViewById<TextView>(R.id.alert_title).text = i.getStringExtra(EXTRA_TITLE).orEmpty()
        findViewById<TextView>(R.id.alert_body).text = i.getStringExtra(EXTRA_BODY).orEmpty()
        val signIn = i.getStringExtra(EXTRA_SIGN_IN)?.let(BoardAlerts.SignIn::valueOf)
        val p = Themer.current(this)
        findViewById<TextView>(R.id.alert_heading).text = if (signIn != null) "CN SIGN-IN" else "BOARD ALERT"
        findViewById<TextView>(R.id.alert_title).setTextColor(if (signIn != null) p.alert else p.accent)
        fun done() {
            getSystemService(NotificationManager::class.java).cancel(id)
            finish()
        }
        findViewById<Button>(R.id.alert_nap).apply {
            visibility = if (i.getBooleanExtra(EXTRA_NAP, false)) View.VISIBLE else View.GONE
            setOnClickListener { startActivity(Intent(this@AlertActivity, NapActivity::class.java)); done() }
        }
        findViewById<Button>(R.id.alert_open).apply {
            text = if (signIn != null) "SIGN IN NOW" else "OPEN BOARD"
            tag = if (signIn != null) "alert" else "accent2"
            Themer.box(this, p)
            setOnClickListener {
                unlocked {
                    startActivity(signIn?.let { IvrmActivity.fromAlert(this@AlertActivity, it) } ?: Intent(this@AlertActivity, MainActivity::class.java))
                    done()
                }
            }
        }
        findViewById<Button>(R.id.alert_dismiss).apply {
            text = if (signIn != null) "LATER" else "GOT IT"
            setOnClickListener { done() }
        }
    }

    /** Asks for your unlock first when the phone is locked, then goes straight on. */
    private fun unlocked(go: () -> Unit) {
        val km = getSystemService(KeyguardManager::class.java)
        if (Build.VERSION.SDK_INT < 26 || !km.isKeyguardLocked) return go()
        km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() = go()
        })
    }

    companion object {
        const val EXTRA_SIGN_IN = "sign_in"
        const val EXTRA_ID = "id"
        const val EXTRA_TITLE = "title"
        const val EXTRA_BODY = "body"
        const val EXTRA_NAP = "nap"
    }
}
