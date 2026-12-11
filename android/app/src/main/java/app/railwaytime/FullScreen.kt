package app.railwaytime

import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.WindowManager

/**
 * Opens a board alert over whatever is on screen. Android only lets an app do that from the
 * background when you've allowed "Display over other apps", and on Android 15+ only while the
 * app has something showing over other apps, so a 1-pixel invisible view is put up for a moment.
 */
object FullScreen {
    fun allowed(context: Context) = Settings.canDrawOverlays(context)

    fun open(context: Context, intent: Intent) {
        if (!allowed(context)) return
        val app = context.applicationContext
        Handler(Looper.getMainLooper()).post {
            val wm = app.getSystemService(WindowManager::class.java)
            val dot = View(app).apply { setBackgroundColor(0x01000000) } // 1 px, all but see-through
            val added = runCatching {
                wm.addView(
                    dot,
                    WindowManager.LayoutParams(
                        1, 1,
                        if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                        else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                        PixelFormat.TRANSLUCENT,
                    ),
                )
            }.isSuccess
            // Start once the dot is on screen: Android 15+ checks for a visible overlay at that moment.
            Handler(Looper.getMainLooper()).postDelayed({
                runCatching { app.startActivity(intent) }
                    .onFailure { Store(app).log("alert screen not opened: ${it.message}") }
            }, if (added) 300 else 0)
            if (added) Handler(Looper.getMainLooper()).postDelayed({ runCatching { wm.removeView(dot) } }, 2_000)
        }
    }
}
