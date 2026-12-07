package android.gamespace

import android.content.Context
import android.view.WindowManager

/**
 * Floating Window manager. The app picker and the icon list live in the Floating Window panel
 * ([FloatingDock]) that sits next to the GameSpace panel; this object only opens, tracks and
 * closes the windows themselves (see [FloatWindow]): title bar, move by dragging, resize with
 * the bottom dots, 12:20 by default. Each app runs on its own virtual display, so this needs
 * root but no freeform support from the ROM.
 */
object FloatingApps {

    /** Open floating windows by package, so the service does not treat them as leaving the game. */
    private val windows = LinkedHashMap<String, FloatWindow>()

    fun isFloating(pkg: String?): Boolean = pkg != null && windows.containsKey(pkg)

    /** Opens the app in its own floating window (one window per app). */
    fun launch(ctx: Context, pkg: String) {
        if (windows.containsKey(pkg)) return
        val manager = ctx.getSystemService(WindowManager::class.java) ?: return
        val launch = ctx.packageManager.getLaunchIntentForPackage(pkg) ?: return
        val component = launch.component ?: return
        val window = FloatWindow(ctx, manager, pkg, component) { windows.remove(it) }
        // cascade a little so a second window does not hide the first one exactly
        val offset = windows.size * (28 * ctx.resources.displayMetrics.density).toInt()
        windows[pkg] = window
        window.open(offset)
    }

    /** Closes every floating window (called when the game ends). */
    fun hide() {
        windows.values.toList().forEach { it.close() }
        windows.clear()
        InputBridge.stop()
    }
}
