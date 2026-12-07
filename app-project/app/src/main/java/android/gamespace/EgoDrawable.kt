package android.gamespace

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import kotlin.math.cos
import kotlin.math.sin

/**
 * One piece of the Ego+ look: a translucent grey body with cut (chamfered) corners or a rounded
 * pill, and a thin rim.
 *
 *  - [neon] (panel + dock): red neon rim with a soft glow, a faint red light under the top edge and,
 *    with [corners], purple light that bleeds out of the two lower corners.
 *  - [halo] (lit tile / chip): one soft ring in that colour around the rim.
 *  - [tick] (cards): short red tick on the top edge, like a HUD frame.
 *
 * Plain canvas calls only (no blur mask filters), so it looks the same on every Android version.
 */
class EgoDrawable(
    private val d: Float,
    private val fillTop: Int,
    private val fillBottom: Int,
    private val rimTop: Int,
    private val rimBottom: Int,
    private val cutTop: Float = 0f,
    private val cutBottom: Float = 0f,
    private val radius: Float = 0f,
    private val rimWidth: Float = d,
    private val neon: Boolean = false,
    private val corners: Boolean = false,
    private val tick: Boolean = false,
    private val halo: Int = 0
) : Drawable() {

    private val path = Path()
    private val box = RectF()
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
    }
    private val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val mask = PorterDuffXfermode(PorterDuff.Mode.DST_IN)

    private var fillShader: Shader? = null
    private var sheenShader: Shader? = null
    private var topGlow: Shader? = null
    private var rimShader: Shader? = null
    private var cornerR = 0f
    private var alphaValue = 255

    /** Room kept inside the bounds so the glow is not cut off. */
    private val inset = if (neon) 5f * d else if (halo != 0) 2.4f * d else rimWidth / 2f

    override fun onBoundsChange(b: Rect) {
        super.onBoundsChange(b)
        if (b.isEmpty) return
        val l = b.left + inset
        val t = b.top + inset
        val r = b.right - inset
        val bt = b.bottom - inset
        path.reset()
        if (radius > 0f) {
            val rr = minOf(radius, (r - l) / 2f, (bt - t) / 2f)
            path.addRoundRect(RectF(l, t, r, bt), rr, rr, Path.Direction.CW)
        } else {
            val ct = minOf(cutTop, (r - l) / 2f, (bt - t) / 2f)
            val cb = minOf(cutBottom, (r - l) / 2f, (bt - t) / 2f)
            path.moveTo(l + ct, t)
            path.lineTo(r - ct, t)
            path.lineTo(r, t + ct)
            path.lineTo(r, bt - cb)
            path.lineTo(r - cb, bt)
            path.lineTo(l + cb, bt)
            path.lineTo(l, bt - cb)
            path.lineTo(l, t + ct)
            path.close()
        }
        fillShader = LinearGradient(0f, t, 0f, bt, fillTop, fillBottom, Shader.TileMode.CLAMP)
        sheenShader = LinearGradient(
            0f, t, 0f, t + (bt - t) * 0.35f, 0x18FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP
        )
        topGlow = LinearGradient(
            0f, t, 0f, t + 26f * d,
            (rimTop and 0x00FFFFFF) or 0x30000000, rimTop and 0x00FFFFFF, Shader.TileMode.CLAMP
        )
        rimShader = if (neon) null else LinearGradient(0f, t, 0f, bt, rimTop, rimBottom, Shader.TileMode.CLAMP)
        cornerR = minOf(100f * d, (r - l) * 0.9f, (bt - t) * 0.8f)
    }

    override fun draw(c: Canvas) {
        val b = bounds
        if (b.isEmpty) return

        fillPaint.style = Paint.Style.FILL
        fillPaint.shader = fillShader
        fillPaint.alpha = alphaValue
        c.drawPath(path, fillPaint)
        fillPaint.shader = sheenShader
        c.drawPath(path, fillPaint)

        if (neon) drawNeon(c, b) else drawRim(c, b)
    }

    // ------------------------------------------------------------------ neon (panel, dock)

    private fun drawNeon(c: Canvas, b: Rect) {
        val l = b.left + inset
        val r = b.right - inset
        val t = b.top + inset
        val bt = b.bottom - inset

        // light inside the frame: red under the top edge, purple in the lower corners
        c.save()
        c.clipPath(path)
        fillPaint.shader = topGlow
        fillPaint.alpha = alphaValue
        c.drawRect(l, t, r, t + 26f * d, fillPaint)
        if (corners) {
            for (left in booleanArrayOf(true, false)) {
                val cx = if (left) l else r
                fillPaint.shader = RadialGradient(
                    cx, bt, cornerR, 0x66B43CFF, 0x00B43CFF, Shader.TileMode.CLAMP
                )
                c.drawRect(cx - cornerR, bt - cornerR, cx + cornerR, bt, fillPaint)
            }
        }
        c.restore()
        fillPaint.shader = null

        strokeNeon(c, RED)

        if (corners) {
            for (left in booleanArrayOf(true, false)) {
                val cx = if (left) l else r
                box.set(
                    if (left) b.left.toFloat() else cx - cornerR,
                    bt - cornerR,
                    if (left) cx + cornerR else b.right.toFloat(),
                    b.bottom.toFloat()
                )
                val layer = c.saveLayer(box, null)
                strokeNeon(c, PURPLE)
                maskPaint.xfermode = mask
                maskPaint.shader = RadialGradient(
                    cx, bt, cornerR,
                    intArrayOf(0xFF000000.toInt(), 0xB0000000.toInt(), 0x00000000),
                    floatArrayOf(0f, 0.5f, 1f),
                    Shader.TileMode.CLAMP
                )
                c.drawRect(box, maskPaint)
                maskPaint.xfermode = null
                maskPaint.shader = null
                c.restoreToCount(layer)
            }
        }
    }

    /** Glow (three widening, fading strokes) and the bright core line in one colour. */
    private fun strokeNeon(c: Canvas, color: Int) {
        val rgb = color and 0x00FFFFFF
        rimPaint.shader = null
        for ((w, a) in GLOW) {
            rimPaint.strokeWidth = w * d
            rimPaint.color = rgb or (scale(a) shl 24)
            c.drawPath(path, rimPaint)
        }
        rimPaint.strokeWidth = rimWidth
        rimPaint.color = (color and 0x00FFFFFF) or (scale(0xFF) shl 24)
        c.drawPath(path, rimPaint)
    }

    // ------------------------------------------------------------------ plain rim (cards, tiles, chips)

    private fun drawRim(c: Canvas, b: Rect) {
        if (halo != 0) {
            rimPaint.shader = null
            rimPaint.strokeWidth = 4.2f * d
            rimPaint.color = (halo and 0x00FFFFFF) or (scale((halo ushr 24) and 0xFF) shl 24)
            c.drawPath(path, rimPaint)
        }
        rimPaint.shader = rimShader
        rimPaint.strokeWidth = rimWidth
        rimPaint.alpha = alphaValue
        c.drawPath(path, rimPaint)
        rimPaint.shader = null

        if (tick) {
            val l = b.left + inset
            val r = b.right - inset
            val t = b.top + inset
            val bt = b.bottom - inset
            rimPaint.strokeCap = Paint.Cap.BUTT
            rimPaint.strokeWidth = 2f * d
            val x0 = l + cutTop + 5f * d
            rimPaint.color = (RED and 0x00FFFFFF) or (scale(0xFF) shl 24)
            c.drawLine(x0, t, x0 + 22f * d, t, rimPaint)
            val x1 = r - cutBottom - 5f * d
            rimPaint.color = (RED and 0x00FFFFFF) or (scale(0x66) shl 24)
            c.drawLine(x1 - 14f * d, bt, x1, bt, rimPaint)
        }
    }

    private fun scale(a: Int) = a * alphaValue / 255

    override fun setAlpha(alpha: Int) {
        alphaValue = alpha
        invalidateSelf()
    }

    override fun setColorFilter(cf: ColorFilter?) {
        fillPaint.colorFilter = cf
        rimPaint.colorFilter = cf
        invalidateSelf()
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    companion object {
        const val RED = 0xFFFF2D3F.toInt()
        const val PURPLE = 0xFFB43CFF.toInt()

        /** Neon glow layers: stroke width (dp) and alpha. */
        private val GLOW = arrayOf(8f to 0x10, 5.5f to 0x1C, 3.4f to 0x34)
    }
}

/**
 * Slider thumb of the Ego+ theme: a red hexagon with a dark outline, a thin highlight and a soft
 * red halo (flat top and bottom, points left and right, like the concept).
 */
class EgoHexDrawable(private val sizePx: Int, private val d: Float) : Drawable() {

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hex = Path()
    private var body: Shader? = null

    override fun getIntrinsicWidth() = sizePx
    override fun getIntrinsicHeight() = sizePx

    private fun hexPath(cx: Float, cy: Float, r: Float) {
        hex.reset()
        for (i in 0..5) {
            val a = Math.toRadians(60.0 * i)
            val x = cx + r * cos(a).toFloat()
            val y = cy + r * sin(a).toFloat()
            if (i == 0) hex.moveTo(x, y) else hex.lineTo(x, y)
        }
        hex.close()
    }

    private fun radius() = minOf(bounds.width(), bounds.height()) / 2f

    override fun onBoundsChange(b: Rect) {
        super.onBoundsChange(b)
        val cy = b.exactCenterY()
        val r = radius() * 0.78f
        body = LinearGradient(0f, cy - r, 0f, cy + r, 0xFFFF5A66.toInt(), 0xFFC4101F.toInt(), Shader.TileMode.CLAMP)
    }

    override fun draw(c: Canvas) {
        if (bounds.isEmpty) return
        val cx = bounds.exactCenterX()
        val cy = bounds.exactCenterY()
        val r = radius()

        p.shader = null
        p.style = Paint.Style.FILL
        p.color = 0x24FF2D3F
        hexPath(cx, cy, r)
        c.drawPath(hex, p)
        p.color = 0x40FF2D3F
        hexPath(cx, cy, r * 0.9f)
        c.drawPath(hex, p)

        val body = r * 0.78f
        hexPath(cx, cy, body)
        p.shader = this.body
        c.drawPath(hex, p)
        p.shader = null
        p.style = Paint.Style.STROKE
        p.strokeJoin = Paint.Join.ROUND
        p.strokeWidth = 1.3f * d
        p.color = 0xFF3A070C.toInt()
        c.drawPath(hex, p)

        hexPath(cx, cy, body * 0.5f)
        p.strokeWidth = 0.9f * d
        p.color = 0x66FFFFFF
        c.drawPath(hex, p)
    }

    override fun setAlpha(alpha: Int) {
        p.alpha = alpha
    }

    override fun setColorFilter(cf: ColorFilter?) {
        p.colorFilter = cf
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
