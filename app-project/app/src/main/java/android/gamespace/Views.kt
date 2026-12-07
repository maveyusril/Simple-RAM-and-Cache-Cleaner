package android.gamespace

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale
import kotlin.math.max

/** Shared colours for the in-game UI (red accent, like gaming phones). */
object GS {
    val RED = 0xFFFF2D3F.toInt()

    /** Accent used by the in-game panel widgets. */
    @Volatile
    var ACCENT = RED
    val CARD = 0xFF1B1B24.toInt()
    val CHIP = 0xFF2A2A36.toInt()
    val TEXT = 0xFFF2F1FA.toInt()
    val TEXT2 = 0xFF9A98AC.toInt()
}

val STAT_LABELS = listOf("FPS", "CPU", "GPU", "RAM", "BAT", "TEMP")

/** Row of "value over label" stat chips (FPS / CPU / GPU / RAM / BAT / TEMP). */
class StatBar(
    ctx: Context,
    labels: List<String>,
    compact: Boolean,
    weighted: Boolean,
    theme: PanelTheme? = null // null = the original look (the mini HUD always uses it)
) {
    val view = LinearLayout(ctx)
    private val values = ArrayList<TextView>()

    init {
        view.orientation = LinearLayout.HORIZONTAL
        val d = ctx.resources.displayMetrics.density
        for (label in labels) {
            val col = LinearLayout(ctx)
            col.orientation = LinearLayout.VERTICAL
            col.gravity = Gravity.CENTER_HORIZONTAL

            val v = TextView(ctx)
            v.text = "--"
            val glass = theme != null && theme.rich
            v.setTextColor(if (glass) theme!!.text else Color.WHITE)
            v.textSize = if (compact) 12f else 15f
            v.typeface = if (glass) theme!!.font(600) else Typeface.DEFAULT_BOLD
            v.gravity = Gravity.CENTER

            val l = TextView(ctx)
            l.text = label
            l.setTextColor(if (glass) theme!!.statLabel else 0xFFFF5C6A.toInt())
            l.textSize = if (glass) 9f else 8f
            l.letterSpacing = if (theme != null && theme.ego) 0.12f else if (glass) 0.04f else 0.1f
            if (glass) l.typeface = theme!!.font(500)
            l.gravity = Gravity.CENTER

            col.addView(v)
            col.addView(l)
            values.add(v)

            val lp = if (weighted) {
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            } else {
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = if (values.size > 1) (8 * d).toInt() else 0 }
            }
            view.addView(col, lp)
        }
    }

    fun set(i: Int, text: String) {
        if (i in values.indices) values[i].text = text
    }

    fun bind(s: Stats) {
        set(0, if (s.fps >= 0) s.fps.toString() else "--")
        set(1, if (s.cpu >= 0) "${s.cpu}%" else "--")
        set(2, if (s.gpu >= 0) "${s.gpu}%" else "--")
        set(3, "${s.ramPct}%")
        set(4, "${s.battery}%")
        set(5, String.format(Locale.US, "%.0f°", s.temp))
    }
}

/** Thin glowing line on the screen edge. Swipe it inwards to open the panel. */
class HandleView(
    ctx: Context,
    private val right: Boolean,
    private val theme: PanelTheme? = null
) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(c: Canvas) {
        val d = resources.displayMetrics.density
        val lw = 4f * d
        val lh = 56f * d
        val left = if (right) width - lw - d else d
        val top = (height - lh) / 2f

        if (theme != null && theme.ego) {
            // Ego+: neon line, red at the top and purple at the tip, with a soft halo
            p.shader = null
            p.color = 0x33FF2D3F
            c.drawRoundRect(left - 3 * d, top - 3 * d, left + lw + 3 * d, top + lh + 3 * d, lw * 2f, lw * 2f, p)
            p.color = 0x55FF2D3F
            c.drawRoundRect(left - d, top - d, left + lw + d, top + lh + d, lw, lw, p)
            p.shader = android.graphics.LinearGradient(
                0f, top, 0f, top + lh, 0xFFFF2D3F.toInt(), 0xFFB43CFF.toInt(), android.graphics.Shader.TileMode.CLAMP
            )
            c.drawRoundRect(left, top, left + lw, top + lh, lw / 2f, lw / 2f, p)
            p.shader = null
            return
        }

        if (theme != null && theme.glass) {
            // Liquid Glass: a glass capsule that shifts from cyan to white to violet, in a soft aurora halo
            val gw = 5f * d
            val gl = if (right) width - gw - d else d
            p.shader = null
            p.color = lgAlpha(theme.auroraB, 0x26)
            c.drawRoundRect(gl - 4 * d, top - 4 * d, gl + gw + 4 * d, top + lh + 4 * d, gw * 2.5f, gw * 2.5f, p)
            p.color = lgAlpha(theme.auroraA, 0x44)
            c.drawRoundRect(gl - 2 * d, top - 2 * d, gl + gw + 2 * d, top + lh + 2 * d, gw * 1.6f, gw * 1.6f, p)
            p.shader = android.graphics.LinearGradient(
                0f, top, 0f, top + lh, intArrayOf(theme.auroraA, Color.WHITE, theme.auroraB),
                floatArrayOf(0f, 0.5f, 1f), android.graphics.Shader.TileMode.CLAMP
            )
            c.drawRoundRect(gl, top, gl + gw, top + lh, gw / 2f, gw / 2f, p)
            p.shader = null
            return
        }

        p.color = 0x44FF2D3F
        c.drawRoundRect(left - d, top - d, left + lw + d, top + lh + d, lw, lw, p)
        p.color = 0xE6FF2D3F.toInt()
        c.drawRoundRect(left, top, left + lw, top + lh, lw / 2f, lw / 2f, p)
    }
}

/** Crosshair for FPS games. */
class CrosshairView(ctx: Context) : View(ctx) {
    var style: Int = 2
        set(v) {
            field = v
            invalidate()
        }
    var color: Int = Color.GREEN
        set(v) {
            field = v
            invalidate()
        }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(c: Canvas) {
        // dark outline first, then the coloured shape on top (keeps it visible on any background)
        val d = resources.displayMetrics.density
        p.color = 0xAA000000.toInt()
        drawShape(c, d)
        p.color = color
        drawShape(c, 0f)
    }

    private fun drawShape(c: Canvas, extra: Float) {
        val w = width.toFloat()
        val cx = w / 2f
        val cy = height / 2f
        val d = resources.displayMetrics.density
        val t = max(2f * d, w * 0.05f) + extra * 2f
        val r = w * 0.45f
        val gap = w * 0.14f

        p.strokeCap = Paint.Cap.ROUND
        p.strokeWidth = t

        when (style) {
            0 -> { // dot
                p.style = Paint.Style.FILL
                c.drawCircle(cx, cy, t * 0.9f, p)
            }
            1 -> { // cross
                p.style = Paint.Style.STROKE
                c.drawLine(cx - r, cy, cx + r, cy, p)
                c.drawLine(cx, cy - r, cx, cy + r, p)
            }
            2 -> { // cross with gap + centre dot
                p.style = Paint.Style.STROKE
                c.drawLine(cx - r, cy, cx - gap, cy, p)
                c.drawLine(cx + gap, cy, cx + r, cy, p)
                c.drawLine(cx, cy - r, cx, cy - gap, p)
                c.drawLine(cx, cy + gap, cx, cy + r, p)
                p.style = Paint.Style.FILL
                c.drawCircle(cx, cy, t * 0.55f, p)
            }
            3 -> { // ring
                p.style = Paint.Style.STROKE
                c.drawCircle(cx, cy, w * 0.34f, p)
            }
            else -> { // ring + dot
                p.style = Paint.Style.STROKE
                c.drawCircle(cx, cy, w * 0.34f, p)
                p.style = Paint.Style.FILL
                c.drawCircle(cx, cy, t * 0.8f, p)
            }
        }
    }
}
