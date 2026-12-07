package android.gamespace

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Display
import android.view.Gravity
import android.app.AlertDialog
import android.text.Spannable
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/** Things the panel needs the overlay controller to do. */
interface PanelHost {
    fun close()
    fun onHudChanged()
    fun onCrosshairChanged()
    fun onFilterChanged()
    fun onKeepOnChanged()
    fun screenshot()
    fun toggleRecord()
    fun cleanRam()
    fun diagnostics()
}

/** The slide-in GameSpace panel (built with plain views so the APK has no dependencies). */
class GamePanel(
    private val ctx: Context,
    private val prefs: Prefs,
    private val mode: GameMode,
    private val host: PanelHost
) {
    private val theme = PanelTheme.from(ctx, prefs)
    private val audio = ctx.getSystemService(AudioManager::class.java)
    private val bg = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())

    private var statBar: StatBar? = null
    private var timerView: TextView? = null
    private var clockView: TextView? = null
    private var mediaPanel: MediaPanel? = null
    private var devicePanel: DevicePanel? = null

    /** A Quick Tools tile whose look follows its state (Dual Internet, microphone, Bypass Charging). */
    private class ToolTile(
        val box: LinearLayout,
        val icon: Toggleable,
        val label: TextView,
        val kind: Int,
        /** Liquid Glass: the round bead behind the glyph (the tile itself has no background). */
        val orb: View? = null
    )

    private var dualTile: ToolTile? = null
    private var micTile: ToolTile? = null
    private var bypassTile: ToolTile? = null
    private var alertTile: ToolTile? = null
    private var sniperTile: ToolTile? = null
    private var headsTile: ToolTile? = null
    private var dndTile: ToolTile? = null
    private var gestureTile: ToolTile? = null
    private var keepOnTile: ToolTile? = null
    private var performanceTile: ToolTile? = null
    private var invertTile: ToolTile? = null
    private var simTile: ToolTile? = null
    private var touchTile: ToolTile? = null
    private var bypassBadge: View? = null
    private var glassHero: GlassHero? = null

    /** Quick Tools per row: 4, or 5 in the wide single column of Liquid Glass. */
    private var toolsPerRow = 4
    private var batteryReceiver: BroadcastReceiver? = null
    private val bypassListener: () -> Unit = { refreshBypass() }
    private val timeFmt = android.text.format.DateFormat.getTimeFormat(ctx)
    private var gameName = ""

    /** Package of the game this panel belongs to (null = no game, only the global mode is edited). */
    private var gamePkg: String? = null

    /** Everything that shows the performance mode (chips, segmented control, tile, caption) repaints through these. */
    private val perfSyncs = ArrayList<(Int) -> Unit>()
    private var startTime = 0L
    private var alive = true

    /** Small version of the widgets for wing panels. */
    private var compact = false

    private val ringerModes = intArrayOf(
        AudioManager.RINGER_MODE_NORMAL,
        AudioManager.RINGER_MODE_VIBRATE,
        AudioManager.RINGER_MODE_SILENT
    )

    private val timerTick = object : Runnable {
        override fun run() {
            updateTimer()
            if (alive) ui.postDelayed(this, 1000)
        }
    }

    // ================================================================ build

    fun build(game: String?, startTime: Long, twoCol: Boolean, cols: Int = if (twoCol) 2 else 1): View {
        this.startTime = startTime
        gamePkg = game
        gameName = if (game == null) "" else try {
            val pm = ctx.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(game, 0)).toString()
        } catch (e: Exception) {
            game
        }
        if (theme.ego) return buildEgo(cols)
        if (theme.glass) return buildGlass(twoCol)

        val root = LinearLayout(ctx)
        root.orientation = LinearLayout.VERTICAL
        root.isClickable = true // swallow taps so they do not reach the scrim
        if (theme.glass) root.setPadding(dp(16), dp(14), dp(16), dp(14))
        else root.setPadding(dp(14), dp(12), dp(14), dp(12))
        root.background = theme.panelBg()

        // ---- header
        val header = LinearLayout(ctx)
        header.orientation = LinearLayout.HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL

        val titles = LinearLayout(ctx)
        titles.orientation = LinearLayout.VERTICAL
        val title: TextView
        if (theme.glass) {
            title = tv(theme.title(ctx.getString(R.string.gs_title)), 21f, theme.text, true)
            title.typeface = theme.font(700)
        } else {
            title = tv(ctx.getString(R.string.gs_title), 18f, GS.ACCENT, true)
            title.letterSpacing = 0.15f
            title.setTypeface(title.typeface, Typeface.BOLD_ITALIC)
        }
        val sub = tv("", 11f, theme.text2)
        timerView = sub
        titles.addView(title)
        titles.addView(sub)
        header.addView(titles, LinearLayout.LayoutParams(0, WRAP, 1f))

        // Bypass Charging indicator, only visible while bypass really works (next to the info button)
        val badge: View = if (theme.glass) {
            GlassIconView(ctx, 5, theme).apply {
                tint = theme.green
                active = true
            }
        } else {
            ToolIconView(ctx, 5).apply { active = true }
        }
        badge.visibility = View.GONE
        badge.setOnClickListener { toast(R.string.bypass_active_hint) }
        header.addView(badge, LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginStart = dp(6) })
        bypassBadge = badge

        val info: View
        if (theme.glass) {
            info = GlassIconView(ctx, 20, theme).apply { tint = theme.text2 }
            header.addView(info, LinearLayout.LayoutParams(dp(26), dp(26)).apply { marginStart = dp(10) })
        } else {
            val t = tv("ⓘ", 20f, GS.TEXT2)
            t.setPadding(dp(10), dp(4), dp(6), dp(4))
            header.addView(t)
            info = t
        }

        val clock = tv("", 15f, theme.text, true)
        clock.setPadding(dp(6), dp(4), dp(2), dp(4))
        clockView = clock
        header.addView(clock)

        val close: View
        if (theme.glass) {
            close = GlassIconView(ctx, 21, theme).apply { tint = theme.text2 }
            header.addView(close, LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginStart = dp(8) })
        } else {
            val t = tv("✕", 18f, GS.TEXT2)
            t.setPadding(dp(10), dp(4), dp(4), dp(4))
            header.addView(t)
            close = t
        }
        close.setOnClickListener { host.close() }
        PanelFx.attach(close, prefs)
        root.addView(header)

        // ---- info text (toggled by the ⓘ button)
        val infoBox = tv(ctx.getString(R.string.info_body), 12f, theme.text)
        infoBox.setPadding(dp(12), dp(10), dp(12), dp(10))
        infoBox.visibility = View.GONE
        infoBox.background = theme.infoBg()
        root.addView(infoBox, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(8) })
        PanelFx.attach(info, prefs)
        info.setOnClickListener {
            infoBox.visibility = if (infoBox.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
        updateTimer()
        ui.postDelayed(timerTick, 1000)

        // ---- body
        val left = column()
        left.addView(statsCard())
        left.addView(performanceCard())
        left.addView(toolsCard())

        val right = column()
        right.addView(displayCard())
        right.addView(crosshairCard())

        val body: LinearLayout
        if (twoCol) {
            body = LinearLayout(ctx)
            body.orientation = LinearLayout.HORIZONTAL
            body.addView(left, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginEnd = dp(5) })
            body.addView(right, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = dp(5) })
        } else {
            body = column()
            body.addView(left)
            body.addView(right)
        }

        val scroll = ScrollView(ctx)
        scroll.isVerticalScrollBarEnabled = false
        scroll.overScrollMode = View.OVER_SCROLL_NEVER
        val media = MediaPanel(ctx, prefs, theme)
        mediaPanel = media
        val wrapper = column()
        val device = DevicePanel(ctx, theme)
        devicePanel = device
        wrapper.addView(device.build())
        wrapper.addView(body)
        wrapper.addView(card(ctx.getString(R.string.sec_media), media.build()))
        scroll.addView(wrapper)
        root.addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f).apply { topMargin = dp(10) })

        hookBypass()
        return root
    }

    // ================================================================ Liquid Glass

    /**
     * The Liquid Glass panel: no big sheet, a stack of floating glass islands. A header capsule on
     * top (it stays), below it a scrolling stack: hero (device, FPS, rings), two glass sliders,
     * Quick Tools as glass orbs, media, refresh rate, display filter, crosshair. Two columns when
     * there is room. The islands glide in one after the other.
     */
    private fun buildGlass(twoCol: Boolean): View {
        toolsPerRow = if (twoCol) 4 else 5
        val root = LinearLayout(ctx)
        root.orientation = LinearLayout.VERTICAL
        root.isClickable = true // swallow taps so they do not reach the scrim

        // ---- header capsule
        val header = LinearLayout(ctx)
        header.orientation = LinearLayout.HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        header.setPadding(dp(18), dp(8), dp(10), dp(8))
        header.background = theme.islandBg(32)
        header.addView(PulseDot(ctx, theme.green), LinearLayout.LayoutParams(dp(14), dp(14)).apply { marginEnd = dp(10) })

        val titles = column()
        val title = tv(theme.title(ctx.getString(R.string.gs_title)), 17f, theme.text, true)
        title.typeface = theme.font(700)
        title.letterSpacing = -0.01f
        title.post {
            val w = title.paint.measureText(title.text.toString())
            if (w > 0f) {
                title.paint.shader = LinearGradient(
                    0f, 0f, w, 0f, intArrayOf(theme.text, theme.auroraA, theme.auroraB),
                    floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
                )
                title.invalidate()
            }
        }
        val sub = tv("", 10.5f, theme.text2)
        sub.maxLines = 1
        sub.ellipsize = android.text.TextUtils.TruncateAt.END
        timerView = sub
        titles.addView(title)
        titles.addView(sub)
        header.addView(titles, LinearLayout.LayoutParams(0, WRAP, 1f))

        val badge = GlassIconView(ctx, 5, theme).apply {
            tint = theme.green
            active = true
        }
        badge.visibility = View.GONE
        badge.setOnClickListener { toast(R.string.bypass_active_hint) }
        header.addView(badge, LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(6) })
        bypassBadge = badge

        val clock = tv("", 14f, theme.text, true)
        clock.setPadding(dp(4), 0, dp(10), 0)
        clockView = clock
        header.addView(clock)

        val infoBtn = orbButton(25, 36)
        val closeBtn = orbButton(26, 36)
        header.addView(infoBtn, LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(6) })
        header.addView(closeBtn, LinearLayout.LayoutParams(dp(36), dp(36)))
        closeBtn.setOnClickListener { host.close() }
        root.addView(header, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(10) })

        // ---- info text (toggled by the info orb)
        val infoBox = tv(ctx.getString(R.string.info_body), 12f, theme.text)
        infoBox.setPadding(dp(16), dp(12), dp(16), dp(12))
        infoBox.visibility = View.GONE
        infoBox.background = theme.infoBg()
        root.addView(infoBox, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(10) })
        infoBtn.setOnClickListener {
            infoBox.visibility = if (infoBox.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
        updateTimer()
        ui.postDelayed(timerTick, 1000)

        // ---- islands
        val hero = GlassHero(ctx, theme)
        glassHero = hero
        val heroView = hero.build()
        val media = MediaPanel(ctx, prefs, theme)
        mediaPanel = media
        val mediaCard = card(ctx.getString(R.string.sec_media), media.build())
        (mediaCard.background as? LiquidDrawable)?.let { glow ->
            media.onAmbient = { colour -> glow.setBloom(colour) }
        }
        val sliders = glassSliderRow()
        val tools = toolsCard()
        val perf = performanceCard()
        val filter = filterCard()
        val aim = crosshairCard()

        val islands = ArrayList<View>()
        val body: LinearLayout
        if (twoCol) {
            body = LinearLayout(ctx)
            body.orientation = LinearLayout.HORIZONTAL
            val left = column()
            val right = column()
            for (v in listOf<View>(heroView, tools, mediaCard)) {
                left.addView(v)
                islands.add(v)
            }
            for (v in listOf<View>(sliders, perf, filter, aim)) {
                right.addView(v)
                islands.add(v)
            }
            body.addView(left, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginEnd = dp(5) })
            body.addView(right, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = dp(5) })
        } else {
            body = column()
            for (v in listOf<View>(heroView, sliders, tools, mediaCard, perf, filter, aim)) {
                body.addView(v)
                islands.add(v)
            }
        }

        // the islands glide in one after the other
        islands.forEachIndexed { idx, v ->
            v.alpha = 0f
            v.translationY = dp(16).toFloat()
            v.animate().alpha(1f).translationY(0f)
                .setStartDelay(70L + idx * 55L).setDuration(340)
                .setInterpolator(android.view.animation.DecelerateInterpolator(1.6f)).start()
        }

        val scroll = ScrollView(ctx)
        scroll.isVerticalScrollBarEnabled = false
        scroll.overScrollMode = View.OVER_SCROLL_NEVER
        scroll.setVerticalFadingEdgeEnabled(true)
        scroll.setFadingEdgeLength(dp(22))
        scroll.clipToPadding = false
        scroll.setPadding(0, 0, 0, dp(6))
        scroll.addView(body)
        root.addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))

        hookBypass()
        return root
    }

    /** Round glass button of the Liquid Glass header (info, close). */
    private fun orbButton(kind: Int, sizeDp: Int): FrameLayout {
        val f = FrameLayout(ctx)
        f.background = theme.orbBg(false, -1)
        val ic = GlassIconView(ctx, kind, theme).apply { tint = theme.text }
        f.addView(ic, FrameLayout.LayoutParams(dp(sizeDp / 2), dp(sizeDp / 2), Gravity.CENTER))
        PanelFx.attach(f, prefs)
        return f
    }

    /** Volume and brightness as two fat glass capsules side by side. */
    private fun glassSliderRow(): View {
        val maxVol = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val curVol = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        val row = LinearLayout(ctx)
        row.orientation = LinearLayout.HORIZONTAL
        val vol = GlassSlider(ctx, theme, 23, 0, maxVol, curVol) {
            try { audio.setStreamVolume(AudioManager.STREAM_MUSIC, it, 0) } catch (_: Exception) { }
        }
        vol.contentDescription = ctx.getString(R.string.volume)
        val bright = GlassSlider(ctx, theme, 22, 1, 255, currentBrightness()) { setBrightness(it) }
        bright.contentDescription = ctx.getString(R.string.brightness)
        row.addView(vol, LinearLayout.LayoutParams(0, dp(54), 1f).apply { marginEnd = dp(5) })
        row.addView(bright, LinearLayout.LayoutParams(0, dp(54), 1f).apply { marginStart = dp(5) })
        row.layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(10) }
        return row
    }

    /** Small caps heading of a Liquid Glass island, with a dot in the aurora colours. */
    private fun eyebrow(title: String): View {
        val row = LinearLayout(ctx)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(0, 0, 0, dp(10))
        val dot = View(ctx)
        dot.background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR, intArrayOf(theme.auroraA, theme.auroraB)
        ).apply { shape = GradientDrawable.OVAL }
        row.addView(dot, LinearLayout.LayoutParams(dp(6), dp(6)).apply { marginEnd = dp(8) })
        val t = tv(title.uppercase(), 10f, theme.text2, true)
        t.letterSpacing = 0.16f
        row.addView(t)
        return row
    }

    // ================================================================ Ego+

    /**
     * The Ego+ panel: one wide card. Header = brightness slider | title, clock, info, close | volume
     * slider. Below it the same cards as the other themes in one, two or three columns (by width),
     * in a scroll view so a short screen can still reach everything. The card is as tall as its
     * content and never taller than the screen.
     */
    private fun buildEgo(cols: Int): View {
        val root = MaxHeightColumn(ctx, ctx.resources.displayMetrics.heightPixels - dp(24))
        root.isClickable = true // swallow taps so they do not reach the scrim
        root.setPadding(dp(18), dp(12), dp(18), dp(14))
        root.background = theme.panelBg()

        // ---- header
        val maxVol = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val curVol = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        val header = LinearLayout(ctx)
        header.orientation = LinearLayout.HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        header.addView(
            egoSlider(22, R.string.brightness, 1, 255, currentBrightness()) { setBrightness(it) },
            LinearLayout.LayoutParams(0, WRAP, 1f)
        )

        val center = LinearLayout(ctx)
        center.orientation = LinearLayout.HORIZONTAL
        center.gravity = Gravity.CENTER_VERTICAL
        center.setPadding(dp(14), 0, dp(14), 0)

        val titles = column()
        val title = TextView(ctx)
        val name = SpannableString(EGO_TITLE)
        name.setSpan(
            ForegroundColorSpan(GS.RED), EGO_TITLE.length - 1, EGO_TITLE.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        title.text = name
        title.textSize = 21f
        title.setTextColor(theme.text)
        title.typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD_ITALIC)
        title.letterSpacing = 0.12f
        title.maxLines = 1
        val sub = tv("", 10f, theme.text2)
        sub.maxLines = 1
        sub.ellipsize = android.text.TextUtils.TruncateAt.END
        timerView = sub
        titles.addView(title)
        titles.addView(sub)
        center.addView(titles, LinearLayout.LayoutParams(WRAP, WRAP))

        val badge = GlassIconView(ctx, 5, theme).apply {
            tint = theme.green
            active = true
        }
        badge.visibility = View.GONE
        badge.setOnClickListener { toast(R.string.bypass_active_hint) }
        center.addView(badge, LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginStart = dp(10) })
        bypassBadge = badge

        val clock = tv("", 14f, theme.text, true)
        clock.setPadding(dp(10), dp(4), dp(2), dp(4))
        clockView = clock
        center.addView(clock)

        val info = GlassIconView(ctx, 20, theme).apply { tint = theme.text2 }
        center.addView(info, LinearLayout.LayoutParams(dp(26), dp(26)).apply { marginStart = dp(8) })
        val close = GlassIconView(ctx, 21, theme).apply { tint = theme.text2 }
        close.setOnClickListener { host.close() }
        PanelFx.attach(close, prefs)
        center.addView(close, LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginStart = dp(6) })
        header.addView(center, LinearLayout.LayoutParams(WRAP, WRAP))

        header.addView(
            egoSlider(23, R.string.volume, 0, maxVol, curVol) {
                try { audio.setStreamVolume(AudioManager.STREAM_MUSIC, it, 0) } catch (_: Exception) { }
            },
            LinearLayout.LayoutParams(0, WRAP, 1f)
        )
        root.addView(header)

        // ---- info text (toggled by the info button)
        val infoBox = tv(ctx.getString(R.string.info_body), 12f, theme.text)
        infoBox.setPadding(dp(12), dp(10), dp(12), dp(10))
        infoBox.visibility = View.GONE
        infoBox.background = theme.infoBg()
        root.addView(infoBox, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(8) })
        PanelFx.attach(info, prefs)
        info.setOnClickListener {
            infoBox.visibility = if (infoBox.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
        updateTimer()
        ui.postDelayed(timerTick, 1000)

        // thin neon divider
        val line = View(ctx)
        line.background = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(0x00FF2D3F, 0x99FF2D3F.toInt(), 0x99B43CFF.toInt(), 0x00B43CFF)
        )
        root.addView(line, LinearLayout.LayoutParams(MATCH, maxOf(1, dp(1))).apply {
            topMargin = dp(8)
            bottomMargin = dp(10)
        })

        // ---- body
        val device = DevicePanel(ctx, theme)
        devicePanel = device
        val media = MediaPanel(ctx, prefs, theme)
        mediaPanel = media
        val deviceCard = device.build()
        val stats = statsCard()
        val tools = toolsCard()
        val perf = performanceCard()
        val filter = filterCard()
        val aim = crosshairCard()
        val mediaCard = card(ctx.getString(R.string.sec_media), media.build())

        val groups: List<List<View>> = when {
            cols >= 3 -> listOf(listOf(deviceCard, stats, mediaCard), listOf(tools, perf), listOf(filter, aim))
            cols == 2 -> listOf(listOf(deviceCard, stats, tools, perf), listOf(filter, aim, mediaCard))
            else -> listOf(listOf(deviceCard, stats, tools, perf, filter, aim, mediaCard))
        }
        val weights = if (groups.size >= 3) floatArrayOf(1.1f, 1.1f, 1f) else FloatArray(groups.size) { 1f }
        val body = LinearLayout(ctx)
        body.orientation = LinearLayout.HORIZONTAL
        groups.forEachIndexed { gi, views ->
            val c = column()
            for (v in views) c.addView(v)
            val lp = if (groups.size == 1) LinearLayout.LayoutParams(MATCH, WRAP)
            else LinearLayout.LayoutParams(0, WRAP, weights[gi])
            if (gi > 0) lp.marginStart = dp(5)
            if (gi < groups.size - 1) lp.marginEnd = dp(5)
            body.addView(c, lp)
        }

        val scroll = ScrollView(ctx)
        scroll.isVerticalScrollBarEnabled = false
        scroll.overScrollMode = View.OVER_SCROLL_NEVER
        scroll.addView(body)
        root.addView(scroll, LinearLayout.LayoutParams(MATCH, WRAP))

        hookBypass()
        return root
    }

    /** Icon + slider for the Ego+ header (brightness, volume). */
    private fun egoSlider(iconKind: Int, desc: Int, lo: Int, hi: Int, value: Int, onChange: (Int) -> Unit): View {
        val row = LinearLayout(ctx)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        val icon = GlassIconView(ctx, iconKind, theme).apply {
            tint = theme.text2
            contentDescription = ctx.getString(desc)
        }
        row.addView(icon, LinearLayout.LayoutParams(dp(22), dp(22)))
        row.addView(percentSlider(lo, hi, value, 26, 10.5f, onChange), LinearLayout.LayoutParams(0, dp(34), 1f))
        return row
    }

    /** Display filter chips in a card of their own (Ego+; volume and brightness live in the header). */
    private fun filterCard(): View {
        val names = Filters.ALL.map { ctx.getString(it.nameRes) }
        val sel = Filters.ALL.indexOfFirst { it.id == prefs.filter }.coerceAtLeast(0)
        return card(
            ctx.getString(R.string.filter_title).uppercase(),
            chips(names, sel, true) { i ->
                prefs.filter = Filters.ALL[i].id
                host.onFilterChanged()
            }
        )
    }

    /**
     * One page of a wing panel (currently unused, kept for a future panel). The widgets are the same as in the
     * normal panel, only smaller: [WING_TOOLS] = all Quick Tools as a two-row strip you swipe sideways,
     * [WING_PERF] = live stats + refresh rate, [WING_DISPLAY] = volume, brightness and filters,
     * [WING_MEDIA] = the media player, [WING_AIM] = crosshair, [WING_SYSTEM] = device card, info
     * text and diagnostics.
     */
    fun buildWing(kind: Int, game: String?, startTime: Long): View {
        compact = true
        this.startTime = startTime
        gameName = if (game == null) "" else try {
            val pm = ctx.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(game, 0)).toString()
        } catch (e: Exception) {
            game
        }

        val col = column()
        when (kind) {
            WING_TOOLS -> col.addView(toolsCard())
            WING_PERF -> {
                col.addView(statsCard())
                col.addView(performanceCard())
            }
            WING_DISPLAY -> col.addView(displayCard())
            WING_AIM -> col.addView(crosshairCard())
            WING_SYSTEM -> {
                val device = DevicePanel(ctx, theme)
                devicePanel = device
                col.addView(device.build())
                val diag = tv(ctx.getString(R.string.panel_diag), 12f, GS.ACCENT, true).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, dp(6), 0, dp(6))
                    setOnClickListener { host.diagnostics() }
                    PanelFx.attach(this, prefs, 0.94f)
                }
                col.addView(card(null, tv(ctx.getString(R.string.info_body), 11f, theme.text), diag))
            }
            else -> {
                val media = MediaPanel(ctx, prefs, theme, compact = true)
                mediaPanel = media
                col.addView(media.build())
            }
        }
        col.setPadding(dp(2), dp(2), dp(2), dp(2))

        val scroll = ScrollView(ctx)
        scroll.isVerticalScrollBarEnabled = false
        scroll.overScrollMode = View.OVER_SCROLL_NEVER
        scroll.addView(col)

        updateTimer()
        ui.postDelayed(timerTick, 1000)
        hookBypass()
        return scroll
    }

    /** Bypass Charging: follow the system quick tile and the battery status. */
    private fun hookBypass() {
        BypassCharging.listeners.add(bypassListener)
        val rcv = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) {
                refreshBypass(i)
            }
        }
        batteryReceiver = rcv
        try {
            refreshBypass(ctx.registerReceiver(rcv, IntentFilter(Intent.ACTION_BATTERY_CHANGED)))
        } catch (_: Exception) {
            batteryReceiver = null
        }
    }

    fun updateStats(s: Stats) {
        statBar?.bind(s)
        devicePanel?.update(s)
        glassHero?.update(s)
    }

    fun destroy() {
        alive = false
        BypassCharging.listeners.remove(bypassListener)
        batteryReceiver?.let {
            try {
                ctx.unregisterReceiver(it)
            } catch (_: Exception) {
            }
        }
        batteryReceiver = null
        ui.removeCallbacksAndMessages(null)
        bg.shutdown()
    }

    private fun updateTimer() {
        clockView?.text = timeFmt.format(java.util.Date())
        mediaPanel?.refresh()
        val t = (SystemClock.elapsedRealtime() - startTime) / 1000
        val clock = String.format(Locale.US, "%02d:%02d:%02d", t / 3600, (t % 3600) / 60, t % 60)
        timerView?.text = if (gameName.isNotEmpty()) "$gameName · $clock" else clock
    }

    // ================================================================ cards

    private fun statsCard(): View {
        val bar = StatBar(ctx, STAT_LABELS, compact = false, weighted = true, theme = theme)
        statBar = bar
        return card(null, bar.view)
    }

    private fun performanceCard(): View {
        // ---- performance mode (root): ROM default / Eco / Balance / Perf+
        val modes = PerfModes.ALL
        val modeLabels = modes.map { ctx.getString(PerfModes.labelRes(it)) }
        val current = prefs.effectivePerf(gamePkg)
        val caption = tv(ctx.getString(PerfModes.descRes(current)), 10.5f, theme.text2).apply {
            setPadding(0, dp(2), 0, dp(4))
        }
        perfSyncs.add { m -> caption.setText(PerfModes.descRes(m)) }
        val pickMode: (Int) -> Unit = { i -> setPerfMode(modes[i]) }
        val modePicker: View = if (theme.glass) {
            val seg = GlassSegmented(ctx, theme, modeLabels, current, pickMode)
            perfSyncs.add { m -> seg.select(m) }
            seg
        } else {
            chips(modeLabels, current, false, { setSel -> perfSyncs.add { m -> setSel(m) } }, pickMode)
        }

        // ---- refresh rate
        val rates = supportedRates()
        val labels = ArrayList<String>()
        labels.add(ctx.getString(R.string.rate_auto))
        rates.forEach { labels.add("$it Hz") }
        val sel = if (prefs.refreshHz == 0) 0 else (rates.indexOf(prefs.refreshHz) + 1).coerceAtLeast(0)

        val pick: (Int) -> Unit = { i ->
            if (i == 0) {
                prefs.refreshHz = 0
                mode.restoreRefresh()
            } else {
                prefs.refreshHz = rates[i - 1]
                mode.setRefreshRate(rates[i - 1])
            }
        }
        return card(
            ctx.getString(R.string.sec_performance),
            label(ctx.getString(if (gamePkg != null) R.string.perf_mode_game else R.string.perf_mode)),
            modePicker,
            caption,
            label(ctx.getString(R.string.refresh_rate)),
            if (theme.glass) GlassSegmented(ctx, theme, labels, sel, pick) else chips(labels, sel, labels.size > 4, null, pick)
        )
    }

    /**
     * The user picked a performance mode (chips, segmented control or the Quick Tools tile).
     * Inside a game it becomes that game's own profile and is applied at once; without a game
     * it only changes the global mode, which every game without a profile of its own uses.
     */
    private fun setPerfMode(m: Int) {
        val pkg = gamePkg
        if (pkg != null) prefs.setPerfProfile(pkg, m) else prefs.perfMode = m
        syncPerf(m)
        if (pkg == null) return
        performanceTile?.box?.alpha = 0.5f
        mode.applyPerf(m) { r ->
            ui.post {
                if (!alive) return@post
                performanceTile?.box?.alpha = 1f
                if (m != PerfModes.DEFAULT && !r.supported) {
                    toast(if (r.ok) R.string.toast_perf_unsupported else R.string.toast_perf_noroot)
                } else {
                    Toast.makeText(
                        ctx,
                        ctx.getString(R.string.toast_perf_set, ctx.getString(PerfModes.longLabelRes(m))),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    /** Repaint every control that shows the performance mode. */
    private fun syncPerf(m: Int) {
        for (f in perfSyncs) f(m)
        performanceTile?.let {
            it.label.text = perfTileLabel(m)
            paintTile(it, m != PerfModes.DEFAULT)
        }
    }

    private fun perfTileLabel(m: Int): String =
        ctx.getString(R.string.tool_perf_fmt, ctx.getString(PerfModes.labelRes(m)))

    private fun toolsCard(): View {
        val rows = ArrayList<LinearLayout>()
        var row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        rows.add(row)

        val wingTiles = ArrayList<View>()

        // every tile is built, but only the ones the user left on are placed, in the user's order
        // (Settings > Panel > Quick Tools); see QuickTools
        val built = HashMap<Int, View>()

        fun tile(kind: Int, label: String, active: Boolean = false, onClick: () -> Unit): ToolTile {
            val col = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                if (compact) setPadding(dp(2), dp(5), dp(2), dp(3))
                else if (theme.ego) setPadding(dp(2), dp(6), dp(2), dp(5))
                else if (theme.glass) setPadding(dp(1), dp(2), dp(1), dp(4))
                else setPadding(dp(2), dp(8), dp(2), dp(6))
            }
            val icon: View = if (theme.rich) GlassIconView(ctx, kind, theme) else ToolIconView(ctx, kind)
            val iconSize = if (compact) 20 else if (theme.ego) 22 else if (theme.glass) 24 else 24
            var orbFrame: FrameLayout? = null
            if (theme.glass && !compact) {
                // Liquid Glass: the glyph sits on a round glass bead; the bead lights up when the tool is on
                val frame = FrameLayout(ctx)
                frame.addView(icon, FrameLayout.LayoutParams(dp(iconSize), dp(iconSize), Gravity.CENTER))
                col.addView(frame, LinearLayout.LayoutParams(dp(54), dp(54)))
                orbFrame = frame
            } else {
                col.addView(icon, LinearLayout.LayoutParams(dp(iconSize), dp(iconSize)))
            }
            val text = tv(label, if (compact) 8f else if (theme.ego) 9.5f else if (theme.glass) 9.5f else 9f, theme.text, false).apply {
                gravity = Gravity.CENTER
                maxLines = 2
                minLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(0, dp(if (compact) 2 else if (theme.glass) 1 else 4), 0, 0)
                if (theme.rich) typeface = theme.font(500)
            }
            col.addView(text, LinearLayout.LayoutParams(MATCH, WRAP))
            col.setOnClickListener { onClick() }
            PanelFx.attach(col, prefs)
            built[kind] = col
            val result = ToolTile(col, icon as Toggleable, text, kind, orbFrame)
            paintTile(result, active)
            return result
        }

        // Order: Alert, heads-up, bypass, clean RAM, color inversion, DND, dual, gesture,
        // keep screen on, microphone, performance, record, screenshot, sniper scope, SIM options.
        val alert = tile(6, alertLabel()) {
            val current = ringerModes.indexOf(audio.ringerMode).coerceAtLeast(0)
            mode.setRinger(ringerModes[(current + 1) % ringerModes.size])
            refreshAlert()
        }
        alertTile = alert
        refreshAlert()

        var heads: ToolTile? = null
        heads = tile(9, ctx.getString(R.string.tool_heads_up), prefs.blockHeadsUp) {
            prefs.blockHeadsUp = !prefs.blockHeadsUp
            mode.setHeadsUp(prefs.blockHeadsUp)
            heads?.let { paintTile(it, prefs.blockHeadsUp) }
        }
        headsTile = heads
        val bypass = tile(5, ctx.getString(R.string.tool_bypass), prefs.bypassOn) {
            if (!BypassCharging.busy) {
                bypassTile?.box?.alpha = 0.5f
                BypassCharging.toggle(ctx) { r -> if (alive) onBypassResult(r) }
            }
        }
        bypassTile = bypass
        paintTile(bypass, prefs.bypassOn)
        tile(2, ctx.getString(R.string.tool_clean)) { host.cleanRam() }

        var invert: ToolTile? = null
        invert = tile(14, ctx.getString(R.string.tool_invert), mode.isInverted()) {
            val want = !mode.isInverted()
            mode.setInverted(want) { ok -> ui.post {
                if (alive) {
                    invert?.let { paintTile(it, mode.isInverted()) }
                    toast(if (!ok) R.string.toast_invert_fail else if (want) R.string.toast_invert_on else R.string.toast_invert_off)
                }
            } }
        }
        invertTile = invert

        var dnd: ToolTile? = null
        dnd = tile(10, ctx.getString(R.string.tool_dnd), prefs.dnd) {
            prefs.dnd = !prefs.dnd
            mode.setDnd(prefs.dnd)
            dnd?.let { paintTile(it, prefs.dnd) }
        }
        dndTile = dnd
        var dual: ToolTile? = null
        dual = tile(3, ctx.getString(R.string.tool_dual), mode.isDualInternet()) {
            val want = !mode.isDualInternet()
            mode.setDualInternet(want) { ok -> ui.post {
                if (alive) {
                    dual?.let { paintTile(it, mode.isDualInternet()) }
                    toast(if (!ok) R.string.toast_dual_fail else if (want) R.string.toast_dual_on else R.string.toast_dual_off)
                }
            } }
        }
        dualTile = dual
        var gesture: ToolTile? = null
        gesture = tile(11, ctx.getString(R.string.tool_gesture), prefs.gestureGuard) {
            prefs.gestureGuard = !prefs.gestureGuard
            mode.setGestureGuard(prefs.gestureGuard)
            gesture?.let { paintTile(it, prefs.gestureGuard) }
        }
        gestureTile = gesture
        var keepOn: ToolTile? = null
        keepOn = tile(12, ctx.getString(R.string.tool_keep_on), prefs.keepOn) {
            prefs.keepOn = !prefs.keepOn
            host.onKeepOnChanged()
            keepOn?.let { paintTile(it, prefs.keepOn) }
        }
        keepOnTile = keepOn

        val mic = tile(4, micLabel(), mode.isMicMuted()) {
            val ok = mode.setMicMuted(!mode.isMicMuted())
            refreshMic()
            if (!ok) toast(R.string.toast_mic_fail)
        }
        micTile = mic
        refreshMic()
        var performance: ToolTile? = null
        // tap = next mode (ROM default -> Eco -> Balance -> Perf+ -> ROM default)
        performance = tile(
            13, perfTileLabel(prefs.effectivePerf(gamePkg)), prefs.effectivePerf(gamePkg) != PerfModes.DEFAULT
        ) {
            setPerfMode((prefs.effectivePerf(gamePkg) + 1) % PerfModes.ALL.size)
        }
        performanceTile = performance
        val rec = tile(1, ctx.getString(R.string.tool_record)) { host.toggleRecord() }
        bg.execute {
            val recording = !Root.run("pidof screenrecord").isNullOrBlank()
            ui.post { if (alive) paintTile(rec, recording) }
        }
        tile(0, ctx.getString(R.string.panel_screenshot)) { host.screenshot() }
        lateinit var sniper: ToolTile
        sniper = tile(7, ctx.getString(R.string.tool_sniper), SniperScope.isOn()) {
            val on = SniperScope.toggle(ctx)
            if (on == null) toast(R.string.sniper_accessibility_needed)
            else {
                paintTile(sniper, on)
                toast(if (on) R.string.sniper_scope_on else R.string.sniper_scope_off)
            }
        }
        sniperTile = sniper
        simTile = tile(15, simLabel(), prefs.simMode != 0) { showSimDialog() }
        // touch sampling rate: only on a phone whose touch controller GameSpace can drive (see TouchRate)
        TouchRate.cached(prefs)?.takeIf { it.supported }?.let { caps ->
            touchTile = tile(17, touchTileLabel(), TouchRate.effective(prefs) != TouchRate.DEFAULT) { cycleTouch(caps) }
        }

        for (kind in QuickTools.visible(prefs)) {
            val v = built[kind] ?: continue
            if (compact) {
                wingTiles.add(v)
            } else {
                if (row.childCount == toolsPerRow) {
                    row = LinearLayout(ctx).apply {
                        orientation = LinearLayout.HORIZONTAL
                        setPadding(0, dp(6), 0, 0)
                    }
                    rows.add(row)
                }
                row.addView(v, LinearLayout.LayoutParams(0, WRAP, 1f).apply {
                    marginEnd = if (theme.glass) 0 else dp(5)
                })
            }
        }

        if (compact) return wingGrid(wingTiles)

        val diag = tv(ctx.getString(R.string.panel_diag), 11f, theme.text2).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, dp(2))
            setOnClickListener { host.diagnostics() }
            PanelFx.attach(this, prefs, 0.94f)
            if (theme.glass) {
                // a quiet glass pill instead of a bare text link
                setPadding(dp(14), dp(9), dp(14), dp(9))
                background = theme.chipBg(false)
                layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(12) }
            }
        }
        return card(ctx.getString(R.string.sec_tools), *rows.toTypedArray(), diag)
    }

    /** Quick Tools in a wing: two rows of tiles that scroll sideways (column by column). */
    private fun wingGrid(tiles: List<View>): View {
        val rows = List(2) { LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL } }
        tiles.forEachIndexed { i, v ->
            rows[i % 2].addView(v, LinearLayout.LayoutParams(dp(54), WRAP).apply { marginEnd = dp(4) })
        }
        val col = column()
        rows.forEachIndexed { i, r ->
            col.addView(r, LinearLayout.LayoutParams(WRAP, WRAP).apply { if (i > 0) topMargin = dp(4) })
        }
        val hs = HorizontalScrollView(ctx)
        hs.isHorizontalScrollBarEnabled = false
        hs.overScrollMode = View.OVER_SCROLL_NEVER
        hs.addView(col)
        return hs
    }

    /** Highlighted background + icon "on" look while a tool is switched on (mic: muted). */
    private fun paintTile(t: ToolTile, active: Boolean) {
        t.icon.active = active
        val orb = t.orb
        if (theme.glass && orb != null) {
            // Liquid Glass: only the bead is drawn, lit with the tool's colour while the tool is on
            t.box.background = null
            orb.background = theme.orbBg(active, t.kind)
            (t.icon as? GlassIconView)?.tint = if (active) theme.onAccent else theme.text
            t.label.setTextColor(if (active) theme.text else theme.text2)
            return
        }
        t.box.background = theme.tileBg(active, theme.tone(t.kind))
        if (theme.rich) {
            // Liquid Glass: a lit tile is a coloured glass pill with a white glyph
            val fg = if (active) theme.onAccent else theme.text
            (t.icon as? GlassIconView)?.tint = fg
            t.label.setTextColor(fg)
        }
    }

    private fun micLabel() =
        ctx.getString(if (mode.isMicMuted()) R.string.tool_mic_off else R.string.tool_mic_on)

    private fun refreshMic() {
        val t = micTile ?: return
        val muted = mode.isMicMuted()
        t.label.text = micLabel()
        paintTile(t, muted)
    }

    // ---------------------------------------------------------- touch sampling rate

    private fun touchTileLabel(): String =
        ctx.getString(R.string.tool_touch_fmt, ctx.getString(TouchRate.shortRes(TouchRate.effective(prefs))))

    /** Tap = next rate this phone offers (ROM default, then the supported ones, then back to default). */
    private fun cycleTouch(caps: TouchRate.Caps) {
        val tile = touchTile ?: return
        val list = caps.presets
        val next = list[(list.indexOf(TouchRate.effective(prefs)) + 1) % list.size]
        val previous = prefs.touchRate
        prefs.touchRate = next
        tile.label.text = touchTileLabel()
        paintTile(tile, next != TouchRate.DEFAULT)
        tile.box.alpha = 0.5f
        mode.applyTouch { r ->
            ui.post {
                if (!alive) return@post
                tile.box.alpha = 1f
                if (!r.ok) {
                    // refused: show the rate that is really in use again
                    prefs.touchRate = previous
                    tile.label.text = touchTileLabel()
                    paintTile(tile, TouchRate.effective(prefs) != TouchRate.DEFAULT)
                    toast(
                        when (r.error) {
                            "noroot" -> R.string.toast_perf_noroot
                            "rejected" -> R.string.toast_touch_rejected
                            else -> R.string.toast_touch_failed
                        }
                    )
                } else {
                    val name = ctx.getString(TouchRate.labelRes(next))
                    val msg = if (r.verified || next == TouchRate.DEFAULT) {
                        ctx.getString(R.string.toast_touch_set, name)
                    } else {
                        ctx.getString(R.string.toast_touch_set_unverified, name)
                    }
                    Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    // ---------------------------------------------------------- SIM options

    private fun simLabel(): String {
        val names = listOf(R.string.sim_mode_default, R.string.sim_mode_1, R.string.sim_mode_2)
        return ctx.getString(R.string.tool_sim, ctx.getString(names[prefs.simMode.coerceIn(0, 2)]))
    }

    private fun refreshSim() {
        simTile?.let {
            it.label.text = simLabel()
            paintTile(it, prefs.simMode != 0)
        }
    }

    /** Three choices: default (both on), SIM 1 only, SIM 2 only. */
    private fun showSimDialog() {
        if (SimControl.slotCount(ctx) < 2) {
            toast(R.string.toast_sim_single)
            return
        }
        val items = arrayOf(
            ctx.getString(R.string.sim_opt_default),
            ctx.getString(R.string.sim_opt_1),
            ctx.getString(R.string.sim_opt_2)
        )
        val dialog = AlertDialog.Builder(ctx)
            .setTitle(R.string.sim_title)
            .setSingleChoiceItems(items, prefs.simMode.coerceIn(0, 2)) { d, which ->
                d.dismiss()
                if (which != prefs.simMode) {
                    simTile?.box?.alpha = 0.5f
                    mode.setSimMode(which) { ok -> ui.post {
                        if (alive) {
                            simTile?.box?.alpha = 1f
                            refreshSim()
                            toast(if (ok) R.string.toast_sim_ok else R.string.toast_sim_fail)
                        }
                    } }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        dialog.window?.setType(android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        dialog.show()
    }

    /** Tile + header indicator. The indicator needs bypass on AND the battery really not charging. */
    private fun refreshBypass(intent: Intent? = null) {
        if (!alive) return
        bypassTile?.let {
            it.box.alpha = 1f
            paintTile(it, prefs.bypassOn)
        }
        bypassBadge?.visibility =
            if (BypassCharging.isWorking(ctx, intent)) View.VISIBLE else View.GONE
    }

    private fun onBypassResult(r: BypassCharging.Result) {
        refreshBypass()
        toast(
            when (r) {
                BypassCharging.Result.ON -> R.string.toast_bypass_on
                BypassCharging.Result.OFF -> R.string.toast_bypass_off
                BypassCharging.Result.NO_ROOT -> R.string.toast_bypass_noroot
                BypassCharging.Result.NO_NODE -> R.string.toast_bypass_nonode
                BypassCharging.Result.NOT_WORKING -> R.string.toast_bypass_notworking
            }
        )
    }

    private fun toast(res: Int) = Toast.makeText(ctx, res, Toast.LENGTH_SHORT).show()

    /** Volume and display controls share one card so the two sliders stay adjacent. */
    private fun displayCard(): View {
        val names = Filters.ALL.map { ctx.getString(it.nameRes) }
        val sel = Filters.ALL.indexOfFirst { it.id == prefs.filter }.coerceAtLeast(0)
        val maxVol = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val curVol = audio.getStreamVolume(AudioManager.STREAM_MUSIC)

        return card(
            ctx.getString(R.string.sec_display),
            label(ctx.getString(R.string.volume)),
            percentSlider(0, maxVol, curVol) {
                try { audio.setStreamVolume(AudioManager.STREAM_MUSIC, it, 0) } catch (_: Exception) { }
            },
            label(ctx.getString(R.string.brightness)),
            percentSlider(1, 255, currentBrightness()) { setBrightness(it) },
            label(ctx.getString(R.string.filter_title)),
            chips(names, sel, true) { i ->
                prefs.filter = Filters.ALL[i].id
                host.onFilterChanged()
            }
        )
    }

    private fun alertLabel(): String {
        val names = listOf(R.string.mode_sound, R.string.mode_vibrate, R.string.mode_silent)
        val index = ringerModes.indexOf(audio.ringerMode).coerceAtLeast(0)
        return ctx.getString(R.string.tool_alert, ctx.getString(names[index]))
    }

    private fun refreshAlert() {
        alertTile?.let {
            it.label.text = alertLabel()
            paintTile(it, audio.ringerMode != AudioManager.RINGER_MODE_NORMAL)
        }
    }

    private fun crosshairCard(): View {
        val styles = listOf(
            ctx.getString(R.string.cross_dot),
            ctx.getString(R.string.cross_plus),
            ctx.getString(R.string.cross_gap),
            ctx.getString(R.string.cross_ring),
            ctx.getString(R.string.cross_ringdot),
            ctx.getString(R.string.cross_jet)
        )
        return card(
            ctx.getString(R.string.sec_crosshair),
            toggle(ctx.getString(R.string.crosshair_show), prefs.crosshair) {
                prefs.crosshair = it
                host.onCrosshairChanged()
            },
            chips(styles, prefs.crossStyle.coerceIn(0, styles.size - 1), true) {
                prefs.crossStyle = it
                host.onCrosshairChanged()
            },
            label(ctx.getString(R.string.cross_size)),
            slider(12, 80, prefs.crossSize) {
                prefs.crossSize = it
                host.onCrosshairChanged()
            },
            colorDots()
        )
    }

    // ============================================================== widgets

    private fun column(): LinearLayout {
        val c = LinearLayout(ctx)
        c.orientation = LinearLayout.VERTICAL
        return c
    }

    private fun card(title: String?, vararg views: View): LinearLayout {
        val c = column()
        if (compact) c.setPadding(dp(8), dp(6), dp(8), dp(8))
        else if (theme.glass) c.setPadding(dp(16), dp(14), dp(16), dp(16))
        else c.setPadding(dp(12), dp(10), dp(12), dp(12))
        c.background = theme.cardBg()
        c.layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(if (compact) 6 else 10) }
        if (title != null) {
            if (theme.glass) {
                c.addView(eyebrow(title))
            } else {
                val t = tv(title, 11f, GS.ACCENT, true)
                t.letterSpacing = 0.15f
                t.setPadding(0, 0, 0, dp(4))
                c.addView(t)
            }
        }
        for (v in views) c.addView(v)
        return c
    }

    private fun tv(text: String, sp: Float, color: Int, bold: Boolean = false): TextView {
        val t = TextView(ctx)
        t.text = text
        t.textSize = sp
        t.setTextColor(color)
        if (theme.rich) t.typeface = theme.font(if (bold) 600 else 400)
        else if (bold) t.typeface = Typeface.DEFAULT_BOLD
        return t
    }

    private fun label(text: String): TextView {
        val t = tv(text, 11f, theme.text2)
        t.setPadding(0, dp(8), 0, dp(4))
        return t
    }

    private fun pill(selected: Boolean) = theme.chipBg(selected)

    private fun chips(
        labels: List<String>,
        selected: Int,
        scroll: Boolean,
        /** Gets a function that selects a chip from outside (without calling [onPick]). */
        bind: (((Int) -> Unit) -> Unit)? = null,
        onPick: (Int) -> Unit
    ): View {
        // Ego+: chips wrap onto more lines (columns are narrow) instead of scrolling or squeezing
        val flow = theme.ego || theme.glass
        val row: ViewGroup = if (flow) FlowLayout(ctx) else LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        val items = ArrayList<TextView>()
        var sel = selected

        fun paint() {
            items.forEachIndexed { i, t ->
                t.background = pill(i == sel)
                t.setTextColor(if (i == sel) theme.onAccent else if (theme.rich) theme.text else GS.TEXT2)
            }
        }

        labels.forEachIndexed { i, text ->
            val t = tv(text, 12f, GS.TEXT2, true)
            t.gravity = Gravity.CENTER
            t.maxLines = 1
            if (theme.ego) t.setPadding(dp(10), dp(6), dp(10), dp(6))
            else if (theme.glass) t.setPadding(dp(13), dp(7), dp(13), dp(7))
            else t.setPadding(dp(12), dp(8), dp(12), dp(8))
            t.setOnClickListener {
                sel = i
                paint()
                onPick(i)
            }
            PanelFx.attach(t, prefs)
            items.add(t)
            val lp: ViewGroup.MarginLayoutParams =
                if (flow) ViewGroup.MarginLayoutParams(WRAP, WRAP).apply { bottomMargin = dp(6) }
                else if (scroll) LinearLayout.LayoutParams(WRAP, WRAP)
                else LinearLayout.LayoutParams(0, WRAP, 1f)
            lp.marginEnd = dp(6)
            row.addView(t, lp)
        }
        paint()
        bind?.invoke { i ->
            sel = i
            paint()
        }

        if (!scroll || flow) return row
        val hs = HorizontalScrollView(ctx)
        hs.isHorizontalScrollBarEnabled = false
        hs.overScrollMode = View.OVER_SCROLL_NEVER
        hs.addView(row)
        return hs
    }

    /** A [slider] with its value in percent next to it, updated live while the thumb is dragged. */
    private fun percentSlider(
        lo: Int, hi: Int, value: Int, thumbDp: Int = 22, textSp: Float = 12f, onChange: (Int) -> Unit
    ): View {
        fun pct(v: Int): String =
            "${(((v - lo) * 100f) / (hi - lo).coerceAtLeast(1)).roundToInt().coerceIn(0, 100)}%"
        val row = LinearLayout(ctx)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        val text = tv(pct(value), textSp, theme.text2, true).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            minWidth = dp(if (textSp < 11f) 32 else 38)
        }
        val s = slider(lo, hi, value, thumbDp) {
            text.text = pct(it)
            onChange(it)
        }
        row.addView(s, LinearLayout.LayoutParams(0, WRAP, 1f))
        row.addView(text, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = dp(6) })
        return row
    }

    private fun slider(lo: Int, hi: Int, value: Int, thumbDp: Int = 22, onChange: (Int) -> Unit): SeekBar {
        val s = SeekBar(ctx)
        s.max = hi - lo
        s.progress = (value - lo).coerceIn(0, hi - lo)
        theme.styleSlider(s, 6, thumbDp)
        s.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, p: Int, fromUser: Boolean) {
                if (fromUser) onChange(p + lo)
            }

            override fun onStartTrackingTouch(bar: SeekBar?) {}
            override fun onStopTrackingTouch(bar: SeekBar?) {}
        })
        return s
    }

    private fun toggle(text: String, checked: Boolean, onChange: (Boolean) -> Unit): View {
        val row = LinearLayout(ctx)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(0, dp(6), 0, dp(6))
        row.addView(tv(text, 13f, theme.text), LinearLayout.LayoutParams(0, WRAP, 1f))

        if (theme.glass) {
            val gs = GlassSwitch(ctx, theme, checked)
            gs.onChange = onChange
            row.addView(gs)
            row.setOnClickListener { gs.toggle() }
            PanelFx.attach(row, prefs, 0.97f)
            return row
        }

        val sw = Switch(ctx)
        sw.isChecked = checked
        theme.styleSwitch(sw)
        sw.setOnCheckedChangeListener { _, on -> onChange(on) }
        row.addView(sw)
        row.setOnClickListener { sw.toggle() }
        PanelFx.attach(row, prefs, 0.97f)
        PanelFx.attach(sw, prefs)
        return row
    }

    private fun action(text: String, onClick: () -> Unit): TextView {
        val t = tv(text, 12f, Color.WHITE, true)
        t.gravity = Gravity.CENTER
        t.maxLines = 2
        t.setPadding(dp(6), dp(12), dp(6), dp(12))
        t.background = if (theme.rich) theme.tileBg(false, theme.accent) else GradientDrawable().apply {
            setColor(GS.CHIP)
            cornerRadius = dp(10).toFloat()
            setStroke(dp(1), 0x66FF2D3F)
        }
        if (theme.rich) t.setTextColor(theme.text)
        t.setOnClickListener { onClick() }
        PanelFx.attach(t, prefs, 0.94f)
        return t
    }

    private fun colorDots(): View {
        val colors = intArrayOf(
            0xFFFF2D3F.toInt(), 0xFF39FF6A.toInt(), 0xFF00E5FF.toInt(),
            Color.WHITE, 0xFFFFE600.toInt(), 0xFFFF40FF.toInt()
        )
        val row = LinearLayout(ctx)
        row.orientation = LinearLayout.HORIZONTAL
        row.setPadding(0, dp(10), 0, dp(2))
        val dots = ArrayList<View>()

        fun paint() {
            dots.forEachIndexed { i, v ->
                val chosen = colors[i] == prefs.crossColor
                v.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(colors[i])
                    if (theme.rich) {
                        if (chosen) setStroke(dp(3), if (theme.ego) Color.WHITE else theme.text)
                        else setStroke(dp(1), if (theme.night) 0x44FFFFFF else 0x33000000)
                    } else if (chosen) setStroke(dp(3), 0xFF8A8A99.toInt()) else setStroke(dp(1), 0x55FFFFFF)
                }
            }
        }

        colors.forEachIndexed { i, c ->
            val v = View(ctx)
            PanelFx.attach(v, prefs)
            v.setOnClickListener {
                prefs.crossColor = c
                paint()
                host.onCrosshairChanged()
            }
            dots.add(v)
            if (theme.ego) {
                // narrow Ego+ column: dots spread evenly over the width instead of overflowing
                row.addView(v, LinearLayout.LayoutParams(dp(24), dp(24)))
                if (i < colors.size - 1) row.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
            } else {
                row.addView(v, LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginEnd = dp(10) })
            }
        }
        paint()
        return row
    }

    // ============================================================ settings

    private fun supportedRates(): List<Int> {
        val raw: List<Int> = try {
            val dm = ctx.getSystemService(DisplayManager::class.java)
            val d = dm.getDisplay(Display.DEFAULT_DISPLAY)
            d.supportedModes.map { it.refreshRate.roundToInt() }.distinct().filter { it >= 50 }.sorted()
        } catch (e: Exception) {
            emptyList()
        }
        return if (raw.size < 2) listOf(60, 90, 120) else raw
    }

    private fun currentBrightness(): Int {
        val b = try {
            Settings.System.getInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
        } catch (e: Exception) {
            128
        }
        return b.coerceIn(1, 255)
    }

    private fun setBrightness(v: Int) {
        if (Settings.System.canWrite(ctx)) {
            try {
                Settings.System.putInt(
                    ctx.contentResolver,
                    Settings.System.SCREEN_BRIGHTNESS_MODE,
                    Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
                )
                Settings.System.putInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS, v)
                return
            } catch (_: Exception) {
            }
        }
        bg.execute {
            RootSession.exec(
                "settings put system screen_brightness_mode 0; settings put system screen_brightness $v"
            )
        }
    }

    private fun dp(v: Int) = (v * ctx.resources.displayMetrics.density).toInt()

    companion object {
        private const val EGO_TITLE = "EGO+"
        const val WING_TOOLS = 0
        const val WING_PERF = 1
        const val WING_DISPLAY = 2
        const val WING_MEDIA = 3
        const val WING_AIM = 4
        const val WING_SYSTEM = 5
        private const val MATCH = LinearLayout.LayoutParams.MATCH_PARENT
        private const val WRAP = LinearLayout.LayoutParams.WRAP_CONTENT
    }
}
