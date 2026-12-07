package android.gamespace

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import java.util.Locale

/**
 * The Floating Window panel (v2.0): a slim vertical dock that slides in next to the GameSpace
 * panel. Top button = choose which apps live here, below it one round icon per chosen app.
 * Tapping an icon opens that app in a floating window ([FloatingApps]).
 */
class FloatingDock(
    private val ctx: Context,
    private val prefs: Prefs,
    private val onLaunch: (String) -> Unit
) {
    private val theme = PanelTheme.from(ctx, prefs)
    private var list: LinearLayout? = null
    private var strip: Array<LinearLayout>? = null
    private var dialog: AlertDialog? = null

    fun build(): View {
        val column = LinearLayout(ctx)
        column.orientation = LinearLayout.VERTICAL
        column.gravity = Gravity.CENTER_HORIZONTAL
        column.setPadding(dp(6), dp(14), dp(6), dp(14))

        // top button: app picker (grid icon)
        val grid = FrameLayout(ctx)
        val gridIcon: View = gridIcon()
        grid.addView(gridIcon, FrameLayout.LayoutParams(dp(if (theme.glass) 22 else 30), dp(if (theme.glass) 22 else 30), Gravity.CENTER))
        grid.contentDescription = ctx.getString(R.string.floating_apps_title)
        grid.setOnClickListener { showPicker() }
        PanelFx.attach(grid, prefs)
        if (theme.glass) grid.background = theme.orbBg(true, -1)
        column.addView(grid, LinearLayout.LayoutParams(dp(ICON), dp(ICON)))

        if (theme.glass) {
            // hairline between the picker and the apps, fading out at both ends
            val sep = View(ctx)
            sep.background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(lgAlpha(theme.auroraA, 0), lgAlpha(theme.auroraA, 0xB0), lgAlpha(theme.auroraB, 0))
            )
            column.addView(sep, LinearLayout.LayoutParams(dp(26), maxOf(1, dp(1))).apply { topMargin = dp(10) })
        }

        val apps = LinearLayout(ctx)
        apps.orientation = LinearLayout.VERTICAL
        apps.gravity = Gravity.CENTER_HORIZONTAL
        list = apps
        column.addView(apps, LinearLayout.LayoutParams(MATCH, WRAP))
        fillList()

        val scroll = ScrollView(ctx)
        scroll.isVerticalScrollBarEnabled = false
        scroll.overScrollMode = View.OVER_SCROLL_NEVER
        scroll.isClickable = true // swallow taps so they do not reach the scrim
        scroll.background = theme.dockBg()
        scroll.addView(column)
        return scroll
    }

    /**
     * The same apps as a wing page (currently unused): the picker button first, then one round
     * icon per app, in two rows that scroll sideways.
     */
    fun buildStrip(): View {
        val rows = arrayOf(LinearLayout(ctx), LinearLayout(ctx))
        rows.forEach { it.orientation = LinearLayout.HORIZONTAL }
        strip = rows
        val col = LinearLayout(ctx)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(4), dp(4), dp(4), dp(4))
        col.addView(rows[0], LinearLayout.LayoutParams(WRAP, WRAP))
        col.addView(rows[1], LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(6) })
        fillStrip()
        val hs = HorizontalScrollView(ctx)
        hs.isHorizontalScrollBarEnabled = false
        hs.overScrollMode = View.OVER_SCROLL_NEVER
        hs.addView(col)
        return hs
    }

    /** App picker button: the Ego+ icon (squares and a diamond), line icon in Liquid Glass, default icon otherwise. */
    private fun gridIcon(): View =
        if (theme.ego) GlassIconView(ctx, ICON_GRID_EGO, theme)
        else if (theme.glass) GlassIconView(ctx, ICON_GRID, theme).apply { tint = android.graphics.Color.WHITE }
        else ToolIconView(ctx, ICON_GRID)

    fun destroy() {
        try {
            dialog?.dismiss()
        } catch (_: Exception) {
        }
        dialog = null
        list = null
        strip = null
    }

    private fun fill() {
        fillList()
        fillStrip()
    }

    private fun fillStrip() {
        val rows = strip ?: return
        rows.forEach { it.removeAllViews() }
        val pm = ctx.packageManager
        val size = dp(STRIP_ICON)
        var n = 0
        fun add(v: View) {
            rows[n % 2].addView(v, LinearLayout.LayoutParams(size, size).apply { marginEnd = dp(8) })
            n++
        }

        val grid = FrameLayout(ctx)
        val gridIcon: View = gridIcon()
        grid.addView(gridIcon, FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER))
        grid.contentDescription = ctx.getString(R.string.floating_apps_title)
        grid.setOnClickListener { showPicker() }
        PanelFx.attach(grid, prefs)
        add(grid)

        val chosen = prefs.floatingApps.mapNotNull { pkg ->
            try {
                val info = pm.getApplicationInfo(pkg, 0)
                Triple(pkg, pm.getApplicationLabel(info).toString(), info)
            } catch (_: Exception) {
                null
            }
        }.sortedBy { it.second.lowercase(Locale.ROOT) }
        for ((pkg, label, info) in chosen) {
            val icon = ImageView(ctx)
            icon.setImageDrawable(pm.getApplicationIcon(info))
            icon.scaleType = ImageView.ScaleType.CENTER_CROP
            icon.contentDescription = label
            icon.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) {
                    o.setOval(0, 0, v.width, v.height)
                }
            }
            icon.clipToOutline = true
            icon.setOnClickListener { onLaunch(pkg) }
            PanelFx.attach(icon, prefs)
            add(icon)
        }
    }

    /** (Re)builds the round app icons below the picker button. */
    private fun fillList() {
        val box = list ?: return
        box.removeAllViews()
        val pm = ctx.packageManager
        val chosen = prefs.floatingApps.mapNotNull { pkg ->
            try {
                val info = pm.getApplicationInfo(pkg, 0)
                Triple(pkg, pm.getApplicationLabel(info).toString(), info)
            } catch (_: Exception) {
                null
            }
        }.sortedBy { it.second.lowercase(Locale.ROOT) }

        for ((pkg, label, info) in chosen) {
            val icon = ImageView(ctx)
            icon.setImageDrawable(pm.getApplicationIcon(info))
            icon.scaleType = ImageView.ScaleType.CENTER_CROP
            icon.contentDescription = label
            icon.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) {
                    o.setOval(0, 0, v.width, v.height)
                }
            }
            icon.clipToOutline = true
            if (theme.glass) icon.foreground = theme.appRing()
            icon.setOnClickListener { onLaunch(pkg) }
            PanelFx.attach(icon, prefs)
            box.addView(icon, LinearLayout.LayoutParams(dp(ICON), dp(ICON)).apply { topMargin = dp(12) })
        }
    }

    private fun showPicker() {
        val pm = ctx.packageManager
        val apps = pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0
        ).map { it.activityInfo.applicationInfo }
            .distinctBy { it.packageName }
            .filter { it.packageName != ctx.packageName }
            .sortedBy { pm.getApplicationLabel(it).toString().lowercase(Locale.ROOT) }
        val labels = apps.map { pm.getApplicationLabel(it).toString() }.toTypedArray()
        val selected = prefs.floatingApps.toMutableSet()
        val checked = BooleanArray(apps.size) { apps[it].packageName in selected }
        val d = AlertDialog.Builder(ctx)
            .setTitle(R.string.floating_apps_title)
            .setMultiChoiceItems(labels, checked) { _, which, on ->
                if (on) selected.add(apps[which].packageName) else selected.remove(apps[which].packageName)
            }
            .setPositiveButton(R.string.ok) { _, _ ->
                prefs.floatingApps = selected
                fill()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        d.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        dialog = d
        d.show()
    }

    private fun dp(v: Int) = (v * ctx.resources.displayMetrics.density).toInt()

    companion object {
        /** Width of the dock in dp, used by the overlay controller for the layout. */
        const val WIDTH_DP = 64
        private const val ICON = 48
        private const val STRIP_ICON = 40
        private const val ICON_GRID = 16
        private const val ICON_GRID_EGO = 24
        private const val MATCH = LinearLayout.LayoutParams.MATCH_PARENT
        private const val WRAP = LinearLayout.LayoutParams.WRAP_CONTENT
    }
}
