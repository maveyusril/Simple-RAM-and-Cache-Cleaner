package android.gamespace

import android.app.Application
import com.google.android.material.color.DynamicColors
import com.google.android.material.color.DynamicColorsOptions

class GameSpaceApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val prefs = Prefs(this)
        UiTheme.applyNightMode(prefs) // system / light / dark chosen on the main screen
        // Material You: on Android 12+ the Material 3 theme follows the wallpaper colours,
        // older versions use the static red scheme from colors.xml. Liquid Glass and AMOLED keep
        // their own fixed palettes, so they opt out.
        DynamicColors.applyToActivitiesIfAvailable(
            this,
            DynamicColorsOptions.Builder()
                .setPrecondition { activity, _ -> UiTheme.dynamicColorAllowed(activity, Prefs(activity)) }
                .build()
        )
    }
}
