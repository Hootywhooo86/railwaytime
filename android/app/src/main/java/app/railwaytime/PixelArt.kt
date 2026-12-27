package app.railwaytime

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import app.railwaytime.core.Palette
import app.railwaytime.core.Themes
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max

/** Colour maths for pixel shading. */
object Shade {
    fun mix(a: Int, b: Int, t: Float): Int {
        fun ch(s: Int) = (((a shr s) and 0xFF) * (1 - t) + ((b shr s) and 0xFF) * t).toInt()
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }
    fun dark(c: Int, t: Float = 0.42f) = mix(c, 0xFF000000.toInt(), t)
    fun light(c: Int, t: Float = 0.38f) = mix(c, 0xFFFFFFFF.toInt(), t)

    /** Text on top of [fill]: whichever of near-black and white reads better. */
    fun on(fill: Int) = if (Palette.luminance(fill) > 0.42) 0xFF0B0B16.toInt() else 0xFFFFFFFF.toInt()

    /** Panel outline: the 128bit family's "line" colour, worked out from the palette. */
    fun line(p: Palette) = mix(p.panel, p.ink, if (p.isLight) 0.28f else 0.16f)
}

/**
 * The 128bit box: stepped pixel corners, a hard outline, a lit top edge and a shaded bottom one.
 * [raised] makes it a button that sinks when pressed.
 */
class PixelBox(
    private val fill: Int,
    private val outline: Int,
    private val unit: Float,
    private val raised: Boolean = false,
) : Drawable() {
    private val paint = Paint()
    private var pressed = false

    override fun isStateful() = raised
    override fun onStateChange(state: IntArray): Boolean {
        val now = android.R.attr.state_pressed in state
        if (now == pressed) return false
        pressed = now
        invalidateSelf()
        return true
    }

    override fun draw(canvas: Canvas) = paint(canvas, bounds)

    private fun paint(c: Canvas, b: Rect) {
        val u = unit
        val drop = if (raised) u * 1.5f else 0f
        val l = b.left.toFloat()
        val r = b.right.toFloat()
        val t = b.top + if (pressed) drop else 0f
        val bot = b.bottom - if (pressed) 0f else drop
        // Two overlapping bars = a rectangle with one-pixel steps at the corners.
        fun steps(color: Int, l: Float, t: Float, r: Float, b: Float) {
            paint.color = color
            c.drawRect(l + u, t, r - u, b, paint)
            c.drawRect(l, t + u, r, b - u, paint)
        }
        if (raised && !pressed) steps(Shade.dark(fill, 0.55f), l, t + drop, r, bot + drop)
        steps(outline, l, t, r, bot)
        steps(fill, l + u, t + u, r - u, bot - u)
        paint.color = Shade.light(fill, if (raised) 0.38f else 0.07f)
        c.drawRect(l + 2 * u, t + u, r - 2 * u, t + 2 * u, paint)
        paint.color = Shade.dark(fill, if (raised) 0.22f else 0.25f)
        c.drawRect(l + 2 * u, bot - 2 * u, r - 2 * u, bot - u, paint)
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(f: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    companion object {
        fun card(p: Palette, density: Float) = PixelBox(p.panel, Shade.line(p), 2 * density)
        fun hero(p: Palette, density: Float) = PixelBox(p.panel, p.accent, 3 * density)
        fun button(fill: Int, density: Float) = PixelBox(fill, Shade.dark(fill, 0.45f), 2 * density, raised = true)
        fun quiet(p: Palette, density: Float) =
            PixelBox(Shade.mix(p.panel, p.ink, 0.10f), Shade.line(p), 2 * density, raised = true)
    }
}

/** A sprite: rows of characters, each standing for a palette colour (see [colors]). '.' is empty. */
class Sprite(private val rows: List<String>) {
    val w = rows.maxOf { it.length }
    val h = rows.size

    fun draw(c: Canvas, x: Float, y: Float, px: Float, colors: Map<Char, Int>, paint: Paint) {
        rows.forEachIndexed { j, row ->
            var i = 0
            while (i < row.length) {
                val ch = row[i]
                var n = 1
                while (i + n < row.length && row[i + n] == ch) n++
                colors[ch]?.let {
                    paint.color = it
                    c.drawRect(x + i * px, y + j * px, x + (i + n) * px, y + (j + 1) * px, paint)
                }
                i += n
            }
        }
    }

    companion object {
        /** Sprite colours in your theme. */
        fun colors(p: Palette): Map<Char, Int> = mapOf(
            'A' to p.accent, 'a' to Shade.dark(p.accent, 0.35f), 'L' to Shade.light(p.accent),
            'B' to p.accent2, 'b' to Shade.dark(p.accent2, 0.35f), 'l' to Shade.light(p.accent2),
            'P' to p.alert, 'p' to Shade.dark(p.alert, 0.35f),
            'W' to 0xFFF4F1FF.toInt(), 'g' to 0xFF8E8BA8.toInt(), 'G' to 0xFF55536E.toInt(), 'K' to 0xFF1C1B2B.toInt(),
            'Y' to 0xFFFFE066.toInt(), 'C' to 0xFF9BE4FF.toInt(), 'c' to 0xFF4C9CC4.toInt(),
            'T' to 0xFF8A5A33.toInt(), 't' to 0xFF5E3B20.toInt(),
        )

        val REFRESH = Sprite(
            listOf(
                "..XXXXX.X", ".XX...XXX", "XX...XXXX", "X........", "X.......X", "........X", "XXXX...XX", "XXX...XX.", "X.XXXXX..",
            ),
        )

        /** Road locomotive, facing right. */
        val LOCO = Sprite(
            listOf(
                "....................GGG..........",
                "......GG....GGG.....KKKKKKK......",
                "..KKKKKKKKKKKKKKKKKKLLLLLLLK.....",
                "..KLLLLLLLLLLLLLLLLKAAAAAAAK.....",
                "..KAKAKAKAAAAAAKAKAKACCKCCAKKKK..",
                "..KAKAKAKAWWWWAKAKAKACcKCcAKLLLK.",
                "..KAKAKAKAWaaWAKAKAKAccKccAKAAAYK",
                "..KAAAAAAAWWWWAAAAAKAAAAAAAKAAAYK",
                "..KaaaaaaaaaaaaaaaaKaaaAAaaKaaaaK",
                "KKKWWWWWWWWWWWWWWWWWWWWWWWWWWWWWK",
                "KgKKKKKKKKKKKKKKKKKKKKKKKKKKKKKKK",
                "...GKKGKKGKKGGGGGGGKKGKKGKKGPPPK.",
                "...KggKggKggKGGGGGKggKggKggK.PPP.",
                "....KK.KK.KK.......KK.KK.KK......",
            ),
        )

        val BOXCAR = Sprite(
            listOf(
                "..KKKKKKKKKKKKKKKKKKKK..",
                "..KllllllllllllllllllK..",
                "..KBbBbBbKBBBBKbBbBbBK..",
                "..KBbBbBbKBWWBKbBbBbBK..",
                "..KBbBbBbKBWWBKbBbBbBK..",
                "..KBbBbBbKBBBBKbBbBbBK..",
                "..KBbBbBbKBBBBKbBbBbBK..",
                "..KbbbbbbKbbbbKbbbbbbK..",
                "KKKKKKKKKKKKKKKKKKKKKKKK",
                "K..GKKGKKG....GKKGKKG..K",
                "...KggKggK....KggKggK...",
                "....KK.KK......KK.KK....",
            ),
        )

        val HOPPER = Sprite(
            listOf(
                "..KKKKKKKKKKKKKKKKKKKK..",
                "..KWWWWWWWWWWWWWWWWWWK..",
                "..KgWgWgWgWgWgWgWgWgWK..",
                "..KgWgWgWgWgWgWgWgWgWK..",
                "..KgWgWgWPPPPPPgWgWgWK..",
                "..KgWgWgWgWgWgWgWgWgWK..",
                "...KgWgWgWgWgWgWgWgWK...",
                "....KGGGKKGGGGKKGGGK....",
                "KKKKKKKKKKKKKKKKKKKKKKKK",
                "K..GKKGKKG....GKKGKKG..K",
                "...KggKggK....KggKggK...",
                "....KK.KK......KK.KK....",
            ),
        )

        val TANK = Sprite(
            listOf(
                "..........KKKK..........",
                "...KKKKKKKKggKKKKKKKK...",
                "..KgGGGGGGGGGGGGGGGGGK..",
                "..KgGGGGGGGGGGGGGGGGGK..",
                "..KGGGGGGGGGGGGGGGGGGK..",
                "..KAAAAAAAAAAAAAAAAAAK..",
                "..KGGGGGGGGGGGGGGGGGGK..",
                "...KKKKKKKKKKKKKKKKKK...",
                "KKKKKKKKKKKKKKKKKKKKKKKK",
                "K..GKKGKKG....GKKGKKG..K",
                "...KggKggK....KggKggK...",
                "....KK.KK......KK.KK....",
            ),
        )

        val TREE = Sprite(listOf("...D...", "..DDD..", "..DDD..", ".DDDDD.", "..DDD..", ".DDDDD.", "DDDDDDD", "...t...", "...t..."))
    }
}

/**
 * The prairie line: mountains, spruces and a freight train rolling by, in your colours. Night or
 * day follows the clock. Drawn in whole "pixels", a few frames a second, only while on screen.
 */
class PixelSceneView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    var palette: Palette = Themes.DEFAULT
        set(v) {
            if (field != v) { field = v; backdrop = null; invalidate() }
        }

    /** Hour of day (0–23) at home. */
    var hour: Int = 22
        set(v) {
            if (field != v) { field = v; backdrop = null; invalidate() }
        }

    private val paint = Paint()
    private var backdrop: Bitmap? = null
    private val moving get() = android.animation.ValueAnimator.areAnimatorsEnabled()

    private val px get() = 2f * resources.displayMetrics.density

    override fun onDraw(canvas: Canvas) {
        val px = px
        val cols = ceil(width / px).toInt()
        val rows = ceil(height / px).toInt()
        if (cols <= 0 || rows <= 0) return
        val back = backdrop?.takeIf { it.width == cols && it.height == rows } ?: paintBackdrop(cols, rows).also { backdrop = it }
        paint.isFilterBitmap = false
        canvas.drawBitmap(back, null, Rect(0, 0, ceil(cols * px).toInt(), ceil(rows * px).toInt()), paint)

        val step = if (moving) SystemClock.uptimeMillis() / FRAME_MS else 0L
        val colors = Sprite.colors(palette)
        val rail = rows - 5
        // The consist, right to left behind the engine; loops across the screen.
        val cars = listOf(Sprite.LOCO, Sprite.LOCO, Sprite.HOPPER, Sprite.BOXCAR, Sprite.TANK, Sprite.HOPPER, Sprite.BOXCAR)
        val length = cars.sumOf { it.w }
        val lap = cols + length + 30
        val nose = if (moving) ((step + cols * 2 / 3) % lap).toInt() else cols - 8
        var right = nose
        cars.forEach { s ->
            val x = right - s.w
            if (right > 0 && x < cols) s.draw(canvas, x * px, (rail - s.h) * px, px, colors, paint)
            right = x
        }
        // Headlight beam, dithered.
        if (night) for (i in 0 until 16) for (j in -(i / 4)..(i / 4)) if ((i + j) % 2 == 0) {
            paint.color = Themer.withAlpha(0xFFE066, 150 - i * 8)
            val x = (nose + i) * px
            val y = (rail - 7 + j) * px
            canvas.drawRect(x, y, x + px, y + px, paint)
        }
        // Exhaust puffs.
        for (k in 0 until 4) {
            val age = ((step + k * 5) % 20).toInt()
            paint.color = Themer.withAlpha(0xB8B5D0, (130 - age * 6).coerceAtLeast(0))
            val s = 1 + age / 7
            val x = (nose - 20 - age) * px
            val y = (rail - 16 - age / 3) * px
            canvas.drawRect(x, y, x + s * px, y + s * px, paint)
        }
        if (moving && isShown) postInvalidateDelayed(FRAME_MS)
    }

    private val night get() = hour < 7 || hour >= 19

    private fun paintBackdrop(cols: Int, rows: Int): Bitmap {
        val bmp = Bitmap.createBitmap(cols, rows, Bitmap.Config.ARGB_8888)
        val p = palette
        val rnd = java.util.Random(128)
        val rail = rows - 5
        val top = if (night) Shade.mix(p.bg, 0xFF05051A.toInt(), 0.5f) else 0xFF3B7FC4.toInt()
        val low = if (night) Shade.mix(0xFF1A1A3E.toInt(), p.accent, 0.22f) else 0xFFBFE6F5.toInt()
        // Sky: six bands with a checkered edge between them.
        val bands = 6
        for (y in 0 until rail) for (x in 0 until cols) {
            val f = y.toFloat() / rail * (bands - 1)
            val base = floor(f).toInt()
            val frac = f - base
            val up = when {
                frac > 0.75f -> true
                frac > 0.5f -> (x + y) % 2 == 0
                frac > 0.3f -> x % 2 == 0 && y % 2 == 0
                else -> false
            }
            bmp.setPixel(x, y, Shade.mix(top, low, (base + if (up) 1 else 0).toFloat() / (bands - 1)))
        }
        fun dot(x: Int, y: Int, c: Int) { if (x in 0 until cols && y in 0 until rows) bmp.setPixel(x, y, c) }
        if (night) repeat(cols / 3) {
            val x = rnd.nextInt(cols)
            val y = rnd.nextInt(max(1, rail * 2 / 3))
            dot(x, y, if (rnd.nextInt(4) == 0) 0xFFFFFFFF.toInt() else 0xFF8E8BC8.toInt())
        }
        // Moon or sun.
        val mx = cols - 20
        val my = 9
        for (y in -5..5) for (x in -5..5) {
            val d = x * x + y * y
            if (d > 27) continue
            if (night && (x - 3) * (x - 3) + (y + 2) * (y + 2) < 20) continue
            dot(mx + x, my + y, if (night) 0xFFFFF3C4.toInt() else if (d > 18) 0xFFFFC94A.toInt() else 0xFFFFE98A.toInt())
        }
        // Two ridges of mountains; the far one has snow.
        val skyLow = Shade.mix(top, low, 0.8f)
        fun ridge(base: Int, amp: Int, period: Int, color: Int, snow: Int?, phase: Int) {
            for (x in 0 until cols) {
                val a = Math.abs(Math.floorMod(x + phase, period) - period / 2).toFloat() / (period / 2)
                val b = Math.abs(Math.floorMod(x * 2 + phase * 3, period + 14) - (period + 14) / 2).toFloat() / ((period + 14) / 2)
                val h = ((a * 0.7f + b * 0.3f) * amp).toInt()
                for (y in (rail - base - h) until rail) {
                    val depth = y - (rail - base - h)
                    dot(x, y, if (snow != null && h > amp * 0.5f && depth < (h - amp * 0.5f) * 0.6f + (x % 3)) snow else color)
                }
            }
        }
        val far = if (night) Shade.mix(0xFF2E2E5C.toInt(), p.accent2, 0.10f) else 0xFF7FA3C2.toInt()
        val near = if (night) 0xFF10101F.toInt() else 0xFF4E7F5C.toInt()
        ridge(5, 26, 58, far, Shade.mix(far, 0xFFFFFFFF.toInt(), 0.6f), 11)
        ridge(3, 5, 64, near, null, 30)
        val c = Canvas(bmp)
        val green = mapOf('D' to if (night) 0xFF0C1C1B.toInt() else 0xFF2D5E3E.toInt(), 't' to 0xFF2A1C12.toInt())
        var x = 3
        while (x < cols) {
            Sprite.TREE.draw(c, x.toFloat(), (rail - 9 - rnd.nextInt(3)).toFloat(), 1f, green, paint)
            x += 9 + rnd.nextInt(26)
        }
        // Ballast, ties and rail.
        for (i in 0 until cols) {
            dot(i, rail, 0xFFB9B7CC.toInt())
            dot(i, rail + 1, 0xFF55536E.toInt())
            for (y in rail + 2 until rows) {
                val tie = i % 6 < 3 && y < rail + 4
                dot(i, y, if (tie) 0xFF6B4A2A.toInt() else if ((i * 7 + y * 3) % 5 == 0) 0xFF4A4860.toInt() else 0xFF33314A.toInt())
            }
        }
        return bmp
    }

    private companion object {
        const val FRAME_MS = 70L
    }
}

/**
 * Text as a picture. Home-screen widgets can't load an app's own fonts, so the widget's words are
 * drawn here in the pixel fonts and shown as images.
 */
class PixelText(context: Context) {
    private val dm = context.resources.displayMetrics

    /** Text follows the phone's font-size setting, up to a third bigger so the widget still fits. */
    private val sp = dm.density * context.resources.configuration.fontScale.coerceIn(0.8f, 1.3f)

    val scale get() = sp / dm.density
    val head: Typeface = context.resources.getFont(R.font.press_start_2p)
    val body: Typeface = context.resources.getFont(R.font.vt323)

    fun draw(text: String, face: Typeface, size: Float, color: Int, shadow: Int? = null): Bitmap {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = face
            textSize = size * sp
            this.color = color
        }
        val fm = paint.fontMetrics
        val off = if (shadow != null) max(1f, size * sp / 10) else 0f
        val w = ceil(paint.measureText(text) + off).toInt().coerceAtLeast(1)
        val h = ceil(fm.descent - fm.ascent + off).toInt().coerceAtLeast(1)
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            density = dm.densityDpi
            val c = Canvas(this)
            if (shadow != null) {
                paint.color = shadow
                c.drawText(text, off, off - fm.ascent, paint)
                paint.color = color
            }
            c.drawText(text, 0f, -fm.ascent, paint)
        }
    }

    /** The refresh arrows, the same height as text of [size]. */
    fun refreshIcon(size: Float, color: Int): Bitmap {
        val px = size * sp / Sprite.REFRESH.h
        val side = ceil(size * sp).toInt()
        return Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).apply {
            density = dm.densityDpi
            Sprite.REFRESH.draw(Canvas(this), 0f, 0f, px, mapOf('X' to color), Paint())
        }
    }

    /** A little raised button around a label. */
    fun button(label: Bitmap, fill: Int): Bitmap {
        val d = dm.density
        val w = label.width + (18 * d).toInt()
        val h = label.height + (14 * d).toInt()
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            density = dm.densityDpi
            val c = Canvas(this)
            PixelBox.button(fill, d).apply { setBounds(0, 0, w, h) }.draw(c)
            c.drawBitmap(label, (w - label.width) / 2f, (h - 3 * d - label.height) / 2f + d / 2, null)
        }
    }
}

/** Tick box (or a diamond for one-of-several choices) in pixels. */
class PixelCheck(private val p: Palette, private val density: Float, private val round: Boolean) : Drawable() {
    private val paint = Paint()
    private val u = 2 * density
    override fun getIntrinsicWidth() = (15 * u).toInt()
    override fun getIntrinsicHeight() = (12 * u).toInt()
    override fun isStateful() = true
    override fun onStateChange(state: IntArray): Boolean { invalidateSelf(); return true }

    override fun draw(canvas: Canvas) {
        val on = android.R.attr.state_checked in state
        val rows = if (round) DIAMOND else TICK
        val x0 = bounds.left + 2 * u
        val y0 = bounds.exactCenterY() - rows.size * u / 2
        rows.forEachIndexed { j, row ->
            row.forEachIndexed { i, ch ->
                val c = when (ch) {
                    '#' -> if (on) p.accent2 else p.muted
                    'v' -> if (on) Shade.on(p.accent2) else p.panel
                    '-' -> if (on) p.accent2 else p.panel
                    else -> null
                }
                if (c != null) {
                    paint.color = c
                    canvas.drawRect(x0 + i * u, y0 + j * u, x0 + (i + 1) * u, y0 + (j + 1) * u, paint)
                }
            }
        }
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(f: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    private companion object {
        val TICK = listOf(
            ".#########.", "#---------#", "#--------v#", "#-------vv#", "#v-----vv-#", "#vv---vv--#", "#-vv-vv---#", "#--vvv----#", "#---v-----#", "#---------#", ".#########.",
        )
        val DIAMOND = listOf(
            "....###....", "..##---##..", ".#-------#.", ".#--vvv--#.", "#--vvvvv--#", "#--vvvvv--#", "#--vvvvv--#", ".#--vvv--#.", ".#-------#.", "..##---##..", "....###....",
        )
    }
}
