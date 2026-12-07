package android.gamespace

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Build
import android.view.Gravity
import android.view.WindowManager
import android.widget.SeekBar
import android.widget.Switch

/**
 * Look of the in-game GameSpace panel (the slide-in panel, its Floating Window dock and the edge
 * handle). Three themes, chosen on the main screen under "Panel & HUD":
 *
 *  - Default: the original red gaming look, unchanged.
 *  - Liquid Glass: translucent frosted panels, iOS-style colours, SF Pro font and its own icon set
 *    ([GlassIconView]), in light or dark mode.
 *  - Ego+: a wide landscape card of translucent grey with cut corners and a red neon rim that
 *    bleeds purple at the lower corners ([EgoDrawable]). Brightness and volume sit in the header
 *    as hexagon-thumb sliders, the rest of the panel is laid out in three columns.
 *
 * Every panel class asks this object for colours, drawables and fonts instead of hard-coding them,
 * so a theme only has to be described here.
 */
class PanelTheme private constructor(
    private val ctx: Context,
    val glass: Boolean,
    val night: Boolean,
    val ego: Boolean = false
) {
    private val density = ctx.resources.displayMetrics.density

    /** Behind-window blur is possible (Android 12+, and the ROM / battery saver allows it). */
    val blur: Boolean = (glass || ego) && blurSupported(ctx)

    /** Themes that use [font] and the line icon set (everything but Default). */
    val rich: Boolean = glass || ego

    fun dp(v: Int) = (v * density).toInt()

    private fun i(v: Long) = v.toInt()

    private fun pick(default: Int, dark: Int, light: Int) =
        if (!glass) default else if (night) dark else light

    // ------------------------------------------------------------------ colours

    /**
     * Liquid Glass "Aurora" palette: a cool gradient (cyan -> violet) with a pink flare that only
     * shows on the glass rims. Light mode uses deeper tones so white glyphs stay readable.
     */
    val auroraA = if (night) i(0xFF4FE0FF) else i(0xFF1AA7FF)
    val auroraB = if (night) i(0xFF9A7BFF) else i(0xFF6A5CFF)
    val auroraC = if (night) i(0xFFFF7ADB) else i(0xFFFF4FB8)

    val accent = pick(GS.ACCENT, i(0xFF4FC3FF), i(0xFF0A84FF))
    val red = pick(GS.ACCENT, i(0xFFFF5A6E), i(0xFFFF3B55))
    val green = pick(i(0xFF39FF6A), i(0xFF3BE08F), i(0xFF1FB86B))
    val text = pick(GS.TEXT, i(0xFFF4F6FF), i(0xFF12162A))
    val text2 = if (ego) i(0xFFB8B7C8) else pick(GS.TEXT2, i(0xB3C3C9E6), i(0xB0343B5A))

    /** Small labels under the live stats (FPS, CPU ...). */
    val statLabel = if (glass) text2 else i(0xFFFF5C6A)

    /** Resting fill of chips and tiles. */
    val chip = if (ego) i(0x2EFFFFFF) else pick(GS.CHIP, i(0x1FFFFFFF), i(0x12141C3C))

    /** Fill of a card (solid in Default, translucent in Liquid Glass). */
    val card = if (ego) i(0x3A000000) else pick(GS.CARD, i(0x1FFFFFFF), i(0x73FFFFFF))

    /** Empty part of sliders. */
    val track = if (ego) i(0xFF7A7A84) else pick(i(0xFF3A3A48), i(0x38FFFFFF), i(0x24141C3C))

    /** Empty part of the small usage meters. */
    val meterTrack = pick(0x33FFFFFF, i(0x2EFFFFFF), i(0x1F141C3C))

    val switchTrackOn = pick(0x66FF2D3F, i(0xFF30D158), i(0xFF34C759))
    val switchTrackOff = if (ego) i(0xFF55555F) else pick(i(0xFF3A3A48), i(0x47FFFFFF), i(0x2E141C3C))
    val switchThumbOn = pick(GS.ACCENT, Color.WHITE, Color.WHITE)
    val switchThumbOff = pick(i(0xFFB0B0BC), Color.WHITE, Color.WHITE)

    /** Text on a selected chip / active tile. */
    val onAccent = Color.WHITE

    /** Thin outline of panels and highlighted tiles in the non-glass themes. */
    private val edge = 0x66FF2D3F
    private val edgeSoft = 0x33FF2D3F

    private val panelFill = when {
        !glass -> 0xF2101016.toInt()
        night -> if (blur) i(0xA6141418) else i(0xEB1A1A1F)
        else -> if (blur) i(0xB3F4F6FC) else i(0xF2F4F6FC)
    }
    private val rimHigh = if (night) i(0x8CFFFFFF) else i(0xFFFFFFFF)
    private val rimLow = if (night) i(0x14FFFFFF) else i(0x2A5A6478)
    private val sheen = if (night) i(0x22FFFFFF) else i(0x8CFFFFFF)

    // ------------------------------------------------------------------ scrim

    /** Dim layer behind the panel; lighter when the game is blurred behind it. */
    val scrim: Int
        get() = when {
            ego -> if (blur) i(0x4D000000) else i(0x99000000)
            !glass -> 0x77000000
            blur -> if (night) 0x33000000 else 0x1F000000
            else -> if (night) i(0x99000000) else i(0x59000000)
        }

    val dockScrim: Int
        get() = when {
            ego -> if (blur) i(0x33000000) else i(0x80000000)
            !glass -> 0x55000000
            blur -> if (night) 0x26000000 else 0x14000000
            else -> if (night) i(0x80000000) else i(0x40000000)
        }

    /**
     * Liquid Glass: the dim layer is a gradient that is darkest at the screen edge the panel comes
     * from and fades towards the game, like a cone of light. Null for the other themes.
     */
    fun scrimBg(right: Boolean): Drawable? {
        if (!glass) return null
        val strong = if (blur) (if (night) 0x6A else 0x40) else (if (night) 0xB0 else 0x6A)
        val soft = if (blur) (if (night) 0x1A else 0x10) else (if (night) 0x70 else 0x30)
        val rgb = if (night) 0x0B1022 else 0x1B2440
        return GradientDrawable(
            if (right) GradientDrawable.Orientation.RIGHT_LEFT else GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf((strong shl 24) or rgb, (soft shl 24) or rgb)
        )
    }

    /** Blurs the game behind the overlay window (Liquid Glass only, Android 12+). */
    fun applyBlur(lp: WindowManager.LayoutParams) {
        if (!blur || Build.VERSION.SDK_INT < 31) return
        lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
        lp.blurBehindRadius = dp(if (ego) 20 else 26)
    }

    // ------------------------------------------------------------------ fonts

    /** Default keeps the system font; Liquid Glass uses San Francisco Pro (see [GlassFont]). */
    fun font(weight: Int = 400): Typeface =
        if (ego) when {
            weight >= 600 -> Typeface.create("sans-serif-condensed", Typeface.BOLD)
            weight >= 500 -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
            else -> Typeface.create("sans-serif-condensed", Typeface.NORMAL)
        } else if (glass) GlassFont.get(ctx, weight) else if (weight >= 600) Typeface.DEFAULT_BOLD else Typeface.DEFAULT

    // ------------------------------------------------------------------ drawables

    private fun glassBox(radiusPx: Int, fill: Int, sheenColor: Int = sheen): Drawable =
        GlassDrawable(radiusPx.toFloat(), fill, rimHigh, rimLow, sheenColor, maxOf(1f, density))

    // ---- Liquid Glass pieces (see LiquidGlass.kt)

    /** A floating glass island / header capsule. */
    fun islandBg(radiusDp: Int = 26): LiquidDrawable =
        LiquidDrawable(density, night, blur, auroraA, auroraB, auroraC, dp(radiusDp).toFloat())

    /** Track of the glass sliders and the segmented control. */
    fun trackBg(): Drawable = LiquidDrawable(density, night, blur, auroraA, auroraB, auroraC, dp(40).toFloat())

    /** Colours of a lit orb for a Quick Tools [kind] (-1 / 100 = the default aurora). */
    private fun orbColors(kind: Int): Pair<Int, Int> = when (kind) {
        1, 4 -> Pair(i(0xFFFF8F9C), i(0xFFFF3B5C))                 // record, mic muted
        5 -> Pair(i(0xFF6CF5B0), i(0xFF1DBF73))                    // bypass charging
        10 -> Pair(i(0xFF9D9BFF), i(0xFF5E5CE6))                   // do not disturb
        9, 13 -> Pair(i(0xFFFFCB6B), i(0xFFFF8A1F))                // heads-up block, performance
        else -> Pair(auroraA, auroraB)
    }

    /** Round glass bead behind a Quick Tools glyph / header button / media button. */
    fun orbBg(active: Boolean, kind: Int): Drawable {
        val (c1, c2) = orbColors(kind)
        return OrbDrawable(density, night, active, c1, c2)
    }

    /** Thin ring around the app icons of the Floating Window dock. */
    fun appRing(): Drawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(0)
        setStroke(maxOf(1, dp(1)), if (night) i(0x59FFFFFF) else i(0x26141C3C))
    }

    // ---- Ego+ pieces (grey translucent bodies, cut corners, neon rim)

    private fun a(alpha: Int, rgb: Int) = (alpha shl 24) or (rgb and 0x00FFFFFF)

    private fun egoBox(
        cut: Int, top: Int, bottom: Int, rimTop: Int, rimBottom: Int,
        tick: Boolean = false, halo: Int = 0
    ): Drawable = EgoDrawable(
        density, top, bottom, rimTop, rimBottom,
        cutTop = dp(cut).toFloat(), cutBottom = dp(cut).toFloat(),
        tick = tick, halo = halo
    )

    /** The panel itself. */
    fun panelBg(): Drawable =
        if (ego) {
            val alpha = if (blur) 0x9E else 0xC4
            EgoDrawable(
                density, a(alpha, 0x56565F), a(alpha, 0x3E3E46), EgoDrawable.RED, EgoDrawable.RED,
                cutTop = dp(20).toFloat(), cutBottom = dp(13).toFloat(),
                rimWidth = 1.6f * density, neon = true, corners = true
            )
        } else if (!glass) GradientDrawable().apply {
            setColor(panelFill)
            cornerRadius = dp(18).toFloat()
            setStroke(dp(1), edge)
        } else islandBg(30)

    /** The slim Floating Window dock (a pill). */
    fun dockBg(): Drawable =
        if (ego) EgoDrawable(
            density, i(0xE6141419), i(0xE60C0C10), EgoDrawable.RED, EgoDrawable.RED,
            radius = dp(28).toFloat(), rimWidth = 1.2f * density, neon = true, corners = true
        ) else if (!glass) GradientDrawable().apply {
            setColor(panelFill)
            cornerRadius = dp(28).toFloat()
            setStroke(dp(1), edge)
        } else islandBg(34)

    /** A section card. */
    fun cardBg(): Drawable =
        if (ego) egoBox(8, i(0x3A000000), i(0x2A000000), i(0x33FFFFFF), i(0x10FFFFFF), tick = true)
        else if (!glass) GradientDrawable().apply {
            setColor(card)
            cornerRadius = dp(12).toFloat()
        } else islandBg(26)

    /** The info box that opens under the (i) button. */
    fun infoBg(): Drawable =
        if (ego) egoBox(8, i(0x66000000), i(0x55000000), i(0x99FF2D3F), i(0x55FF2D3F))
        else if (!glass) GradientDrawable().apply {
            setColor(card)
            cornerRadius = dp(12).toFloat()
            setStroke(dp(1), edge)
        } else islandBg(22)

    /** Segmented chip (refresh rate, filters, crosshair style). */
    fun chipBg(selected: Boolean): Drawable =
        if (ego) {
            if (selected) egoBox(5, i(0xFFFF4150), i(0xFFD81C2C), i(0x66FFFFFF), i(0x22FFFFFF), halo = i(0x40FF2D3F))
            else egoBox(5, i(0x2EFFFFFF), i(0x1FFFFFFF), i(0x2AFFFFFF), i(0x12FFFFFF))
        } else if (!glass) GradientDrawable().apply {
            setColor(if (selected) accent else chip)
            cornerRadius = dp(8).toFloat()
        } else ChipDrawable(density, night, selected, dp(100).toFloat(), auroraA, auroraB)

    /** Quick Tools tile. [tone] is the colour of an active Liquid Glass tile. */
    fun tileBg(active: Boolean, tone: Int): Drawable =
        if (ego) {
            if (active) egoBox(
                8, (tone and 0x00FFFFFF) or i(0x66000000), (tone and 0x00FFFFFF) or i(0x33000000),
                tone, tone, halo = (tone and 0x00FFFFFF) or i(0x44000000)
            ) else egoBox(8, i(0x26FFFFFF), i(0x18FFFFFF), i(0x22FFFFFF), i(0x0FFFFFFF))
        } else if (!glass) GradientDrawable().apply {
            setColor(if (active) edgeSoft else chip)
            cornerRadius = dp(12).toFloat()
            if (active) setStroke(dp(1), accent)
        } else ChipDrawable(density, night, active, dp(18).toFloat(), lgBlend(tone, Color.WHITE, 0.25f), tone)

    /** Colour a Liquid Glass tile takes when it is on (iOS control-centre style). */
    fun tone(kind: Int): Int = if (ego && kind == 10) EgoDrawable.PURPLE else when (kind) {
        1, 4 -> red                                           // record, mic muted
        5 -> green                                            // bypass charging
        10 -> if (night) i(0xFF5E5CE6) else i(0xFF5856D6)     // do not disturb
        9, 13 -> if (night) i(0xFFFF9F0A) else i(0xFFFF9500)  // heads-up block, performance
        else -> accent
    }

    /** Pill behind the media transport buttons. */
    fun pillBg(): Drawable =
        if (ego) EgoDrawable(
            density, i(0x33000000), i(0x26000000), i(0x26FFFFFF), i(0x0FFFFFFF),
            radius = dp(40).toFloat()
        ) else if (!glass) GradientDrawable().apply {
            cornerRadius = dp(40).toFloat()
            setColor(0x1AFFFFFF)
            setStroke(dp(1), 0x22FFFFFF)
        } else ChipDrawable(density, night, false, dp(40).toFloat(), auroraA, auroraB)

    /** Round play / pause button of the media card. */
    fun playBg(): Drawable =
        if (!glass) GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xFFFF6B77.toInt(), 0xFFFF2D3F.toInt())
        ).apply { shape = GradientDrawable.OVAL }
        else OrbDrawable(density, night, true, auroraA, auroraB)

    /** Placeholder behind the album cover while there is none. */
    fun coverBg(): Drawable = GradientDrawable(
        GradientDrawable.Orientation.TL_BR,
        if (!glass) intArrayOf(0xFF3A1F27.toInt(), 0xFF1A1A24.toInt())
        else if (night) intArrayOf(i(0xFF3A3F58), i(0xFF1A1D2C))
        else intArrayOf(i(0xFFE6EAF8), i(0xFFC4CCEA))
    )

    // ------------------------------------------------------------------ controls

    fun styleSlider(sb: SeekBar, trackDp: Int = 6, thumbDp: Int = 22) {
        if (ego) {
            // grey metal track, red fill, hexagon thumb
            val h = dp(trackDp)
            val r = h / 2f
            val back = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(i(0xFFB9B9C3), i(0xFF6B6B76))
            ).apply {
                cornerRadius = r
                setStroke(maxOf(1, dp(1)), i(0xFF2B2B31))
                setSize(0, h)
            }
            val fill = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(i(0xFFFF5A66), i(0xFFE0182A))
            ).apply {
                cornerRadius = r
                setSize(0, h)
            }
            val layers = LayerDrawable(arrayOf<Drawable>(back, ClipDrawable(fill, Gravity.START, ClipDrawable.HORIZONTAL)))
            layers.setId(0, android.R.id.background)
            layers.setId(1, android.R.id.progress)
            sb.progressDrawable = layers
            sb.thumb = EgoHexDrawable(dp(thumbDp), density)
            sb.splitTrack = false
            sb.setPadding(dp(thumbDp / 2 + 2), 0, dp(thumbDp / 2 + 2), 0)
            return
        }
        if (!glass) {
            sb.progressTintList = ColorStateList.valueOf(accent)
            sb.thumbTintList = ColorStateList.valueOf(accent)
            sb.progressBackgroundTintList = ColorStateList.valueOf(track)
            return
        }
        val r = dp(trackDp) / 2f
        val back = GradientDrawable().apply {
            cornerRadius = r
            setColor(track)
            setSize(0, dp(trackDp))
        }
        val fill = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(auroraA, auroraB)
        ).apply {
            cornerRadius = r
            setSize(0, dp(trackDp))
        }
        val layers = LayerDrawable(arrayOf<Drawable>(back, ClipDrawable(fill, Gravity.START, ClipDrawable.HORIZONTAL)))
        layers.setId(0, android.R.id.background)
        layers.setId(1, android.R.id.progress)
        sb.progressDrawable = layers
        sb.thumb = KnobDrawable(dp(thumbDp + 6), auroraA, auroraB)
        sb.splitTrack = false
        sb.setPadding(dp(thumbDp / 2 + 5), 0, dp(thumbDp / 2 + 5), 0)
    }

    fun styleSwitch(sw: Switch) {
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        sw.thumbTintList = ColorStateList(states, intArrayOf(switchThumbOn, switchThumbOff))
        sw.trackTintList = ColorStateList(states, intArrayOf(switchTrackOn, switchTrackOff))
    }

    /** "GAME SPACE" -> "Game Space" in Liquid Glass (iOS titles are not shouted). */
    fun title(s: String): String =
        if (!glass) s else s.lowercase().split(' ').joinToString(" ") { w ->
            w.replaceFirstChar { it.uppercase() }
        }

    companion object {
        fun from(ctx: Context, prefs: Prefs): PanelTheme {
            val glass = prefs.panelTheme == 1
            val ego = prefs.panelTheme == 2
            val night = ego || when (prefs.panelGlassMode) {
                1 -> false
                2 -> true
                else -> (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                    Configuration.UI_MODE_NIGHT_YES
            }
            return PanelTheme(ctx, glass, night, ego)
        }

        fun blurSupported(ctx: Context): Boolean {
            if (Build.VERSION.SDK_INT < 31) return false
            return try {
                ctx.getSystemService(WindowManager::class.java).isCrossWindowBlurEnabled
            } catch (_: Throwable) {
                false
            }
        }
    }
}

/**
 * San Francisco Pro for the Liquid Glass theme. The font is Apple's and cannot be shipped with
 * this source, so it is optional: put the files in `res/font/` named
 * `sf_pro_regular`, `sf_pro_medium`, `sf_pro_semibold` and `sf_pro_bold` (.ttf or .otf) and
 * they are picked up without any code change. Without them the system sans-serif is used.
 */
object GlassFont {
    private val cache = HashMap<Int, Typeface>()

    @Synchronized
    fun get(ctx: Context, weight: Int): Typeface {
        val key = when {
            weight >= 700 -> 700
            weight >= 600 -> 600
            weight >= 500 -> 500
            else -> 400
        }
        return cache.getOrPut(key) { load(ctx, key) }
    }

    private fun load(ctx: Context, weight: Int): Typeface {
        val names = when (weight) {
            700 -> listOf("sf_pro_bold", "sf_pro_semibold")
            600 -> listOf("sf_pro_semibold", "sf_pro_bold")
            500 -> listOf("sf_pro_medium", "sf_pro_regular")
            else -> listOf("sf_pro_regular")
        }
        for (name in names) {
            try {
                val id = ctx.resources.getIdentifier(name, "font", ctx.packageName)
                if (id != 0) return ctx.resources.getFont(id)
            } catch (_: Throwable) {
            }
        }
        return when (weight) {
            700, 600 -> Typeface.DEFAULT_BOLD
            500 -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
            else -> Typeface.DEFAULT
        }
    }

    /** True when real SF Pro files are bundled. */
    fun installed(ctx: Context): Boolean =
        ctx.resources.getIdentifier("sf_pro_regular", "font", ctx.packageName) != 0
}
