package android.gamespace

import android.content.Context
import android.util.AttributeSet
import android.view.ViewGroup
import android.widget.LinearLayout
import kotlin.math.max
import kotlin.math.min

/** Chips that wrap onto the next line instead of scrolling sideways (Ego+ panel). */
class FlowLayout(ctx: Context) : ViewGroup(ctx) {

    override fun generateDefaultLayoutParams(): LayoutParams = MarginLayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
    override fun generateLayoutParams(attrs: AttributeSet?): LayoutParams = MarginLayoutParams(context, attrs)
    override fun generateLayoutParams(p: LayoutParams): LayoutParams = MarginLayoutParams(p)
    override fun checkLayoutParams(p: LayoutParams): Boolean = p is MarginLayoutParams

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val maxW = MeasureSpec.getSize(wSpec) - paddingLeft - paddingRight
        var x = 0
        var y = 0
        var rowH = 0
        var usedW = 0
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            if (c.visibility == GONE) continue
            measureChildWithMargins(c, wSpec, 0, hSpec, 0)
            val lp = c.layoutParams as MarginLayoutParams
            val cw = c.measuredWidth + lp.marginStart + lp.marginEnd
            val ch = c.measuredHeight + lp.topMargin + lp.bottomMargin
            if (x > 0 && x + cw > maxW) {
                x = 0
                y += rowH
                rowH = 0
            }
            x += cw
            rowH = max(rowH, ch)
            usedW = max(usedW, x)
        }
        val w = if (MeasureSpec.getMode(wSpec) == MeasureSpec.EXACTLY) MeasureSpec.getSize(wSpec)
        else usedW + paddingLeft + paddingRight
        setMeasuredDimension(w, y + rowH + paddingTop + paddingBottom)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val maxW = r - l - paddingLeft - paddingRight
        var x = 0
        var y = 0
        var rowH = 0
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            if (c.visibility == GONE) continue
            val lp = c.layoutParams as MarginLayoutParams
            val cw = c.measuredWidth + lp.marginStart + lp.marginEnd
            val ch = c.measuredHeight + lp.topMargin + lp.bottomMargin
            if (x > 0 && x + cw > maxW) {
                x = 0
                y += rowH
                rowH = 0
            }
            val left = paddingLeft + x + lp.marginStart
            val top = paddingTop + y + lp.topMargin
            c.layout(left, top, left + c.measuredWidth, top + c.measuredHeight)
            x += cw
            rowH = max(rowH, ch)
        }
    }
}

/**
 * Vertical column that is only as tall as its content, but never taller than [maxHeight]; the
 * scroll view inside takes whatever is left. Lets the Ego+ card shrink to its content on a tall
 * screen and still scroll on a short one.
 */
class MaxHeightColumn(ctx: Context, private val maxHeight: Int) : LinearLayout(ctx) {
    init {
        orientation = VERTICAL
    }

    override fun onMeasure(w: Int, h: Int) {
        val cap = if (MeasureSpec.getMode(h) == MeasureSpec.UNSPECIFIED) maxHeight
        else min(MeasureSpec.getSize(h), maxHeight)
        super.onMeasure(w, MeasureSpec.makeMeasureSpec(cap, MeasureSpec.AT_MOST))
    }
}
