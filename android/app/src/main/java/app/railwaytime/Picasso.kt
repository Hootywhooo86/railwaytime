package app.railwaytime

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.util.AttributeSet
import android.view.View
import app.railwaytime.core.Outlook
import app.railwaytime.core.Palette
import app.railwaytime.core.Prediction
import app.railwaytime.core.Themes
import java.time.Duration
import java.time.LocalDateTime

/** Your board as a cubist portrait. Everything in it means something; see MainActivity.explainPicasso. */
data class Picasso(val shards: List<Shard>, val grade: Outlook.Grade, val eyesOpen: Int, val seed: Int) {
    enum class Shard { FREE, HOLDING, SPARE }

    companion object {
        fun of(p: Prediction, o: Outlook, now: LocalDateTime): Picasso {
            val min = o.likely?.let { Duration.between(now, it).toMinutes() } ?: Long.MAX_VALUE
            return Picasso(
                shards = p.ahead.map { if (it.spare) Shard.SPARE else if (it.available) Shard.FREE else Shard.HOLDING },
                grade = o.grade,
                eyesOpen = if (min < 120) 2 else if (min < 360) 1 else 0,
                seed = (p.myTrain?.train?.label ?: "none").hashCode() * 31 + p.ahead.size,
            )
        }

        const val W = 96
        const val H = 64
    }

    fun paint(p: Palette): Bitmap {
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val rnd = java.util.Random(seed.toLong())
        val black = 0xFF14121F.toInt()
        val cream = 0xFFF6E7C8.toInt()
        fun dot(x: Int, y: Int, c: Int) { if (x in 0 until W && y in 0 until H) bmp.setPixel(x, y, c) }
        fun line(x0: Int, y0: Int, x1: Int, y1: Int, c: Int, thick: Int = 1) {
            val n = maxOf(Math.abs(x1 - x0), Math.abs(y1 - y0), 1)
            for (i in 0..n) for (k in 0 until thick) dot(x0 + (x1 - x0) * i / n, y0 + (y1 - y0) * i / n + k, c)
        }

        // Background: a broken pane. One bright piece per person ahead, plus a few quiet ones.
        val quiet = 7
        val colors = shards.map {
            when (it) {
                Shard.FREE -> p.accent2
                Shard.SPARE -> p.alert
                Shard.HOLDING -> Shade.mix(p.muted, p.panel, 0.25f)
            }
        } + List(quiet) { Shade.mix(p.panel, p.accent, 0.10f + 0.05f * it) }
        // Spread the pieces around the canvas, shuffled, so they don't bunch up behind the face.
        val spots = colors.indices.map { i ->
            val a = i * 2.399963 + rnd.nextDouble() * 0.5
            val r = Math.sqrt((i + 0.8) / colors.size)
            intArrayOf((W / 2 + Math.cos(a) * r * W * 0.52).toInt(), (H / 2 + Math.sin(a) * r * H * 0.52).toInt())
        }.reversed() // the people ahead get the outer places, where they show
        fun piece(x: Int, y: Int): Int {
            var best = 0
            var d = Int.MAX_VALUE
            spots.forEachIndexed { i, s ->
                val e = (s[0] - x) * (s[0] - x) + (s[1] - y) * (s[1] - y)
                if (e < d) { d = e; best = i }
            }
            return best
        }
        val map = Array(H) { y -> IntArray(W) { x -> piece(x, y) } }
        for (y in 0 until H) for (x in 0 until W) {
            val me = map[y][x]
            val edge = (x + 1 < W && map[y][x + 1] != me) || (y + 1 < H && map[y + 1][x] != me)
            val base = colors[me]
            // Half of each piece is in shadow, dithered along the join.
            val s = spots[me]
            val slope = (x - s[0]) + (y - s[1]) * (if (me % 2 == 0) 1 else -1)
            dot(x, y, if (edge) black else if (slope > 2 || (slope > -1 && (x + y) % 2 == 0)) Shade.dark(base, 0.25f) else base)
        }

        // The face: two halves that drift apart as the guess gets shakier.
        val drift = when (grade) { Outlook.Grade.SOLID -> 0; Outlook.Grade.LIKELY -> 3; Outlook.Grade.SHAKY -> 8 }
        val cx = W / 2
        val cy = H / 2 + 5
        val left = p.accent
        val right = cream
        fun half(side: Int, dx: Int, dy: Int, fill: Int) {
            for (y in -23..23) for (x in 0..17) {
                val e = x * x / 272.0 + y * y / 480.0
                if (e > 1.0) continue
                val rim = (x + 1) * (x + 1) / 272.0 + y * y / 480.0 > 1.0 || x * x / 272.0 + (Math.abs(y) + 1) * (Math.abs(y) + 1) / 480.0 > 1.0
                val c = if (rim) black else if (y > 6 && x > 5 && (x + y) % 2 == 0) Shade.dark(fill, 0.2f) else fill
                dot(cx + side * x + dx, cy + y + dy, c)
            }
        }
        val ly = -drift / 2
        val ry = drift - drift / 2
        val gap = drift / 3
        half(-1, -gap, ly, left)
        half(1, gap, ry, right)
        for (y in -22..22) { dot(cx - gap, cy + y + ly, black); dot(cx + gap, cy + y + ry, black) }

        // Nose: a profile sticking out of a face seen from the front.
        for (y in 0..13) for (x in 0..(y * 8 / 13)) dot(cx + gap + x, cy - 6 + y + ry, if (x == y * 8 / 13 || y == 13) black else p.alert)
        dot(cx + gap + 3, cy + 5 + ry, black)

        // Eyes: one plain, one far too big, further out of place the shakier it is.
        fun eye(x: Int, y: Int, w: Int, h: Int, open: Boolean) {
            if (!open) {
                for (i in -w..w) { val d = h / 2 - Math.abs(i) * h / (2 * w); dot(x + i, y + d, black); dot(x + i, y + d + 1, black) }
                for (i in listOf(-w + 1, 0, w - 1)) dot(x + i, y + (h / 2 - Math.abs(i) * h / (2 * w)) + 2, black)
                return
            }
            for (j in -h..h) for (i in -w..w) {
                val e = i * i / (w * w + 0.5) + j * j / (h * h + 0.5)
                val inner = i * i / ((w - 1.0) * (w - 1.0)) + j * j / ((h - 1.0) * (h - 1.0))
                if (e <= 1.0) dot(x + i, y + j, if (inner > 1.0) black else 0xFFFFFFFF.toInt())
            }
            for (j in -1..1) for (i in -1..1) dot(x + i, y + j, black)
            dot(x - 1, y - 1, 0xFFFFFFFF.toInt())
        }
        eye(cx - 9 - gap, cy - 4 + ly, 5, 3, eyesOpen >= 1)
        eye(cx + 10 + gap, cy - 8 + ry - if (drift == 8) 3 else 0, 5, 5, eyesOpen >= 2)

        // Mouth: a smile, a straight line, or a scribble.
        val my = cy + 14
        when (grade) {
            Outlook.Grade.SOLID -> for (i in -8..8) { val y = my + 2 - i * i / 20; dot(cx + i, y, black); dot(cx + i, y + 1, p.alert); dot(cx + i, y + 2, black) }
            Outlook.Grade.LIKELY -> { line(cx - 8 - gap, my + ly, cx - gap, my + ly, black, 2); line(cx + gap, my + ry, cx + 7 + gap, my + ry, black, 2) }
            Outlook.Grade.SHAKY -> for (i in -9..9) { val y = my - 2 + Math.abs(Math.floorMod(i, 6) - 3); dot(cx + i, y, black); dot(cx + i, y + 1, black) }
        }

        // The hogger's striped cap, sliding off with the rest of him.
        val capY = cy - 24 + ly
        for (y in 0..9) for (x in -16..16) {
            val tilt = x * drift / 24
            if (y == 0 && Math.abs(x) > 12 || y == 1 && Math.abs(x) > 14) continue
            val rim = y == 0 || y == 9 || Math.abs(x) == 16
            dot(cx + x, capY + y + tilt, if (rim) black else if (Math.floorMod(x, 4) < 2) 0xFF3A5FA8.toInt() else 0xFFF4F1FF.toInt())
        }
        for (y in 0..2) for (x in 2..23) dot(cx + x, capY + 9 + y + x * drift / 24, if (y == 2 || x == 23) black else 0xFF2A4680.toInt())

        // Asleep: a couple of Zs.
        if (eyesOpen == 0) for ((zx, zy, z) in listOf(Triple(cx + 24, 13, 5), Triple(cx + 32, 4, 7))) for (k in listOf(1, 0)) {
            val c = if (k == 1) black else 0xFFFFFFFF.toInt()
            line(zx + k, zy + k, zx + z + k, zy + k, c)
            line(zx + z + k, zy + k, zx + k, zy + z + k, c)
            line(zx + k, zy + z + k, zx + z + k, zy + z + k, c)
        }
        return bmp
    }
}

/** Shows the painting in a frame, in whole pixels. */
class PicassoView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    var palette: Palette = Themes.DEFAULT
        set(v) { if (field != v) { field = v; art = null; invalidate() } }
    private var picture: Picasso? = null
    private var art: Bitmap? = null
    private val paint = Paint().apply { isFilterBitmap = false }

    fun show(p: Picasso) {
        if (p == picture) return
        picture = p
        art = null
        contentDescription = "A cubist painting of your board. The guess is ${p.grade.name.lowercase()}, " +
            listOf("both eyes shut", "one eye open", "both eyes open")[p.eyesOpen] + ". Tap to learn how to read it."
        invalidate()
    }

    override fun onMeasure(w: Int, h: Int) {
        val width = MeasureSpec.getSize(w)
        setMeasuredDimension(width, width * Picasso.H / Picasso.W)
    }

    override fun onDraw(canvas: Canvas) {
        val bmp = art ?: picture?.paint(palette)?.also { art = it } ?: return
        val f = (4 * resources.displayMetrics.density).toInt()
        paint.color = 0xFF8A5A33.toInt()
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.color = 0xFFD9A441.toInt()
        canvas.drawRect(f / 2f, f / 2f, width - f / 2f, height - f / 2f, paint)
        canvas.drawBitmap(bmp, null, Rect(f, f, width - f, height - f), paint)
    }
}
