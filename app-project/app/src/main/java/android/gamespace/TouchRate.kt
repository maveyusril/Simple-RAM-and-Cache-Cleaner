package android.gamespace

import android.content.Context
import android.os.SystemClock
import java.util.concurrent.Executors

/**
 * Touch sampling rate, changed with root (see `assets/gs_touch.sh`).
 *
 * There is no universal kernel interface for this: every touch driver has its own. The script
 * therefore works with profiles (which node controls the rate, which value each preset writes) and
 * reports what the device really supports. The tool only appears on a device that matches a
 * profile, and it only offers the presets that profile defines:
 *
 *  - [DEFAULT]  what the ROM does (the original value is restored),
 *  - 120 / 240 / 360 / 480 Hz  for drivers whose rate can be chosen (profiles in `touch_profiles.conf`),
 *  - [MAX]      the highest rate the controller offers (the "game" / high polling mode; 2160-2560 Hz
 *               on the panels that advertise it).
 *
 * Every write is read back, so a driver that ignores it is reported, not trusted. Calls run on one
 * background thread, in order.
 */
object TouchRate {

    const val DEFAULT = "default"
    const val MAX = "max"

    /** Every preset, in the order the tile cycles through them. */
    val ALL = listOf(DEFAULT, "120", "240", "360", "480", MAX)

    private const val ASSET = "gs_touch.sh"
    private const val GUARD_EVERY_MS = 20_000L

    /** What the device supports: [profile] matched, and the [presets] it can do (always starts with [DEFAULT]). */
    class Caps(val supported: Boolean, val profile: String, val presets: List<String>)

    /** [ok] = the touch controller took the value; [verified] = it was read back; [error] = script error code. */
    class Result(val ok: Boolean, val verified: Boolean, val error: String?)

    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "gs-touch").apply { isDaemon = true }
    }
    private var lastGuard = 0L

    // ------------------------------------------------------------------ labels

    /** Name in dialogs. */
    fun labelRes(preset: String): Int = when (preset) {
        "120" -> R.string.touch_120
        "240" -> R.string.touch_240
        "360" -> R.string.touch_360
        "480" -> R.string.touch_480
        MAX -> R.string.touch_max
        else -> R.string.touch_default
    }

    /** Name on the tile (short). */
    fun shortRes(preset: String): Int =
        if (preset == DEFAULT) R.string.touch_default_short else labelRes(preset)

    // ------------------------------------------------------------------ support

    /** The last detection, or null when it has not run yet. */
    fun cached(prefs: Prefs): Caps? {
        val raw = prefs.touchCaps
        if (raw.isEmpty()) return null
        if (raw.startsWith("none")) return Caps(false, "none", emptyList())
        val parts = raw.split(';')
        val presets = parts.getOrElse(1) { "" }.split(',').filter { it in ALL }
        return Caps(presets.size > 1, parts[0], presets)
    }

    /** The preset to use in a game: the user's choice if this device can do it, else [DEFAULT]. */
    fun effective(prefs: Prefs): String {
        val caps = cached(prefs) ?: return DEFAULT
        return if (caps.supported && prefs.touchRate in caps.presets) prefs.touchRate else DEFAULT
    }

    /** Asks the device what it supports (root) and caches the answer. [done] runs on the worker thread. */
    fun refreshCaps(ctx: Context, prefs: Prefs, done: (() -> Unit)? = null) {
        val app = ctx.applicationContext
        worker.execute {
            val out = RootScripts.run(app, ASSET, "caps")
            if (out != null) {
                val profile = Regex("profile=(\\S+)").find(out)?.groupValues?.get(1) ?: "none"
                val presets = Regex("presets=(\\S+)").find(out)?.groupValues?.get(1)
                prefs.touchCaps = if (profile == "none" || presets == null) "none" else "$profile;$presets"
            }
            done?.invoke()
        }
    }

    // ------------------------------------------------------------------ control

    /** Applies [preset] ([DEFAULT] restores the ROM's value). [done] runs on the worker thread. */
    fun apply(ctx: Context, prefs: Prefs, preset: String, done: ((Result) -> Unit)? = null) {
        val app = ctx.applicationContext
        worker.execute {
            val result = if (preset == DEFAULT) restoreNow(app, prefs) else applyNow(app, prefs, preset)
            done?.invoke(result)
        }
    }

    fun restore(ctx: Context, prefs: Prefs, done: ((Result) -> Unit)? = null) {
        val app = ctx.applicationContext
        worker.execute {
            val result = restoreNow(app, prefs)
            done?.invoke(result)
        }
    }

    /**
     * Called from the monitor's poll, and right after the screen came on. A touch driver may put its
     * own rate back when the screen turns off or a launcher takes over: the script checks the node
     * and writes the preset again when it drifted. [force] skips the 20 s pause.
     */
    fun guard(ctx: Context, prefs: Prefs, force: Boolean = false) {
        if (prefs.touchApplied.isEmpty()) return
        val now = SystemClock.elapsedRealtime()
        if (!force && now - lastGuard < GUARD_EVERY_MS) return
        lastGuard = now
        val app = ctx.applicationContext
        worker.execute {
            if (prefs.touchApplied.isNotEmpty()) RootScripts.run(app, ASSET, "verify")
        }
    }

    // ------------------------------------------------------------------ internals

    private fun applyNow(ctx: Context, prefs: Prefs, preset: String): Result {
        val before = prefs.touchApplied
        prefs.touchApplied = preset // remembered first, so a restore is always tried after a cut-short apply
        val result = parse(RootScripts.run(ctx, ASSET, "apply $preset"))
        // a refused change leaves the controller as it was, so what was applied before stays applied
        if (!result.ok) prefs.touchApplied = before
        return result
    }

    private fun restoreNow(ctx: Context, prefs: Prefs): Result {
        if (prefs.touchApplied.isEmpty()) return Result(true, true, null)
        val result = parse(RootScripts.run(ctx, ASSET, "restore"))
        if (result.ok) prefs.touchApplied = ""
        return result
    }

    private fun parse(out: String?): Result {
        val line = out?.lines()?.firstOrNull { it.startsWith("OK:") || it.startsWith("ERR:") }
            ?: return Result(false, false, "noroot")
        if (line.startsWith("ERR:")) return Result(false, false, line.removePrefix("ERR:"))
        return Result(true, line.endsWith(":verified") || line.endsWith(":restored"), null)
    }
}
