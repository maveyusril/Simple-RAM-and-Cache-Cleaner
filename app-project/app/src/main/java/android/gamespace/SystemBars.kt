package android.gamespace

import android.view.Window
import androidx.core.graphics.ColorUtils
import androidx.core.view.WindowCompat
import com.google.android.material.color.MaterialColors

/**
 * Paints the status / navigation bar with the theme surface colour and picks light or dark icons
 * to match, so the clock and icons are never white-on-white (or dark-on-dark).
 */
fun Window.applySurfaceBars() {
    val surface = MaterialColors.getColor(decorView, com.google.android.material.R.attr.colorSurface)
    @Suppress("DEPRECATION")
    statusBarColor = surface
    @Suppress("DEPRECATION")
    navigationBarColor = surface
    val light = ColorUtils.calculateLuminance(surface) > 0.5
    val c = WindowCompat.getInsetsController(this, decorView)
    c.isAppearanceLightStatusBars = light
    c.isAppearanceLightNavigationBars = light
}
