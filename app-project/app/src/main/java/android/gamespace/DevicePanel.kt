package android.gamespace

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/** Minimal device card at the top of the panel: name, chipset, GPU and four usage meters. */
class DevicePanel(private val ctx: Context, private val theme: PanelTheme) {

    private class Meter(ctx: Context, label: String, theme: PanelTheme) {
        val view = LinearLayout(ctx)
        private val value = TextView(ctx)
        private val fill = View(ctx)
        private val rest = View(ctx)

        init {
            val d = ctx.resources.displayMetrics.density
            view.orientation = LinearLayout.VERTICAL

            val top = LinearLayout(ctx)
            top.orientation = LinearLayout.HORIZONTAL
            val l = TextView(ctx)
            l.text = label
            l.textSize = 10f
            l.setTextColor(theme.text2)
            l.maxLines = 1
            l.ellipsize = TextUtils.TruncateAt.END
            if (theme.rich) l.typeface = theme.font(400)
            value.textSize = 10f
            value.setTextColor(theme.text)
            value.typeface = if (theme.rich) theme.font(600) else Typeface.DEFAULT_BOLD
            top.addView(l, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            top.addView(value)
            view.addView(top)

            val bar = LinearLayout(ctx)
            bar.orientation = LinearLayout.HORIZONTAL
            bar.background = GradientDrawable().apply {
                cornerRadius = 2 * d
                setColor(theme.meterTrack)
            }
            fill.background = if (theme.ego) GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0xFFFF2D3F.toInt(), 0xFFB43CFF.toInt())
            ).apply { cornerRadius = 2 * d } else GradientDrawable().apply {
                cornerRadius = 2 * d
                setColor(theme.accent)
            }
            bar.addView(fill, LinearLayout.LayoutParams(0, (4 * d).toInt(), 0f))
            bar.addView(rest, LinearLayout.LayoutParams(0, (4 * d).toInt(), 100f))
            view.addView(bar, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (3 * d).toInt() })
            set(-1)
        }

        fun set(pct: Int) {
            val p = pct.coerceIn(0, 100)
            value.text = if (pct < 0) "--" else "$pct%"
            (fill.layoutParams as LinearLayout.LayoutParams).weight = if (pct < 0) 0f else p.toFloat()
            (rest.layoutParams as LinearLayout.LayoutParams).weight = if (pct < 0) 100f else (100 - p).toFloat()
            fill.requestLayout()
        }
    }

    private val ui = Handler(Looper.getMainLooper())
    private lateinit var gpuText: TextView
    private lateinit var cpuMeter: Meter
    private lateinit var gpuMeter: Meter
    private lateinit var ramMeter: Meter
    private lateinit var storageMeter: Meter
    private var storageAt = 0L

    fun build(): View {
        val card = LinearLayout(ctx)
        card.orientation = LinearLayout.VERTICAL
        if (theme.glass) card.setPadding(dp(14), dp(12), dp(14), dp(14))
        else card.setPadding(dp(12), dp(10), dp(12), dp(12))
        card.background = theme.cardBg()

        val head = LinearLayout(ctx)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        val name = tv(DeviceInfo.name, if (theme.glass) 15f else 14f, theme.text, true)
        name.maxLines = 1
        name.ellipsize = TextUtils.TruncateAt.END
        head.addView(name, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        head.addView(tv(DeviceInfo.android, 11f, theme.text2, false))
        card.addView(head)

        card.addView(tv(DeviceInfo.chipset, 12f, theme.accent, true))
        gpuText = tv(DeviceInfo.gpu.ifEmpty { "GPU" }, 11f, theme.text2, false)
        card.addView(gpuText)
        if (DeviceInfo.gpu.isEmpty()) {
            DeviceInfo.loadGpu { ui.post { gpuText.text = DeviceInfo.gpu.ifEmpty { "GPU" } } }
        }

        val row = LinearLayout(ctx)
        row.orientation = LinearLayout.HORIZONTAL
        cpuMeter = Meter(ctx, ctx.getString(R.string.dev_chipset), theme)
        gpuMeter = Meter(ctx, ctx.getString(R.string.dev_gpu), theme)
        ramMeter = Meter(ctx, ctx.getString(R.string.dev_ram), theme)
        storageMeter = Meter(ctx, ctx.getString(R.string.dev_storage), theme)
        val meters = listOf(cpuMeter, gpuMeter, ramMeter, storageMeter)
        meters.forEachIndexed { i, m ->
            row.addView(m.view, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (i > 0) marginStart = dp(10)
            })
        }
        card.addView(row, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(10) })

        card.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(10) }
        updateStorage()
        return card
    }

    fun update(s: Stats) {
        cpuMeter.set(s.cpu)
        gpuMeter.set(s.gpu)
        ramMeter.set(s.ramPct)
        updateStorage()
    }

    private fun updateStorage() {
        val now = SystemClock.elapsedRealtime()
        if (now - storageAt < 15_000L) return
        storageAt = now
        storageMeter.set(DeviceInfo.storage().first)
    }

    private fun tv(text: String, sp: Float, color: Int, bold: Boolean): TextView {
        val t = TextView(ctx)
        t.text = text
        t.textSize = sp
        t.setTextColor(color)
        if (theme.rich) t.typeface = theme.font(if (bold) 600 else 400)
        else if (bold) t.typeface = Typeface.DEFAULT_BOLD
        return t
    }

    private fun dp(v: Int) = (v * ctx.resources.displayMetrics.density).toInt()
}
