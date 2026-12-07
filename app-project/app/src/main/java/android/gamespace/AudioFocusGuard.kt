package android.gamespace

import android.content.Context

/**
 * Keeps the game's voice chat audible while a Floating Window plays sound.
 *
 * Game voice chat (friends talking) listens for audio focus and goes silent when it is lost. An app
 * in a Floating Window (TikTok, YouTube, ...) asks for audio focus as soon as it plays a video, so
 * the game loses it: the game's own sound carries on, the voice of your friends stops, until the
 * window is closed.
 *
 * With root, the AppOps switch TAKE_AUDIO_FOCUS of the floating app is set to "ignore" for as long
 * as its window is open: the system then answers the app's focus request with "failed", so the
 * game never loses focus. The app's original setting is saved and restored when the window closes
 * (and after a crash, see [recover]).
 *
 * Not every app plays without focus: a few players treat a refused request as "do not play".
 * Settings > Floating Window > "Keep game voice chat" turns this off.
 */
object AudioFocusGuard {

    private const val OP = "TAKE_AUDIO_FOCUS"

    /** Call before the app starts in its window. Blocking (root), never on the UI thread. */
    fun block(ctx: Context, prefs: Prefs, pkg: String) {
        if (!prefs.floatKeepVoice) return
        if (pkg == ctx.packageName || pkg in prefs.games) return // a game needs its own focus
        synchronized(this) {
            val saved = load(prefs)
            if (pkg !in saved) {
                saved[pkg] = parseMode(Root.run("cmd appops get --user 0 $pkg $OP").orEmpty())
                store(prefs, saved) // saved first, so a crash can still be undone
            }
            Root.run("cmd appops set --user 0 $pkg $OP ignore")
        }
    }

    /** Call when the window closes: puts the app's original AppOps setting back. */
    fun release(prefs: Prefs, pkg: String) {
        synchronized(this) {
            val saved = load(prefs)
            val mode = saved[pkg] ?: return
            Root.run("cmd appops set --user 0 $pkg $OP $mode")
            saved.remove(pkg)
            store(prefs, saved)
        }
    }

    /** Service start: a window that died with the process must not leave an app blocked for good. */
    fun recover(prefs: Prefs) {
        for (pkg in load(prefs).keys.toList()) {
            if (!FloatingApps.isFloating(pkg)) release(prefs, pkg)
        }
    }

    /**
     * `cmd appops get` prints "TAKE_AUDIO_FOCUS: allow; ...". "allow" is also what an untouched
     * app shows, so it is restored as "default"; anything the user set on purpose is kept.
     */
    private fun parseMode(out: String): String {
        val mode = Regex("$OP:\\s*([a-z]+)").find(out)?.groupValues?.get(1)
        return when (mode) {
            "ignore", "deny", "foreground" -> mode
            else -> "default"
        }
    }

    private fun load(prefs: Prefs): LinkedHashMap<String, String> {
        val map = LinkedHashMap<String, String>()
        for (entry in prefs.floatFocusSaved.split(';')) {
            val i = entry.indexOf('=')
            if (i > 0) map[entry.substring(0, i)] = entry.substring(i + 1)
        }
        return map
    }

    private fun store(prefs: Prefs, map: Map<String, String>) {
        prefs.floatFocusSaved = map.entries.joinToString(";") { it.key + "=" + it.value }
    }
}
