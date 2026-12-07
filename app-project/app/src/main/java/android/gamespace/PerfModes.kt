package android.gamespace

import android.content.Context
import android.os.SystemClock
import java.util.concurrent.Executors

/**
 * Performance modes, applied with root:
 *
 *  - [DEFAULT]  Default ROM performance: nothing is changed (whatever was changed is put back).
 *  - [ECO]      CPU / GPU maximum frequencies capped, for cool and long sessions.
 *  - [BALANCE]  No caps, no pinned governor: a neutral, dynamic CPU / GPU setup.
 *  - [PERF]     Performance governor (or a raised minimum frequency) and a raised GPU minimum.
 *
 * The work is done by `assets/gs_perf.sh`, which discovers the CPU clusters and the GPU on its own
 * (cpufreq policies, devfreq / kgsl) and works with percentages of the hardware range, so it is
 * the same code on Snapdragon, Dimensity, Exynos, Tensor and Unisoc. Nodes a device does not have
 * are skipped. The original values are saved before the first change and restored afterwards.
 *
 * Every call runs on one background thread, in the order it was made, so a quick
 * "game ends, next app starts" never mixes two applies.
 */
object PerfModes {

    const val DEFAULT = 0
    const val ECO = 1
    const val BALANCE = 2
    const val PERF = 3

    /** Per-app profile value meaning "use the global mode". */
    const val GLOBAL = -1

    val ALL = listOf(DEFAULT, ECO, BALANCE, PERF)

    private const val ASSET = "gs_perf.sh"

    /** How often the active mode is checked against what the ROM may have changed. */
    private const val GUARD_EVERY_MS = 20_000L

    /** [cpu] / [gpu] = how many clusters / GPUs were adjusted (both 0 = nothing supported there). */
    class Result(val ok: Boolean, val cpu: Int, val gpu: Int) {
        val supported: Boolean get() = ok && (cpu > 0 || gpu > 0)
    }

    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "gs-perf").apply { isDaemon = true }
    }

    private var lastGuard = 0L

    // ------------------------------------------------------------------ labels

    /** Short name for chips and tiles. */
    fun labelRes(mode: Int): Int = when (mode) {
        ECO -> R.string.perf_eco
        BALANCE -> R.string.perf_balance
        PERF -> R.string.perf_perf
        else -> R.string.perf_default
    }

    /** Full name for dialogs and lists. */
    fun longLabelRes(mode: Int): Int = when (mode) {
        ECO -> R.string.perf_eco_long
        BALANCE -> R.string.perf_balance_long
        PERF -> R.string.perf_perf_long
        else -> R.string.perf_default_long
    }

    /** One line about what the mode does. */
    fun descRes(mode: Int): Int = when (mode) {
        ECO -> R.string.perf_eco_desc
        BALANCE -> R.string.perf_balance_desc
        PERF -> R.string.perf_perf_desc
        else -> R.string.perf_default_desc
    }

    // ------------------------------------------------------------------- control

    /**
     * Apply [mode] in the background. [DEFAULT] puts everything back instead. [done] is called
     * from the worker thread when the script finished (post to the UI thread if needed).
     */
    fun apply(ctx: Context, prefs: Prefs, mode: Int, done: ((Result) -> Unit)? = null) {
        val app = ctx.applicationContext
        worker.execute {
            val result = if (mode == DEFAULT) restoreNow(app, prefs) else applyNow(app, prefs, mode)
            done?.invoke(result)
        }
    }

    /** Put every CPU / GPU value back to what the ROM had (does nothing when nothing was applied). */
    fun restore(ctx: Context, prefs: Prefs, done: ((Result) -> Unit)? = null) {
        val app = ctx.applicationContext
        worker.execute {
            val result = restoreNow(app, prefs)
            done?.invoke(result)
        }
    }

    /**
     * Called from the monitor's poll. Every [GUARD_EVERY_MS] it asks the script to compare the
     * active mode with the kernel: vendor power daemons sometimes write their own values back.
     * A limit that only lowers a maximum (thermal throttling) is never fought.
     */
    fun guard(ctx: Context, prefs: Prefs) {
        if (prefs.perfApplied !in ECO..PERF) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastGuard < GUARD_EVERY_MS) return
        lastGuard = now
        val app = ctx.applicationContext
        worker.execute {
            if (prefs.perfApplied in ECO..PERF) runScript(app, "verify")
        }
    }

    /** What this device supports (cpu_clusters / governors / gpu_nodes). Blocking, never on the UI thread. */
    fun caps(ctx: Context): String? = runScript(ctx.applicationContext, "caps")

    // -------------------------------------------------------------------- internals

    private fun applyNow(ctx: Context, prefs: Prefs, mode: Int): Result {
        val name = when (mode) {
            ECO -> "eco"
            BALANCE -> "balance"
            else -> "perf"
        }
        // remembered before the script runs, so a restore is always tried even if this one is cut short
        prefs.perfApplied = mode
        return parse(runScript(ctx, "apply $name"))
    }

    private fun restoreNow(ctx: Context, prefs: Prefs): Result {
        if (prefs.perfApplied == -1) return Result(true, 0, 0)
        val result = parse(runScript(ctx, "restore"))
        if (result.ok) prefs.perfApplied = -1
        return result
    }

    private fun parse(out: String?): Result {
        val line = out?.lines()?.firstOrNull { it.startsWith("OK:") || it.startsWith("ERR:") }
        if (line == null || !line.startsWith("OK:")) return Result(false, 0, 0)
        fun count(key: String): Int =
            Regex("$key=(\\d+)").find(line)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        return Result(true, count("cpu"), count("gpu"))
    }

    private fun runScript(ctx: Context, args: String): String? = RootScripts.run(ctx, ASSET, args)
}
