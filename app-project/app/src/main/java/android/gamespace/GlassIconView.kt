package android.gamespace

import android.content.Context
import android.graphics.Canvas
import android.graphics.CornerPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View

/** Anything with an on / off look, so the panel can treat both icon sets the same way. */
interface Toggleable {
    var active: Boolean
}

/**
 * The Liquid Glass icon set of the panel. Drawn like SF Symbols: one even, round-capped stroke,
 * and a filled variant while the tool is on ([active]). [tint] is the glyph colour (the panel sets
 * it to white on a coloured tile and to the text colour on a resting tile).
 *
 * Kinds 0..16 are the Quick Tools icons (same numbers as [ToolIconView], so both sets are drop-in
 * replacements for each other); 20 = info, 21 = close, 25 / 26 = bare info / cross for the Liquid Glass header orbs.
 */
class GlassIconView(ctx: Context, private val kind: Int, theme: PanelTheme) : View(ctx), Toggleable {

    override var active: Boolean = false
        set(v) {
            field = v
            invalidate()
        }

    var tint: Int = theme.text
        set(v) {
            field = v
            invalidate()
        }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val cut = Path()

    private fun stroke(s: Float, k: Float = 1f) {
        p.style = Paint.Style.STROKE
        p.strokeWidth = s * 0.075f * k
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
        p.color = tint
    }

    private fun fill() {
        p.style = Paint.Style.FILL
        p.color = tint
    }

    /** Four-point star (sparkle / star), [r] = distance from the centre to a tip. */
    private fun sparkle(c: Canvas, cx: Float, cy: Float, r: Float) {
        path.reset()
        path.moveTo(cx, cy - r)
        path.quadTo(cx, cy, cx + r, cy)
        path.quadTo(cx, cy, cx, cy + r)
        path.quadTo(cx, cy, cx - r, cy)
        path.quadTo(cx, cy, cx, cy - r)
        path.close()
        c.drawPath(path, p)
    }

    override fun onDraw(c: Canvas) {
        val s = minOf(width, height).toFloat()
        if (s <= 0f) return
        val x0 = (width - s) / 2f
        val y0 = (height - s) / 2f
        fun gx(v: Float) = x0 + s * v / 100f
        fun gy(v: Float) = y0 + s * v / 100f
        fun box(l: Float, t: Float, r: Float, b: Float) = RectF(gx(l), gy(t), gx(r), gy(b))
        val cx = gx(50f)
        val cy = gy(50f)
        p.pathEffect = null

        when (kind) {
            0 -> { // camera.viewfinder: four corners and a lens ring
                stroke(s)
                val a = 20f
                val l = 14f
                val r = 86f
                val t = 14f
                val b = 86f
                path.reset()
                path.moveTo(gx(l), gy(t + a)); path.lineTo(gx(l), gy(t)); path.lineTo(gx(l + a), gy(t))
                path.moveTo(gx(r - a), gy(t)); path.lineTo(gx(r), gy(t)); path.lineTo(gx(r), gy(t + a))
                path.moveTo(gx(r), gy(b - a)); path.lineTo(gx(r), gy(b)); path.lineTo(gx(r - a), gy(b))
                path.moveTo(gx(l + a), gy(b)); path.lineTo(gx(l), gy(b)); path.lineTo(gx(l), gy(b - a))
                c.drawPath(path, p)
                c.drawCircle(cx, cy, s * 0.14f, p)
            }
            1 -> { // record.circle: ring + dot (rounded stop square while recording)
                stroke(s)
                c.drawCircle(cx, cy, s * 0.38f, p)
                fill()
                if (active) c.drawRoundRect(box(35f, 35f, 65f, 65f), s * 0.07f, s * 0.07f, p)
                else c.drawCircle(cx, cy, s * 0.19f, p)
            }
            2 -> { // memorychip + sparkle (clean)
                stroke(s)
                c.drawRoundRect(box(14f, 34f, 64f, 84f), s * 0.1f, s * 0.1f, p)
                for (x in floatArrayOf(27f, 39f, 51f)) {
                    c.drawLine(gx(x), gy(34f), gx(x), gy(24f), p)
                    c.drawLine(gx(x), gy(84f), gx(x), gy(94f), p)
                }
                c.drawLine(gx(14f), gy(50f), gx(5f), gy(50f), p)
                c.drawLine(gx(14f), gy(68f), gx(5f), gy(68f), p)
                fill()
                c.drawRoundRect(box(27f, 47f, 51f, 71f), s * 0.04f, s * 0.04f, p)
                sparkle(c, gx(77f), gy(24f), s * 0.15f)
            }
            3 -> { // wifi + cellularbars (Dual Internet)
                stroke(s)
                for (r in floatArrayOf(14f, 26f, 38f)) {
                    c.drawArc(RectF(gx(34f - r), gy(78f - r), gx(34f + r), gy(78f + r)), 225f, 90f, false, p)
                }
                fill()
                c.drawCircle(gx(34f), gy(78f), s * 0.05f, p)
                stroke(s, 1.7f)
                if (!active) p.alpha = 150
                val heights = floatArrayOf(16f, 30f, 44f)
                for (i in 0..2) {
                    val bx = 64f + i * 11f
                    c.drawLine(gx(bx), gy(88f), gx(bx), gy(88f - heights[i]), p)
                }
            }
            4 -> { // mic / mic.slash (active = muted)
                stroke(s)
                c.drawRoundRect(box(37f, 10f, 63f, 54f), s * 0.13f, s * 0.13f, p)
                c.drawArc(box(25f, 30f, 75f, 76f), 0f, 180f, false, p)
                c.drawLine(gx(50f), gy(76f), gx(50f), gy(90f), p)
                c.drawLine(gx(37f), gy(90f), gx(63f), gy(90f), p)
                if (active) {
                    stroke(s, 1.6f)
                    c.drawLine(gx(18f), gy(14f), gx(82f), gy(90f), p)
                }
            }
            5 -> { // bolt.batteryblock (filled with a cut-out bolt while on)
                p.pathEffect = CornerPathEffect(s * 0.04f)
                val bolt = Path()
                bolt.moveTo(gx(53f), gy(38f))
                bolt.lineTo(gx(38f), gy(57f))
                bolt.lineTo(gx(48f), gy(57f))
                bolt.lineTo(gx(43f), gy(72f))
                bolt.lineTo(gx(62f), gy(50f))
                bolt.lineTo(gx(52f), gy(50f))
                bolt.lineTo(gx(57f), gy(38f))
                bolt.close()
                if (active) {
                    cut.reset()
                    cut.addRoundRect(box(10f, 30f, 80f, 78f), s * 0.1f, s * 0.1f, Path.Direction.CW)
                    cut.op(bolt, Path.Op.DIFFERENCE)
                    fill()
                    c.drawPath(cut, p)
                } else {
                    stroke(s)
                    c.drawRoundRect(box(10f, 30f, 80f, 78f), s * 0.1f, s * 0.1f, p)
                    fill()
                    c.drawPath(bolt, p)
                }
                p.pathEffect = null
                fill()
                c.drawRoundRect(box(82f, 46f, 90f, 62f), s * 0.03f, s * 0.03f, p)
            }
            6 -> { // bell / bell.fill
                path.reset()
                path.moveTo(gx(24f), gy(70f))
                path.cubicTo(gx(32f), gy(64f), gx(34f), gy(56f), gx(34f), gy(44f))
                path.cubicTo(gx(34f), gy(30f), gx(41f), gy(22f), gx(50f), gy(22f))
                path.cubicTo(gx(59f), gy(22f), gx(66f), gy(30f), gx(66f), gy(44f))
                path.cubicTo(gx(66f), gy(56f), gx(68f), gy(64f), gx(76f), gy(70f))
                path.close()
                if (active) fill() else stroke(s)
                c.drawPath(path, p)
                stroke(s)
                c.drawLine(gx(50f), gy(13f), gx(50f), gy(22f), p)
                c.drawArc(box(41f, 70f, 59f, 90f), 20f, 140f, false, p)
            }
            7 -> { // scope
                stroke(s)
                c.drawCircle(cx, cy, s * 0.3f, p)
                c.drawLine(gx(50f), gy(8f), gx(50f), gy(26f), p)
                c.drawLine(gx(50f), gy(74f), gx(50f), gy(92f), p)
                c.drawLine(gx(8f), gy(50f), gx(26f), gy(50f), p)
                c.drawLine(gx(74f), gy(50f), gx(92f), gy(50f), p)
                fill()
                c.drawCircle(cx, cy, s * (if (active) 0.1f else 0.055f), p)
            }
            8 -> { // two overlapping windows
                stroke(s)
                c.drawRoundRect(box(14f, 20f, 70f, 72f), s * 0.09f, s * 0.09f, p)
                c.drawRoundRect(box(32f, 38f, 86f, 90f), s * 0.09f, s * 0.09f, p)
            }
            9 -> { // blocked heads-up banner
                stroke(s)
                c.drawRoundRect(box(10f, 26f, 90f, 68f), s * 0.1f, s * 0.1f, p)
                c.drawLine(gx(24f), gy(42f), gx(58f), gy(42f), p)
                c.drawLine(gx(24f), gy(54f), gx(44f), gy(54f), p)
                stroke(s, if (active) 1.5f else 1.1f)
                c.drawLine(gx(16f), gy(14f), gx(84f), gy(86f), p)
            }
            10 -> { // moon / moon.fill + a star
                path.reset()
                path.addCircle(gx(44f), gy(52f), s * 0.32f, Path.Direction.CW)
                cut.reset()
                cut.addCircle(gx(60f), gy(38f), s * 0.28f, Path.Direction.CW)
                path.op(cut, Path.Op.DIFFERENCE)
                if (active) fill() else stroke(s)
                c.drawPath(path, p)
                fill()
                sparkle(c, gx(78f), gy(70f), s * 0.09f)
            }
            11 -> { // gesture guard: protected edge + inward arrows
                stroke(s, if (active) 1.7f else 1f)
                c.drawLine(gx(24f), gy(14f), gx(24f), gy(86f), p)
                stroke(s)
                c.drawLine(gx(40f), gy(34f), gx(78f), gy(34f), p)
                c.drawLine(gx(78f), gy(34f), gx(68f), gy(24f), p)
                c.drawLine(gx(78f), gy(34f), gx(68f), gy(44f), p)
                c.drawLine(gx(40f), gy(66f), gx(78f), gy(66f), p)
                c.drawLine(gx(40f), gy(66f), gx(50f), gy(56f), p)
                c.drawLine(gx(40f), gy(66f), gx(50f), gy(76f), p)
            }
            12 -> { // lock.display: screen with a padlock
                stroke(s)
                c.drawRoundRect(box(10f, 16f, 90f, 72f), s * 0.1f, s * 0.1f, p)
                c.drawLine(gx(50f), gy(72f), gx(50f), gy(84f), p)
                c.drawLine(gx(34f), gy(84f), gx(66f), gy(84f), p)
                c.drawArc(box(41f, 28f, 59f, 48f), 180f, 180f, false, p)
                if (active) fill()
                c.drawRoundRect(box(37f, 40f, 63f, 60f), s * 0.05f, s * 0.05f, p)
            }
            13 -> { // speedometer
                stroke(s)
                c.drawArc(box(12f, 24f, 88f, 100f), 180f, 180f, false, p)
                c.drawLine(gx(50f), gy(62f), gx(70f), gy(40f), p)
                c.drawLine(gx(16f), gy(62f), gx(24f), gy(62f), p)
                c.drawLine(gx(76f), gy(62f), gx(84f), gy(62f), p)
                fill()
                c.drawCircle(gx(50f), gy(62f), s * (if (active) 0.09f else 0.06f), p)
            }
            14 -> { // circle.righthalf.filled
                val r = s * 0.36f
                stroke(s)
                c.drawCircle(cx, cy, r, p)
                fill()
                path.reset()
                path.moveTo(cx, cy - r)
                path.arcTo(RectF(cx - r, cy - r, cx + r, cy + r), -90f, 180f)
                path.close()
                c.drawPath(path, p)
            }
            15 -> { // simcard (filled with a cut-out chip while a SIM option is on)
                p.pathEffect = CornerPathEffect(s * 0.06f)
                path.reset()
                path.moveTo(gx(24f), gy(10f))
                path.lineTo(gx(60f), gy(10f))
                path.lineTo(gx(78f), gy(28f))
                path.lineTo(gx(78f), gy(90f))
                path.lineTo(gx(24f), gy(90f))
                path.close()
                if (active) {
                    cut.reset()
                    cut.addRoundRect(box(37f, 48f, 65f, 76f), s * 0.05f, s * 0.05f, Path.Direction.CW)
                    path.op(cut, Path.Op.DIFFERENCE)
                    fill()
                    c.drawPath(path, p)
                } else {
                    stroke(s)
                    c.drawPath(path, p)
                    p.pathEffect = null
                    c.drawRoundRect(box(37f, 48f, 65f, 76f), s * 0.05f, s * 0.05f, p)
                    c.drawLine(gx(37f), gy(62f), gx(65f), gy(62f), p)
                }
                p.pathEffect = null
            }
            17 -> { // touch sampling rate: a fingertip with waves above it
                stroke(s)
                c.drawArc(box(30f, 52f, 70f, 92f), 220f, 100f, false, p)
                c.drawArc(box(12f, 34f, 88f, 110f), 220f, 100f, false, p)
                fill()
                c.drawCircle(gx(50f), gy(72f), s * (if (active) 0.09f else 0.06f), p)
            }
            16 -> { // square.grid.2x2 (Floating Window app picker)
                stroke(s)
                c.drawRoundRect(box(12f, 12f, 44f, 44f), s * 0.08f, s * 0.08f, p)
                c.drawRoundRect(box(12f, 56f, 44f, 88f), s * 0.08f, s * 0.08f, p)
                c.drawRoundRect(box(56f, 56f, 88f, 88f), s * 0.08f, s * 0.08f, p)
                fill()
                c.drawRoundRect(box(56f, 12f, 88f, 44f), s * 0.08f, s * 0.08f, p)
            }
            20 -> { // info.circle
                stroke(s)
                c.drawCircle(cx, cy, s * 0.4f, p)
                c.drawLine(gx(50f), gy(46f), gx(50f), gy(68f), p)
                fill()
                c.drawCircle(gx(50f), gy(33f), s * 0.05f, p)
            }
            21 -> { // xmark.circle.fill
                fill()
                p.color = (tint and 0x00FFFFFF) or 0x33000000
                c.drawCircle(cx, cy, s * 0.46f, p)
                stroke(s, 1.05f)
                c.drawLine(gx(36f), gy(36f), gx(64f), gy(64f), p)
                c.drawLine(gx(64f), gy(36f), gx(36f), gy(64f), p)
            }
            22 -> { // sun.max (brightness)
                stroke(s)
                c.drawCircle(cx, cy, s * 0.15f, p)
                for (k in 0 until 8) {
                    val ang = Math.toRadians(45.0 * k)
                    val ca = Math.cos(ang).toFloat()
                    val sa = Math.sin(ang).toFloat()
                    c.drawLine(cx + ca * s * 0.27f, cy + sa * s * 0.27f, cx + ca * s * 0.4f, cy + sa * s * 0.4f, p)
                }
            }
            23 -> { // speaker.wave (volume)
                path.reset()
                path.moveTo(gx(14f), gy(40f))
                path.lineTo(gx(30f), gy(40f))
                path.lineTo(gx(48f), gy(24f))
                path.lineTo(gx(48f), gy(76f))
                path.lineTo(gx(30f), gy(60f))
                path.lineTo(gx(14f), gy(60f))
                path.close()
                fill()
                c.drawPath(path, p)
                stroke(s)
                c.drawArc(box(46f, 36f, 66f, 64f), -50f, 100f, false, p)
                c.drawArc(box(46f, 24f, 82f, 76f), -50f, 100f, false, p)
            }
            24 -> { // Ego+ app picker: three squares and a diamond
                stroke(s, 1.25f)
                c.drawRoundRect(box(12f, 12f, 42f, 42f), s * 0.06f, s * 0.06f, p)
                c.drawRoundRect(box(12f, 58f, 42f, 88f), s * 0.06f, s * 0.06f, p)
                c.drawRoundRect(box(58f, 58f, 88f, 88f), s * 0.06f, s * 0.06f, p)
                path.reset()
                path.moveTo(gx(73f), gy(8f))
                path.lineTo(gx(92f), gy(27f))
                path.lineTo(gx(73f), gy(46f))
                path.lineTo(gx(54f), gy(27f))
                path.close()
                c.drawPath(path, p)
            }
            25 -> { // bare "i" (header info button, sits on its own glass orb)
                stroke(s, 1.3f)
                c.drawLine(gx(50f), gy(44f), gx(50f), gy(72f), p)
                fill()
                c.drawCircle(gx(50f), gy(28f), s * 0.065f, p)
            }
            26 -> { // bare cross (header close button, sits on its own glass orb)
                stroke(s, 1.35f)
                c.drawLine(gx(28f), gy(28f), gx(72f), gy(72f), p)
                c.drawLine(gx(72f), gy(28f), gx(28f), gy(72f), p)
            }
            else -> { // 17+: chip
                stroke(s)
                c.drawRoundRect(box(24f, 24f, 76f, 76f), s * 0.1f, s * 0.1f, p)
            }
        }
    }
}
