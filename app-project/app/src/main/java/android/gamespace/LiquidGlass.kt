package android.gamespace

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/*
 * Liquid Glass "Aurora" (panel theme 1).
 *
 * The panel is no longer one big frosted sheet that contains cards. It is a stack of separate
 * floating glass islands over the blurred game. Every island is made of the same material
 * ([LiquidDrawable]): a depth gradient, two soft aurora blooms, a specular sheen and two rims (a
 * white one and an iridescent one that shifts from cyan to pink, like light bending at the edge of
 * real glass). Controls are glass too: round orbs ([OrbDrawable]) for tools, fat capsule sliders
 * ([GlassSlider]), a sliding-lens segmented control ([GlassSegmented]), glass switches
 * ([GlassSwitch]) and ring gauges ([RingGauge]). Everything is plain canvas drawing.
 */

/** [color] with its alpha replaced by [a] (0..255). */
internal fun lgAlpha(color: Int, a: Int): Int = (a.coerceIn(0, 255) shl 24) or (color and 0x00FFFFFF)

/** Linear blend of two ARGB colours. */
internal fun lgBlend(from: Int, to: Int, t: Float): Int {
    val f = t.coerceIn(0f, 1f)
    fun mix(a: Int, b: Int) = (a + (b - a) * f).roundToInt()
    return Color.argb(
        mix(Color.alpha(from), Color.alpha(to)),
        mix(Color.red(from), Color.red(to)),
        mix(Color.green(from), Color.green(to)),
        mix(Color.blue(from), Color.blue(to))
    )
}

// ====================================================================== material

/**
 * The glass of an island, a header capsule or a slider track.
 * [bloomColor] (optional) tints the two aurora blooms, the media card uses it for the cover colour.
 */
class LiquidDrawable(
    private val density: Float,
    private val night: Boolean,
    private val blur: Boolean,
    private val colA: Int,
    private val colB: Int,
    private val colC: Int,
    private val radius: Float,
    bloomColor: Int = 0
) : Drawable() {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()
    private var bloomTint = bloomColor
    private var alphaValue = 255

    private var bodyShader: Shader? = null
    private var bloomShaderA: Shader? = null
    private var bloomShaderB: Shader? = null
    private var sheenShader: Shader? = null
    private var rimShader: Shader? = null
    private var rimShader2: Shader? = null

    /** Re-tints the blooms (0 = back to the theme colours). */
    fun setBloom(color: Int) {
        if (color == bloomTint) return
        bloomTint = color
        if (!bounds.isEmpty) buildBloom(bounds)
        invalidateSelf()
    }

    private fun buildBloom(b: Rect) {
        val w = b.width().toFloat()
        val h = b.height().toFloat()
        if (w <= 0f || h <= 0f) return
        val tintA = if (bloomTint != 0) bloomTint else colA
        val tintB = if (bloomTint != 0) lgBlend(bloomTint, colB, 0.55f) else colB
        val strength = if (night) 0x40 else 0x36
        val reach = max(w, h) * 0.85f
        bloomShaderA = RadialGradient(
            b.left + w * 0.08f, b.top.toFloat(), reach,
            lgAlpha(tintA, strength), lgAlpha(tintA, 0), Shader.TileMode.CLAMP
        )
        bloomShaderB = RadialGradient(
            b.left + w * 0.98f, b.bottom.toFloat(), reach * 0.9f,
            lgAlpha(tintB, strength), lgAlpha(tintB, 0), Shader.TileMode.CLAMP
        )
    }

    override fun onBoundsChange(b: Rect) {
        super.onBoundsChange(b)
        if (b.isEmpty) return
        val l = b.left.toFloat()
        val t = b.top.toFloat()
        val r = b.right.toFloat()
        val bt = b.bottom.toFloat()

        val top = if (night) lgAlpha(0x2B2F42, if (blur) 0x70 else 0xD2) else lgAlpha(0xFFFFFF, if (blur) 0xA8 else 0xE8)
        val bottom = if (night) lgAlpha(0x10121B, if (blur) 0x8C else 0xE6) else lgAlpha(0xE4EAFA, if (blur) 0x92 else 0xDC)
        bodyShader = LinearGradient(l, t, l, bt, top, bottom, Shader.TileMode.CLAMP)

        val sheenH = min((bt - t) * 0.5f, 120f * density)
        sheenShader = LinearGradient(
            l, t, l, t + sheenH,
            lgAlpha(0xFFFFFF, if (night) 0x2A else 0x9E), lgAlpha(0xFFFFFF, 0), Shader.TileMode.CLAMP
        )

        val rimHigh = lgAlpha(0xFFFFFF, if (night) 0xC8 else 0xFF)
        val rimLow = if (night) lgAlpha(0xFFFFFF, 0x12) else lgAlpha(0x5A6478, 0x2E)
        rimShader = LinearGradient(
            l, t, r, bt,
            intArrayOf(rimHigh, rimLow, rimLow, lgAlpha(0xFFFFFF, if (night) 0x70 else 0xD0)),
            floatArrayOf(0f, 0.38f, 0.62f, 1f), Shader.TileMode.CLAMP
        )
        rimShader2 = LinearGradient(
            l, t, r, bt,
            intArrayOf(lgAlpha(colA, 0x9A), lgAlpha(colB, 0), lgAlpha(colB, 0), lgAlpha(colC, 0x8A)),
            floatArrayOf(0f, 0.34f, 0.66f, 1f), Shader.TileMode.CLAMP
        )
        buildBloom(b)
    }

    override fun draw(c: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        box.set(b)
        val r = min(radius, min(box.width(), box.height()) / 2f)

        paint.style = Paint.Style.FILL
        for (s in arrayOf(bodyShader, bloomShaderA, bloomShaderB, sheenShader)) {
            if (s == null) continue
            paint.shader = s
            paint.alpha = alphaValue
            c.drawRoundRect(box, r, r, paint)
        }

        val rw = max(1f, density * 1.1f)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = rw
        box.inset(rw / 2f, rw / 2f)
        paint.shader = rimShader
        paint.alpha = alphaValue
        val r1 = max(0f, r - rw / 2f)
        c.drawRoundRect(box, r1, r1, paint)

        val gap = rw / 2f + density * 0.8f
        val rw2 = max(0.8f, density * 0.8f)
        box.inset(gap, gap)
        paint.strokeWidth = rw2
        paint.shader = rimShader2
        paint.alpha = alphaValue
        val r2 = max(0f, r - rw - density * 0.8f)
        c.drawRoundRect(box, r2, r2, paint)
        paint.shader = null
    }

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

/**
 * A round glass bead (Quick Tools, header buttons, media buttons). Resting: clear glass with a
 * lens highlight. [active]: a saturated gradient bead with a soft halo around it.
 */
class OrbDrawable(
    private val density: Float,
    private val night: Boolean,
    private val active: Boolean,
    private val c1: Int,
    private val c2: Int
) : Drawable() {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val lens = RectF()
    private var alphaValue = 255
    private var cx = 0f
    private var cy = 0f
    private var orbR = 0f

    private var haloShader: Shader? = null
    private var fillShader: Shader? = null
    private var glowShader: Shader? = null
    private var glossShader: Shader? = null
    private var rimShader: Shader? = null

    override fun onBoundsChange(b: Rect) {
        super.onBoundsChange(b)
        if (b.isEmpty) return
        val s = min(b.width(), b.height()).toFloat()
        cx = b.exactCenterX()
        cy = b.exactCenterY()
        val pad = s * (if (active) 0.1f else 0.08f)
        orbR = s / 2f - pad
        if (orbR <= 0f) return

        haloShader = if (active) {
            val stop = (orbR / (s / 2f)).coerceIn(0.1f, 0.99f)
            RadialGradient(
                cx, cy, s / 2f,
                intArrayOf(lgAlpha(c2, 0x70), lgAlpha(c2, 0x70), lgAlpha(c2, 0)),
                floatArrayOf(0f, stop, 1f), Shader.TileMode.CLAMP
            )
        } else null

        fillShader = if (active) {
            LinearGradient(cx - orbR, cy - orbR, cx + orbR, cy + orbR, c1, c2, Shader.TileMode.CLAMP)
        } else {
            val hi = if (night) lgAlpha(0xFFFFFF, 0x2A) else lgAlpha(0xFFFFFF, 0xB8)
            val lo = if (night) lgAlpha(0xFFFFFF, 0x0E) else lgAlpha(0x141C3C, 0x12)
            LinearGradient(cx, cy - orbR, cx, cy + orbR, hi, lo, Shader.TileMode.CLAMP)
        }

        glowShader = RadialGradient(
            cx, cy + orbR * 0.95f, orbR * 0.95f,
            lgAlpha(0xFFFFFF, if (active) 0x55 else if (night) 0x1C else 0x40), lgAlpha(0xFFFFFF, 0),
            Shader.TileMode.CLAMP
        )

        glossShader = LinearGradient(
            cx, cy - orbR * 0.95f, cx, cy - orbR * 0.1f,
            lgAlpha(0xFFFFFF, if (active) 0x80 else if (night) 0x48 else 0xC8), lgAlpha(0xFFFFFF, 0),
            Shader.TileMode.CLAMP
        )

        val hiRim = lgAlpha(0xFFFFFF, if (active) 0xC0 else if (night) 0x80 else 0xFF)
        val loRim = if (active || night) lgAlpha(0xFFFFFF, 0x10) else lgAlpha(0x5A6478, 0x30)
        rimShader = LinearGradient(
            cx - orbR, cy - orbR, cx + orbR, cy + orbR,
            intArrayOf(hiRim, loRim, loRim, lgAlpha(0xFFFFFF, if (active) 0x90 else 0x55)),
            floatArrayOf(0f, 0.4f, 0.6f, 1f), Shader.TileMode.CLAMP
        )
    }

    override fun draw(c: Canvas) {
        if (orbR <= 0f) return
        paint.style = Paint.Style.FILL
        if (active) {
            paint.shader = haloShader
            paint.alpha = alphaValue
            c.drawCircle(cx, cy, min(bounds.width(), bounds.height()) / 2f, paint)
        }
        paint.shader = fillShader
        paint.alpha = alphaValue
        c.drawCircle(cx, cy, orbR, paint)

        paint.shader = glowShader
        paint.alpha = alphaValue
        c.drawCircle(cx, cy, orbR, paint)

        lens.set(cx - orbR * 0.74f, cy - orbR * 0.94f, cx + orbR * 0.74f, cy - orbR * 0.08f)
        paint.shader = glossShader
        paint.alpha = alphaValue
        c.drawOval(lens, paint)

        val rw = max(1f, density)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = rw
        paint.shader = rimShader
        paint.alpha = alphaValue
        c.drawCircle(cx, cy, orbR - rw / 2f, paint)
        paint.shader = null
    }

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

/** Pill / rounded chip: clear glass when resting, a lit aurora gradient when [selected]. */
class ChipDrawable(
    private val density: Float,
    private val night: Boolean,
    private val selected: Boolean,
    private val radius: Float,
    private val c1: Int,
    private val c2: Int
) : Drawable() {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()
    private var alphaValue = 255
    private var fillShader: Shader? = null
    private var glossShader: Shader? = null
    private var rimShader: Shader? = null

    override fun onBoundsChange(b: Rect) {
        super.onBoundsChange(b)
        if (b.isEmpty) return
        val l = b.left.toFloat()
        val t = b.top.toFloat()
        val r = b.right.toFloat()
        val bt = b.bottom.toFloat()
        fillShader = if (selected) {
            LinearGradient(l, t, r, bt, lgAlpha(c1, 0xEE), lgAlpha(c2, 0xEE), Shader.TileMode.CLAMP)
        } else null
        glossShader = LinearGradient(
            l, t, l, t + (bt - t) * 0.55f,
            lgAlpha(0xFFFFFF, if (selected) 0x4A else if (night) 0x1E else 0x80), lgAlpha(0xFFFFFF, 0),
            Shader.TileMode.CLAMP
        )
        val hi = lgAlpha(0xFFFFFF, if (selected) 0xA8 else if (night) 0x48 else 0xE0)
        val lo = if (selected || night) lgAlpha(0xFFFFFF, 0x0C) else lgAlpha(0x5A6478, 0x26)
        rimShader = LinearGradient(
            l, t, r, bt, intArrayOf(hi, lo, lo, lgAlpha(0xFFFFFF, if (selected) 0x60 else 0x30)),
            floatArrayOf(0f, 0.4f, 0.6f, 1f), Shader.TileMode.CLAMP
        )
    }

    override fun draw(c: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        box.set(b)
        val r = min(radius, min(box.width(), box.height()) / 2f)
        paint.style = Paint.Style.FILL
        if (fillShader != null) {
            paint.shader = fillShader
            paint.alpha = alphaValue
        } else {
            paint.shader = null
            paint.color = if (night) lgAlpha(0xFFFFFF, 0x1A) else lgAlpha(0x141C3C, 0x10)
            paint.alpha = alphaValue * Color.alpha(paint.color) / 255
        }
        c.drawRoundRect(box, r, r, paint)

        paint.shader = glossShader
        paint.alpha = alphaValue
        c.drawRoundRect(box, r, r, paint)

        val rw = max(1f, density)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = rw
        box.inset(rw / 2f, rw / 2f)
        paint.shader = rimShader
        paint.alpha = alphaValue
        val rr = max(0f, r - rw / 2f)
        c.drawRoundRect(box, rr, rr, paint)
        paint.shader = null
    }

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

/** Thumb of the thin sliders: a glass pearl with a soft shadow and a small aurora core. */
class KnobDrawable(
    private val size: Int,
    private val c1: Int,
    private val c2: Int
) : Drawable() {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun getIntrinsicWidth(): Int = size
    override fun getIntrinsicHeight(): Int = size

    override fun draw(c: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val cx = b.exactCenterX()
        val cy = b.exactCenterY()
        val r = min(b.width(), b.height()) / 2f
        paint.style = Paint.Style.FILL
        paint.shader = null
        paint.color = lgAlpha(0x000000, 0x16)
        c.drawCircle(cx, cy + r * 0.06f, r, paint)
        paint.color = lgAlpha(0x000000, 0x1E)
        c.drawCircle(cx, cy + r * 0.08f, r * 0.9f, paint)
        paint.shader = LinearGradient(
            cx, cy - r, cx, cy + r, Color.WHITE, Color.rgb(0xDD, 0xE3, 0xF2), Shader.TileMode.CLAMP
        )
        c.drawCircle(cx, cy, r * 0.8f, paint)
        paint.shader = LinearGradient(
            cx - r * 0.3f, cy - r * 0.3f, cx + r * 0.3f, cy + r * 0.3f, c1, c2, Shader.TileMode.CLAMP
        )
        c.drawCircle(cx, cy, r * 0.3f, paint)
        paint.shader = null
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
    }

    override fun setColorFilter(cf: ColorFilter?) {
        paint.colorFilter = cf
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

// ====================================================================== controls

/**
 * Brightness / volume as a fat glass capsule (like the iOS control centre): the capsule itself is
 * the track, the lit aurora fill grows with the value, the icon sits on the left and the percent on
 * the right. Slide anywhere on it. The icon / percent turn white when the fill is behind them.
 */
class GlassSlider(
    ctx: Context,
    private val theme: PanelTheme,
    iconKind: Int,
    private val lo: Int,
    private val hi: Int,
    value: Int,
    private val onChange: (Int) -> Unit
) : FrameLayout(ctx) {

    private val d = ctx.resources.displayMetrics.density
    private val icon = GlassIconView(ctx, iconKind, theme)
    private val pct = TextView(ctx)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()
    private val clip = Path()
    private var fillShader: Shader? = null
    private var glossShader: Shader? = null
    private var frac = 0f
    private var current = value

    private fun px(v: Int) = (v * d).toInt()

    init {
        frac = ((value - lo).toFloat() / (hi - lo).coerceAtLeast(1)).coerceIn(0f, 1f)
        setWillNotDraw(false)
        isClickable = true
        background = theme.trackBg()
        icon.tint = theme.text
        addView(
            icon,
            FrameLayout.LayoutParams(px(22), px(22), Gravity.CENTER_VERTICAL or Gravity.START).apply {
                marginStart = px(16)
            }
        )
        pct.textSize = 12.5f
        pct.typeface = theme.font(600)
        pct.setTextColor(theme.text2)
        addView(
            pct,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_VERTICAL or Gravity.END
            ).apply { marginEnd = px(16) }
        )
        pct.text = percentText()
    }

    private fun percentText(): String = "${(frac * 100f).roundToInt()}%"

    private fun tint() {
        val fillX = frac * width
        icon.tint = if (fillX > px(40)) Color.WHITE else theme.text
        pct.setTextColor(if (fillX > width - px(18)) Color.WHITE else theme.text2)
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        val inset = d * 1.5f
        box.set(inset, inset, w - inset, h - inset)
        fillShader = LinearGradient(
            box.left, 0f, box.right, 0f, intArrayOf(theme.auroraA, theme.auroraB), null, Shader.TileMode.CLAMP
        )
        glossShader = LinearGradient(
            0f, box.top, 0f, box.bottom,
            intArrayOf(lgAlpha(0xFFFFFF, 0x66), lgAlpha(0xFFFFFF, 0x10), lgAlpha(0x000000, 0x22)),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
        )
        tint()
    }

    override fun onDraw(c: Canvas) {
        if (width <= 0 || height <= 0 || frac <= 0.002f) return
        val rr = box.height() / 2f
        val x = box.left + box.width() * frac
        c.save()
        clip.reset()
        clip.addRoundRect(box, rr, rr, Path.Direction.CW)
        c.clipPath(clip)
        fillPaint.style = Paint.Style.FILL
        fillPaint.shader = fillShader
        c.drawRect(box.left, box.top, x, box.bottom, fillPaint)
        fillPaint.shader = glossShader
        c.drawRect(box.left, box.top, x, box.bottom, fillPaint)
        fillPaint.shader = null
        fillPaint.color = lgAlpha(0xFFFFFF, 0xB0)
        c.drawRect(x - d * 1.5f, box.top, x, box.bottom, fillPaint)
        c.restore()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                animate().scaleX(1.025f).scaleY(1.07f).setDuration(120).start()
                moveTo(e.x)
            }
            MotionEvent.ACTION_MOVE -> moveTo(e.x)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                animate().scaleX(1f).scaleY(1f).setDuration(240)
                    .setInterpolator(OvershootInterpolator(2.2f)).start()
            }
        }
        return true
    }

    private fun moveTo(x: Float) {
        if (width <= 0) return
        frac = (x / width).coerceIn(0f, 1f)
        val v = lo + (frac * (hi - lo)).roundToInt()
        pct.text = percentText()
        tint()
        invalidate()
        if (v != current) {
            current = v
            onChange(v)
        }
    }
}

/** Glass switch: clear track that fills with the aurora gradient, a pearl knob that glides. */
class GlassSwitch(ctx: Context, private val theme: PanelTheme, checked: Boolean) : View(ctx) {

    var onChange: ((Boolean) -> Unit)? = null
    var on: Boolean = checked
        private set

    private val d = ctx.resources.displayMetrics.density
    private var t = if (checked) 1f else 0f
    private var anim: ValueAnimator? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()

    init {
        isClickable = true
        setOnClickListener { toggle() }
    }

    fun toggle() {
        on = !on
        anim?.cancel()
        anim = ValueAnimator.ofFloat(t, if (on) 1f else 0f).apply {
            duration = 240
            interpolator = OvershootInterpolator(1.1f)
            addUpdateListener {
                t = it.animatedValue as Float
                invalidate()
            }
            start()
        }
        onChange?.invoke(on)
    }

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension((52 * d).toInt(), (32 * d).toInt())
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        box.set(d, d, w - d, h - d)
        val r = box.height() / 2f
        val tt = t.coerceIn(0f, 1f)

        paint.style = Paint.Style.FILL
        paint.shader = null
        paint.color = theme.switchTrackOff
        c.drawRoundRect(box, r, r, paint)
        if (tt > 0f) {
            paint.shader = LinearGradient(
                box.left, 0f, box.right, 0f, theme.auroraA, theme.auroraB, Shader.TileMode.CLAMP
            )
            paint.alpha = (255 * tt).toInt()
            c.drawRoundRect(box, r, r, paint)
            paint.shader = null
        }
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = d
        paint.color = lgAlpha(0xFFFFFF, if (theme.night) 0x38 else 0xA0)
        c.drawRoundRect(box, r, r, paint)

        val kr = r - 3f * d
        val kx = box.left + 3f * d + kr + tt * (box.width() - 6f * d - 2f * kr)
        val ky = h / 2f
        paint.style = Paint.Style.FILL
        paint.color = lgAlpha(0x000000, 0x28)
        c.drawCircle(kx, ky + d * 1.2f, kr + d * 0.8f, paint)
        paint.shader = LinearGradient(
            0f, ky - kr, 0f, ky + kr, Color.WHITE, Color.rgb(0xE6, 0xEB, 0xF6), Shader.TileMode.CLAMP
        )
        c.drawCircle(kx, ky, kr, paint)
        paint.shader = null
    }

    override fun onDetachedFromWindow() {
        anim?.cancel()
        super.onDetachedFromWindow()
    }
}

/**
 * Segmented control (refresh rate): a clear glass track and one lit lens that slides to the
 * chosen segment with a little spring.
 */
class GlassSegmented(
    ctx: Context,
    private val theme: PanelTheme,
    private val labels: List<String>,
    selected: Int,
    private val onPick: (Int) -> Unit
) : View(ctx) {

    private val d = ctx.resources.displayMetrics.density
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val thumb = ChipDrawable(d, theme.night, true, 1000f, theme.auroraA, theme.auroraB)
    private var sel = selected.coerceIn(0, max(0, labels.size - 1))
    private var pos = sel.toFloat()
    private var anim: ValueAnimator? = null
    private val pad get() = 3f * d

    init {
        isClickable = true
        background = theme.trackBg()
        textPaint.typeface = theme.font(600)
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.textSize = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP, 12f, ctx.resources.displayMetrics
        )
    }

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(getDefaultSize(0, w), (44 * d).toInt())
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        if (labels.isEmpty()) return
        val seg = (w - 2 * pad) / labels.size - 6 * d
        var widest = 0f
        for (s in labels) widest = max(widest, textPaint.measureText(s))
        if (widest > seg && seg > 0f) textPaint.textSize = textPaint.textSize * seg / widest
    }

    override fun onDraw(c: Canvas) {
        val n = labels.size
        if (n == 0) return
        val segW = (width - 2 * pad) / n
        val left = pad + pos * segW
        thumb.setBounds(left.toInt(), pad.toInt(), (left + segW).toInt(), (height - pad).toInt())
        thumb.draw(c)
        val baseline = height / 2f - (textPaint.descent() + textPaint.ascent()) / 2f
        for (i in 0 until n) {
            val near = 1f - min(1f, abs(i - pos))
            textPaint.color = lgBlend(theme.text, Color.WHITE, near)
            c.drawText(labels[i], pad + segW * (i + 0.5f), baseline, textPaint)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> parent?.requestDisallowInterceptTouchEvent(true)
            MotionEvent.ACTION_UP -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                pick(e.x)
            }
            MotionEvent.ACTION_CANCEL -> parent?.requestDisallowInterceptTouchEvent(false)
        }
        return true
    }

    private fun pick(x: Float) {
        val n = labels.size
        if (n == 0 || width <= 0) return
        val idx = ((x - pad) / ((width - 2 * pad) / n)).toInt().coerceIn(0, n - 1)
        if (idx == sel) return
        sel = idx
        animateTo(idx)
        onPick(idx)
    }

    /** Select a segment from code (the thumb slides there) without calling the pick callback. */
    fun select(index: Int) {
        val idx = index.coerceIn(0, max(0, labels.size - 1))
        if (idx == sel) return
        sel = idx
        animateTo(idx)
    }

    private fun animateTo(idx: Int) {
        anim?.cancel()
        anim = ValueAnimator.ofFloat(pos, idx.toFloat()).apply {
            duration = 280
            interpolator = OvershootInterpolator(0.9f)
            addUpdateListener {
                pos = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        anim?.cancel()
        super.onDetachedFromWindow()
    }
}

/** Ring gauge (CPU / GPU / RAM): aurora arc with a soft glow, turns warm above 85 %. */
class RingGauge(ctx: Context, private val theme: PanelTheme, private val label: String) : View(ctx) {

    private val d = ctx.resources.displayMetrics.density
    private val track = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val oval = RectF()
    private var shown = 0f
    private var target = -1
    private var anim: ValueAnimator? = null
    private var shader: Shader? = null
    private var shaderHot = false
    private var shaderKey = 0

    init {
        track.style = Paint.Style.STROKE
        arc.style = Paint.Style.STROKE
        arc.strokeCap = Paint.Cap.ROUND
        glow.style = Paint.Style.STROKE
        glow.strokeCap = Paint.Cap.ROUND
        valuePaint.typeface = theme.font(600)
        valuePaint.textAlign = Paint.Align.CENTER
        valuePaint.color = theme.text
        valuePaint.textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 13f, ctx.resources.displayMetrics)
        labelPaint.typeface = theme.font(500)
        labelPaint.textAlign = Paint.Align.CENTER
        labelPaint.color = theme.text2
        labelPaint.letterSpacing = 0.1f
        labelPaint.textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 9.5f, ctx.resources.displayMetrics)
    }

    fun set(pct: Int) {
        if (pct == target) return
        target = pct
        anim?.cancel()
        if (pct < 0) {
            shown = 0f
            invalidate()
            return
        }
        anim = ValueAnimator.ofFloat(shown, pct.coerceIn(0, 100).toFloat()).apply {
            duration = 450
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                shown = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(getDefaultSize(0, w), (88 * d).toInt())
    }

    override fun onDraw(c: Canvas) {
        val dia = min(width - 4f * d, 56f * d)
        if (dia <= 0f) return
        val r = dia / 2f
        val cx = width / 2f
        val cy = 4f * d + r
        val sw = 5f * d
        oval.set(cx - r + sw / 2f, cy - r + sw / 2f, cx + r - sw / 2f, cy + r - sw / 2f)

        track.strokeWidth = sw
        track.color = theme.meterTrack
        c.drawCircle(cx, cy, r - sw / 2f, track)

        if (target >= 0) {
            val hot = target >= 85
            val key = (cx * 7f + cy).toInt()
            if (shader == null || hot != shaderHot || key != shaderKey) {
                val a = if (hot) Color.rgb(0xFF, 0xC1, 0x5A) else theme.auroraA
                val b = if (hot) Color.rgb(0xFF, 0x4F, 0x6A) else theme.auroraB
                val sg = SweepGradient(cx, cy, intArrayOf(a, b), floatArrayOf(0f, 1f))
                val m = Matrix()
                m.setRotate(-90f, cx, cy)
                sg.setLocalMatrix(m)
                shader = sg
                shaderHot = hot
                shaderKey = key
            }
            val sweep = 360f * shown / 100f
            if (sweep > 0.5f) {
                glow.strokeWidth = sw * 1.9f
                glow.shader = shader
                glow.alpha = 0x3A
                c.drawArc(oval, -90f, sweep, false, glow)
                arc.strokeWidth = sw
                arc.shader = shader
                c.drawArc(oval, -90f, sweep, false, arc)
            }
        }

        val txt = if (target < 0) "--" else "${shown.roundToInt()}"
        val vy = cy - (valuePaint.descent() + valuePaint.ascent()) / 2f
        c.drawText(txt, cx, vy, valuePaint)
        c.drawText(label, cx, cy + r + 14f * d, labelPaint)
    }

    override fun onDetachedFromWindow() {
        anim?.cancel()
        super.onDetachedFromWindow()
    }
}

/** Tiny live FPS history under the big number. */
class SparkView(ctx: Context, private val theme: PanelTheme) : View(ctx) {

    private val data = FloatArray(40)
    private var count = 0
    private val line = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val area = Path()
    private var lineShader: Shader? = null
    private var fillShader: Shader? = null

    init {
        line.style = Paint.Style.STROKE
        line.strokeCap = Paint.Cap.ROUND
        line.strokeJoin = Paint.Join.ROUND
        line.strokeWidth = 2f * ctx.resources.displayMetrics.density
    }

    fun push(v: Float) {
        if (count < data.size) {
            data[count] = v
            count++
        } else {
            System.arraycopy(data, 1, data, 0, data.size - 1)
            data[data.size - 1] = v
        }
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        lineShader = LinearGradient(
            0f, 0f, w.toFloat(), 0f, lgAlpha(theme.auroraA, 0x40), theme.auroraB, Shader.TileMode.CLAMP
        )
        fillShader = LinearGradient(
            0f, 0f, 0f, h.toFloat(), lgAlpha(theme.auroraB, 0x4A), lgAlpha(theme.auroraB, 0), Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(c: Canvas) {
        if (count < 2) return
        val w = width.toFloat()
        val h = height.toFloat()
        val padY = 3f * resources.displayMetrics.density
        var top = 30f
        for (i in 0 until count) top = max(top, data[i])
        top *= 1.15f
        val step = w / (data.size - 1)
        fun xAt(i: Int) = w - (count - 1 - i) * step
        fun yAt(i: Int) = padY + (h - 2f * padY) * (1f - data[i] / top)

        path.reset()
        path.moveTo(xAt(0), yAt(0))
        for (i in 1 until count) {
            path.quadTo(xAt(i - 1), yAt(i - 1), (xAt(i - 1) + xAt(i)) / 2f, (yAt(i - 1) + yAt(i)) / 2f)
        }
        path.lineTo(xAt(count - 1), yAt(count - 1))

        area.set(path)
        area.lineTo(xAt(count - 1), h)
        area.lineTo(xAt(0), h)
        area.close()
        fill.style = Paint.Style.FILL
        fill.shader = fillShader
        c.drawPath(area, fill)
        line.shader = lineShader
        c.drawPath(path, line)
    }
}

/** Small "live" dot of the header; it breathes once every couple of seconds. */
class PulseDot(ctx: Context, private val colour: Int) : View(ctx) {

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var t = 1f
    private var anim: ValueAnimator? = null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 2400
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener {
                val f = it.animatedFraction
                val nt = if (f < 0.4f) f / 0.4f else 1f
                if (nt != t) {
                    t = nt
                    invalidate()
                }
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        anim?.cancel()
        anim = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = min(width, height) / 2f
        p.style = Paint.Style.FILL
        p.color = lgAlpha(colour, ((1f - t) * 0x80).toInt())
        c.drawCircle(cx, cy, r * (0.5f + 0.5f * t), p)
        p.color = colour
        c.drawCircle(cx, cy, r * 0.4f, p)
    }
}

// ====================================================================== hero island

/**
 * The top island of the panel: device name, a huge FPS number with its live history, three ring
 * gauges (CPU / GPU / RAM) and three capsules (battery, temperature, storage).
 */
class GlassHero(private val ctx: Context, private val theme: PanelTheme) {

    private val d = ctx.resources.displayMetrics.density
    private val ui = Handler(Looper.getMainLooper())

    private lateinit var fpsText: TextView
    private lateinit var spark: SparkView
    private lateinit var cpuRing: RingGauge
    private lateinit var gpuRing: RingGauge
    private lateinit var ramRing: RingGauge
    private lateinit var batText: TextView
    private lateinit var tempText: TextView
    private lateinit var storText: TextView
    private lateinit var gpuName: TextView
    private var storageAt = 0L

    private fun dp(v: Int) = (v * d).toInt()

    private fun label(s: String, sp: Float, color: Int, weight: Int): TextView {
        val t = TextView(ctx)
        t.text = s
        t.textSize = sp
        t.setTextColor(color)
        t.typeface = theme.font(weight)
        return t
    }

    private fun pill(caption: String, valueOut: (TextView) -> Unit): View {
        val box = LinearLayout(ctx)
        box.orientation = LinearLayout.VERTICAL
        box.gravity = Gravity.CENTER
        box.setPadding(dp(8), dp(8), dp(8), dp(8))
        box.background = theme.chipBg(false)
        val v = label("--", 14.5f, theme.text, 600)
        valueOut(v)
        box.addView(v)
        val cap = label(caption, 9f, theme.text2, 500)
        cap.letterSpacing = 0.12f
        box.addView(cap)
        return box
    }

    fun build(): LinearLayout {
        val card = LinearLayout(ctx)
        card.orientation = LinearLayout.VERTICAL
        card.setPadding(dp(16), dp(14), dp(16), dp(14))
        card.background = theme.cardBg()

        // ---- device
        val head = LinearLayout(ctx)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        val names = LinearLayout(ctx)
        names.orientation = LinearLayout.VERTICAL
        val name = label(DeviceInfo.name, 15.5f, theme.text, 700)
        name.maxLines = 1
        name.ellipsize = TextUtils.TruncateAt.END
        names.addView(name)
        names.addView(label(DeviceInfo.chipset, 12f, theme.accent, 600))
        gpuName = label(DeviceInfo.gpu.ifEmpty { "GPU" }, 10.5f, theme.text2, 400)
        names.addView(gpuName)
        if (DeviceInfo.gpu.isEmpty()) {
            DeviceInfo.loadGpu { ui.post { gpuName.text = DeviceInfo.gpu.ifEmpty { "GPU" } } }
        }
        head.addView(names, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val ver = label(DeviceInfo.android, 10.5f, theme.text2, 500)
        ver.setPadding(dp(10), dp(4), dp(10), dp(4))
        ver.background = theme.chipBg(false)
        head.addView(ver)
        card.addView(head)

        // ---- FPS + rings
        val mid = LinearLayout(ctx)
        mid.orientation = LinearLayout.HORIZONTAL
        mid.gravity = Gravity.CENTER_VERTICAL

        val fpsCol = LinearLayout(ctx)
        fpsCol.orientation = LinearLayout.VERTICAL
        val eyebrow = label(STAT_LABELS[0], 10f, theme.text2, 600)
        eyebrow.letterSpacing = 0.18f
        fpsCol.addView(eyebrow)
        fpsText = TextView(ctx)
        fpsText.text = "--"
        fpsText.textSize = 48f
        // three digits must never be clipped on a narrow column or with a big system font
        fpsText.setAutoSizeTextTypeUniformWithConfiguration(26, 48, 2, TypedValue.COMPLEX_UNIT_SP)
        fpsText.setTextColor(theme.text)
        fpsText.typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        fpsText.letterSpacing = -0.04f
        fpsText.includeFontPadding = false
        fpsText.maxLines = 1
        fpsCol.addView(fpsText)
        spark = SparkView(ctx, theme)
        fpsCol.addView(spark, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(30)).apply {
            topMargin = dp(4)
        })
        mid.addView(fpsCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.1f).apply {
            marginEnd = dp(8)
        })

        cpuRing = RingGauge(ctx, theme, STAT_LABELS[1])
        gpuRing = RingGauge(ctx, theme, STAT_LABELS[2])
        ramRing = RingGauge(ctx, theme, STAT_LABELS[3])
        val rings = LinearLayout(ctx)
        rings.orientation = LinearLayout.HORIZONTAL
        for (r in listOf(cpuRing, gpuRing, ramRing)) {
            rings.addView(r, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        mid.addView(rings, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 2f))
        card.addView(mid, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(10) })

        // ---- capsules
        val pills = LinearLayout(ctx)
        pills.orientation = LinearLayout.HORIZONTAL
        val bat = pill(STAT_LABELS[4]) { batText = it }
        val temp = pill(STAT_LABELS[5]) { tempText = it }
        val stor = pill(ctx.getString(R.string.dev_storage).uppercase(Locale.ROOT)) { storText = it }
        val views = listOf(bat, temp, stor)
        views.forEachIndexed { i, v ->
            pills.addView(v, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (i > 0) marginStart = dp(8)
            })
        }
        card.addView(pills, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(6) })

        card.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(10) }
        refreshStorage()
        return card
    }

    fun update(s: Stats) {
        fpsText.text = if (s.fps >= 0) s.fps.toString() else "--"
        if (s.fps >= 0) spark.push(s.fps.toFloat())
        cpuRing.set(s.cpu)
        gpuRing.set(s.gpu)
        ramRing.set(s.ramPct)
        batText.text = "${s.battery}%"
        batText.setTextColor(if (s.battery <= 15) theme.red else theme.text)
        tempText.text = String.format(Locale.US, "%.0f°", s.temp)
        tempText.setTextColor(
            when {
                s.temp >= 46f -> theme.red
                s.temp >= 42f -> Color.rgb(0xFF, 0xA9, 0x3A)
                else -> theme.text
            }
        )
        refreshStorage()
    }

    private fun refreshStorage() {
        val now = SystemClock.elapsedRealtime()
        if (now - storageAt < 15_000L) return
        storageAt = now
        storText.text = "${DeviceInfo.storage().first}%"
    }
}
