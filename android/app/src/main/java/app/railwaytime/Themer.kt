package app.railwaytime

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.RadioButton
import android.widget.TextView
import app.railwaytime.core.Palette
import app.railwaytime.core.Themes

/**
 * Applies your colours. Layouts are drawn in the 128bit default palette; this swaps each of
 * those colours for its counterpart in your palette (remembering the original, so changing
 * theme again works), and draws every button, panel and tick box in 128bit pixel style.
 */
object Themer {
    fun current(context: Context): Palette {
        val s = Store(context)
        return Themes.resolve(s.themeId, s.themeAccent, s.themeAccent2)
    }

    fun apply(activity: Activity) {
        val p = current(activity)
        activity.window.statusBarColor = p.bg
        activity.window.navigationBarColor = p.bg
        activity.window.decorView.setBackgroundColor(p.bg)
        val root = activity.findViewById<ViewGroup>(android.R.id.content)
        recolor(root, map(p), p)
    }

    private fun map(p: Palette): Map<Int, Int> {
        val d = Themes.DEFAULT
        return mapOf(
            d.bg to p.bg, d.panel to p.panel, d.ink to p.ink, d.muted to p.muted,
            d.accent to p.accent, d.accent2 to p.accent2, d.alert to p.alert,
        )
    }

    private fun recolor(v: View, m: Map<Int, Int>, p: Palette) {
        if (v is TextView) {
            val orig = (v.getTag(R.id.theme_orig_text) as? Int) ?: v.currentTextColor.also { v.setTag(R.id.theme_orig_text, it) }
            m[orig]?.let(v::setTextColor)
        }
        (v.background as? ColorDrawable)?.let { bg ->
            val orig = (v.getTag(R.id.theme_orig_bg) as? Int) ?: bg.color.also { v.setTag(R.id.theme_orig_bg, it) }
            m[orig]?.let(v::setBackgroundColor)
        }
        box(v, p)
        if (v is PixelClockView) v.palette = p
        if (v is PixelSceneView) v.palette = p
        if (v is PicassoView) v.palette = p
        if (v is ViewGroup) for (i in 0 until v.childCount) recolor(v.getChildAt(i), m, p)
    }

    /**
     * Pixel boxes by tag: "accent", "accent2" and "alert" are coloured buttons, "card" and
     * "accent_stroke" are panels. Any other plain button is a quiet one.
     */
    fun box(v: View, p: Palette) {
        val d = v.resources.displayMetrics.density
        fun button(fill: Int) {
            v.background = PixelBox.button(fill, d)
            (v as? TextView)?.setTextColor(Shade.on(fill))
        }
        when {
            v is CompoundButton -> v.buttonDrawable = PixelCheck(p, d, round = v is RadioButton)
            v.tag == "accent" -> button(p.accent)
            v.tag == "accent2" -> button(p.accent2)
            v.tag == "alert" -> button(p.alert)
            v.tag == "card" -> v.background = PixelBox.card(p, d)
            v.tag == "accent_stroke" -> v.background = PixelBox.hero(p, d)
            v is EditText -> v.background = PixelBox.card(p, d)
            v is Button -> {
                v.background = PixelBox.quiet(p, d)
                v.setTextColor(p.ink)
            }
        }
    }

    /** The widget's card: a pixel-stepped frame in your accent over a faint field of stars. */
    fun widgetBackground(p: Palette, widthPx: Int, heightPx: Int, density: Float): Bitmap {
        val w = widthPx.coerceAtLeast(1)
        val h = heightPx.coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint()
        val u = 3 * density
        fun steps(color: Int, inset: Float) {
            paint.color = color
            val l = inset
            val r = w - inset
            val b = h - inset
            canvas.drawRect(l + 2 * u, l, r - 2 * u, b, paint)
            canvas.drawRect(l + u, l + u, r - u, b - u, paint)
            canvas.drawRect(l, l + 2 * u, r, b - 2 * u, paint)
        }
        steps(p.accent, 0f)
        steps(Shade.dark(p.accent, 0.5f), u * 0.66f)
        steps(p.bg, u)
        paint.color = withAlpha(p.accent2, 0x2E)
        val rnd = java.util.Random(128)
        repeat((w * h / (density * density) / 1400).toInt()) {
            val x = (u * 3 + rnd.nextFloat() * (w - u * 6)).let { it - it % (2 * density) }
            val y = (u * 3 + rnd.nextFloat() * (h - u * 6)).let { it - it % (2 * density) }
            canvas.drawRect(x, y, x + 2 * density, y + 2 * density, paint)
        }
        return bmp
    }

    /** A row of square dots, the widget's divider. */
    fun dots(p: Palette, widthPx: Int, density: Float): Bitmap {
        val u = 2 * density
        val bmp = Bitmap.createBitmap(widthPx.coerceAtLeast(1), u.toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val paint = Paint().apply { color = Shade.line(p) }
        var x = 0f
        while (x < widthPx) { c.drawRect(x, 0f, x + 2 * u, u, paint); x += 3 * u }
        return bmp
    }

    /** A small freight train standing on its track, across the widget. */
    fun trainStrip(p: Palette, widthPx: Int, density: Float): Bitmap {
        val u = density
        val rows = Sprite.LOCO.h + 3
        val bmp = Bitmap.createBitmap(widthPx.coerceAtLeast(1), (rows * u).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val paint = Paint()
        val rail = Sprite.LOCO.h * u
        paint.color = 0xFF8E8BA8.toInt()
        c.drawRect(0f, rail, widthPx.toFloat(), rail + u, paint)
        paint.color = 0xFF6B4A2A.toInt()
        var t = 0f
        while (t < widthPx) { c.drawRect(t, rail + u, t + 4 * u, rail + 3 * u, paint); t += 8 * u }
        var x = widthPx - Sprite.LOCO.w * u
        listOf(Sprite.LOCO, Sprite.HOPPER, Sprite.BOXCAR, Sprite.TANK, Sprite.HOPPER, Sprite.BOXCAR).forEachIndexed { i, s ->
            if (i > 0) x -= s.w * u
            if (x > -s.w * u) s.draw(c, x, (Sprite.LOCO.h - s.h) * u, u, Sprite.colors(p), paint)
        }
        return bmp
    }

    /** [c] at [alpha] (0–255). */
    fun withAlpha(c: Int, alpha: Int) = (c and 0x00FFFFFF) or (alpha shl 24)
}
