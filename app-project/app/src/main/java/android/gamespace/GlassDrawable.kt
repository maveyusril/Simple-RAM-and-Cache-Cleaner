package android.gamespace

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable

/**
 * One piece of "liquid glass": a translucent fill, a soft sheen over the upper part and a thin
 * rim that is bright at the top-left / bottom-right and dim in between (light catching the edge).
 * Drawn with plain canvas calls, so it works on every Android version the app supports.
 */
class GlassDrawable(
    private val radius: Float,
    private val fill: Int,
    private val rimHigh: Int,
    private val rimLow: Int,
    private val sheen: Int,
    private val rimWidth: Float
) : Drawable() {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()
    private var rimShader: Shader? = null
    private var sheenShader: Shader? = null
    private var alphaValue = 255

    override fun onBoundsChange(b: Rect) {
        super.onBoundsChange(b)
        val l = b.left.toFloat()
        val t = b.top.toFloat()
        val r = b.right.toFloat()
        val bt = b.bottom.toFloat()
        rimShader = LinearGradient(
            l, t, r, bt,
            intArrayOf(rimHigh, rimLow, rimLow, rimHigh),
            floatArrayOf(0f, 0.35f, 0.65f, 1f),
            Shader.TileMode.CLAMP
        )
        val clear = sheen and 0x00FFFFFF
        sheenShader = LinearGradient(
            l, t, l, t + (bt - t) * 0.55f,
            sheen, clear,
            Shader.TileMode.CLAMP
        )
    }

    override fun draw(c: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        box.set(b)
        paint.alpha = alphaValue

        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.color = fill
        paint.alpha = scale(android.graphics.Color.alpha(fill))
        c.drawRoundRect(box, radius, radius, paint)

        paint.shader = sheenShader
        paint.alpha = alphaValue
        c.drawRoundRect(box, radius, radius, paint)

        val half = rimWidth / 2f
        box.inset(half, half)
        paint.shader = rimShader
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = rimWidth
        paint.alpha = alphaValue
        c.drawRoundRect(box, (radius - half).coerceAtLeast(0f), (radius - half).coerceAtLeast(0f), paint)
        paint.shader = null
    }

    private fun scale(a: Int) = a * alphaValue / 255

    override fun setAlpha(alpha: Int) {
        alphaValue = alpha
        invalidateSelf()
    }

    override fun setColorFilter(cf: ColorFilter?) {
        paint.colorFilter = cf
        invalidateSelf()
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
