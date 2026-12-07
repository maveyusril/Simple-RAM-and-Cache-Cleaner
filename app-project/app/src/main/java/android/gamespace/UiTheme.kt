package android.gamespace

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.graphics.ColorUtils
import androidx.core.view.WindowCompat
import com.google.android.material.appbar.AppBarLayout
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors

/**
 * Appearance of the main screens: Material Design 3 (optionally see-through or AMOLED) or Liquid
 * Glass (optionally see-through), in light or dark mode.
 *
 * [apply] picks the XML theme before the activity is created; [decorate] then finishes what a
 * theme cannot express (system bars, glass cards, transparent app bar, window blur).
 */
object UiTheme {
    const val M3 = 0
    const val GLASS = 1

    fun isNight(c: Context) =
        (c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    private fun seeThrough(p: Prefs) = if (p.uiTheme == GLASS) p.uiTransGlass else p.uiTransM3

    /** Call before `super.onCreate`. */
    fun apply(a: Activity, p: Prefs) {
        a.setTheme(
            if (p.uiTheme == GLASS) {
                if (p.uiTransGlass) R.style.Theme_GameSpace_GlassTrans else R.style.Theme_GameSpace_Glass
            } else when {
                p.uiTransM3 && p.uiAmoled -> R.style.Theme_GameSpace_TransAmoled
                p.uiTransM3 -> R.style.Theme_GameSpace_Trans
                p.uiAmoled -> R.style.Theme_GameSpace_Amoled
                else -> R.style.Theme_GameSpace
            }
        )
    }

    /** System / light / dark. Changing it recreates the open activities by itself. */
    fun applyNightMode(p: Prefs) {
        AppCompatDelegate.setDefaultNightMode(
            when (p.uiMode) {
                1 -> AppCompatDelegate.MODE_NIGHT_NO
                2 -> AppCompatDelegate.MODE_NIGHT_YES
                else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            }
        )
    }

    /** Dynamic Color (wallpaper colours) would override the fixed Glass and AMOLED palettes. */
    fun dynamicColorAllowed(c: Context, p: Prefs) =
        p.uiTheme != GLASS && !(p.uiAmoled && isNight(c))

    /** Call after `setContentView`. */
    fun decorate(a: Activity, p: Prefs) {
        val w = a.window
        val night = isNight(a)
        val glass = p.uiTheme == GLASS
        val trans = seeThrough(p)
        val amoledNight = !glass && p.uiAmoled && night

        if (glass || trans) {
            @Suppress("DEPRECATION")
            w.statusBarColor = Color.TRANSPARENT
            @Suppress("DEPRECATION")
            w.navigationBarColor = Color.TRANSPARENT
            if (Build.VERSION.SDK_INT >= 29) {
                w.isNavigationBarContrastEnforced = false
                w.isStatusBarContrastEnforced = false
            }
            val c = WindowCompat.getInsetsController(w, w.decorView)
            c.isAppearanceLightStatusBars = !night
            c.isAppearanceLightNavigationBars = !night
        } else {
            w.applySurfaceBars()
        }

        // Liquid Glass + transparency: blur the wallpaper behind the window (Android 12+, if the ROM allows)
        if (glass && trans && Build.VERSION.SDK_INT >= 31) {
            try {
                w.setBackgroundBlurRadius((40 * a.resources.displayMetrics.density).toInt())
            } catch (_: Throwable) {
            }
        }

        val content = a.findViewById<ViewGroup>(android.R.id.content) ?: return
        walk(content) { v ->
            when (v) {
                is MaterialCardView -> styleCard(v, glass, trans, night, amoledNight)
                is AppBarLayout -> if (glass || trans) {
                    v.setBackgroundColor(Color.TRANSPARENT)
                    v.statusBarForeground = null
                    v.elevation = 0f
                }
            }
        }
    }

    private fun styleCard(card: MaterialCardView, glass: Boolean, trans: Boolean, night: Boolean, amoledNight: Boolean) {
        val hero = card.id == R.id.hero_card
        val d = card.resources.displayMetrics.density
        if (glass) {
            card.radius = 28 * d
            card.strokeWidth = (1.2f * d).toInt()
            card.strokeColor = ColorUtils.setAlphaComponent(Color.WHITE, if (night) 0x40 else 0xB3)
            card.cardElevation = 0f
            val fill = when {
                hero -> {
                    val primary = MaterialColors.getColor(card, androidx.appcompat.R.attr.colorPrimary)
                    ColorUtils.setAlphaComponent(primary, if (night) 0x70 else 0x55)
                }
                trans -> {
                    if (night) ColorUtils.setAlphaComponent(Color.BLACK, 0x59)
                    else ColorUtils.setAlphaComponent(Color.WHITE, 0x80)
                }
                else -> {
                    if (night) ColorUtils.setAlphaComponent(Color.WHITE, 0x2E)
                    else ColorUtils.setAlphaComponent(Color.WHITE, 0x8C)
                }
            }
            card.setCardBackgroundColor(fill)
        } else if (trans) {
            val base = if (amoledNight && !hero) Color.BLACK else card.cardBackgroundColor.defaultColor
            val alpha = when {
                hero -> 0xD0
                amoledNight -> 0x99
                else -> 0xB8
            }
            card.setCardBackgroundColor(ColorUtils.setAlphaComponent(base, alpha))
        }
    }

    private fun walk(v: View, f: (View) -> Unit) {
        f(v)
        if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i), f)
    }
}
