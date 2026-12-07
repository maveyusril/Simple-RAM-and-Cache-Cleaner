package android.gamespace

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kotlin.math.max
import kotlin.math.roundToInt

data class Stats(
    val fps: Int,
    val cpu: Int,
    val gpu: Int,
    val ramPct: Int,
    val ramUsedMb: Long,
    val ramTotalMb: Long,
    val battery: Int,
    val temp: Float,
    /** Fastest CPU core clock in MHz (-1 = unknown). */
    val cpuMhz: Int = -1,
    /** Current GPU clock in MHz (-1 = unknown). */
    val gpuMhz: Int = -1
)

/**
 * Samples FPS / CPU / GPU / RAM / battery once per second on a background thread.
 * FPS, CPU and GPU need root; values that cannot be read are reported as -1 and shown as "--".
 *
 * FPS sources (works on Snapdragon and MediaTek, whose SurfaceFlinger exposes different data):
 *  - `dumpsys SurfaceFlinger --latency <layer>`: per-frame present timestamps. The game's
 *    layer is the one that presented a frame most recently (an old, idle layer still holds
 *    up to 128 stale frames, so "most frames" would pick the wrong one).
 *  - `dumpsys SurfaceFlinger --timestats`: per-layer frame counters, used when latency
 *    data is missing or says 0.
 *  - display driver measured_fps (Qualcomm only), only when nothing else is available.
 */
class Sampler(private val ctx: Context, private val onStats: (Stats) -> Unit) {

    @Volatile
    var gamePkg: String? = null

    @Volatile
    private var running = false
    private var gen = 0
    private val main = Handler(Looper.getMainLooper())
    private val am = ctx.getSystemService(ActivityManager::class.java)

    // CPU
    private var lastTotal = 0L
    private var lastIdle = 0L

    // GPU
    private var gpuPaths: List<String>? = null
    private var gpuZeroStreak = 0
    private var gpuEverNonZero = false
    private var gpuSamples = 0
    private var gpuFreqDir: String? = null
    private var gpuFreqProbed = false
    private var psOn = -1L
    private var psIdle = -1L
    private var psOff = -1L

    // FPS
    private var fpsPkg: String? = null
    private var fpsLayer: String? = null
    private var layerCheckedAt = 0L
    private var lastNewest = 0L
    private var tsEnabled = false
    private var tsLastTime = 0L
    private val tsLastFrames = HashMap<String, Long>()

    fun start() {
        if (running) return
        running = true
        psOn = -1L // GPU power-state deltas start fresh
        val g = ++gen
        val t = Thread { loop(g) }
        t.isDaemon = true
        t.start()
    }

    fun stop() {
        running = false
        gen++
    }

    private fun loop(g: Int) {
        while (running && g == gen) {
            val t0 = SystemClock.elapsedRealtime()
            try {
                val s = sample()
                main.post { if (running && g == gen) onStats(s) }
            } catch (_: Exception) {
            }
            val left = 1000 - (SystemClock.elapsedRealtime() - t0)
            if (left > 0) {
                try {
                    Thread.sleep(left)
                } catch (_: InterruptedException) {
                    return
                }
            }
        }
    }

    private fun sample(): Stats {
        var cpu = -1
        var gpu = -1
        var fps = -1
        var cpuMhz = -1
        var gpuMhz = -1

        val pkg = gamePkg
        if (pkg != null) {
            if (gpuPaths == null) gpuPaths = probeGpu()
            if (!gpuFreqProbed) {
                gpuFreqProbed = true
                gpuFreqDir = RootSession.exec(
                    "ls -d /sys/class/devfreq/*mali* /sys/class/devfreq/*gpu* /sys/class/devfreq/*kgsl* 2>/dev/null | head -n 1"
                )?.trim()?.takeIf { it.startsWith("/") }
            }

            val cmd = StringBuilder("head -n 1 /proc/stat\n")
            for (p in gpuPaths.orEmpty()) {
                cmd.append("echo '").append(MARK).append(p).append("'\n")
                cmd.append("cat '").append(p).append("' 2>/dev/null\n")
            }
            val fdir = gpuFreqDir
            if (fdir != null) {
                cmd.append("echo '").append(FMARK).append("'\n")
                cmd.append("cat '$fdir/cur_freq' '$fdir/min_freq' '$fdir/max_freq' 2>/dev/null\n")
            }
            // CPU clocks (kHz, one line per core) go last, behind their own marker
            cmd.append("echo '").append(CMARK).append("'\n")
            cmd.append("cat /sys/devices/system/cpu/cpu[0-9]*/cpufreq/scaling_cur_freq 2>/dev/null\n")
            val out = RootSession.exec(cmd.toString())
            var freqPct = -1
            if (out != null) {
                val allRaw = out.lines()
                val ci = allRaw.indexOf(CMARK)
                val all = if (ci >= 0) allRaw.subList(0, ci) else allRaw
                if (ci >= 0) {
                    val khz = allRaw.subList(ci + 1, allRaw.size).mapNotNull { it.trim().toLongOrNull() }.maxOrNull()
                    if (khz != null && khz > 0) cpuMhz = toMhz(khz)
                }
                val cut = all.indexOf(FMARK)
                val lines = if (cut >= 0) all.subList(0, cut) else all
                if (cut >= 0) {
                    val f = all.subList(cut + 1, all.size).mapNotNull { it.trim().toLongOrNull() }
                    if (f.isNotEmpty() && f[0] > 0) gpuMhz = toMhz(f[0])
                    if (f.size >= 3 && f[2] > f[1]) {
                        freqPct = (((f[0] - f[1]) * 100) / (f[2] - f[1])).toInt().coerceIn(0, 100)
                    }
                }
                if (lines.isNotEmpty()) cpu = parseCpu(lines[0])
                gpu = parseGpuBlocks(lines.drop(1))
            }
            // Some chips (e.g. MediaTek Dimensity 8400) expose a load node that always reads 0.
            // If it never moves, the GPU clock position between min and max is the best estimate.
            gpuSamples++
            if (gpu > 0) gpuEverNonZero = true
            gpu = when {
                gpuEverNonZero -> gpu
                gpuSamples >= 4 && freqPct >= 0 -> freqPct
                else -> deadGpuFilter(gpu)
            }
            fps = readFps(pkg)
        }

        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        val total = if (mi.totalMem > 0) mi.totalMem else 1L
        val used = total - mi.availMem

        val b = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = b?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val temp = (b?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10f

        return Stats(
            fps, cpu, gpu,
            (used * 100 / total).toInt(),
            used / 1_048_576, total / 1_048_576,
            level, temp,
            cpuMhz, gpuMhz
        )
    }

    // ===================================================================== CPU

    private fun parseCpu(text: String): Int {
        val nums = text.trim().split(Regex("\\s+")).drop(1).mapNotNull { it.toLongOrNull() }
        if (nums.size < 5) return -1
        val idle = nums[3] + nums[4]
        val total = nums.take(8).sum()
        val dt = total - lastTotal
        val di = idle - lastIdle
        val first = lastTotal == 0L
        lastTotal = total
        lastIdle = idle
        if (first || dt <= 0) return -1
        return (((dt - di) * 100) / dt).toInt().coerceIn(0, 100)
    }

    // ===================================================================== GPU

    /** Every known GPU-load node that exists on this device (max 6). Null = root not ready yet. */
    private fun probeGpu(): List<String>? {
        val cmd = "for p in " + GPU_PATHS.joinToString(" ") +
            "; do if [ -r \"\$p\" ]; then echo \"\$p\"; fi; done"
        val out = RootSession.exec(cmd) ?: return null
        return out.lines().map { it.trim() }.filter { it.startsWith("/") }.take(6)
    }

    private fun parseGpuBlocks(lines: List<String>): Int {
        var best = -1
        var path: String? = null
        val sb = StringBuilder()

        fun flush() {
            val p = path
            if (p != null) best = max(best, parseGpu(sb.toString(), p))
            sb.setLength(0)
        }

        for (l in lines) {
            if (l.startsWith(MARK)) {
                flush()
                path = l.substring(MARK.length)
            } else {
                sb.append(l).append('\n')
            }
        }
        flush()
        return best
    }

    /**
     * MediaTek (newer Dimensity): gpu_utilization stays at "0 0 100", but ged/hal/gpu_power_state
     * keeps cumulative "on / idle / off" times. The share of "on" between two samples is the GPU load.
     */
    private fun parsePowerState(text: String): Int {
        fun field(name: String) =
            Regex("\\b$name:\\s*(\\d+)").find(text)?.groupValues?.get(1)?.toLongOrNull()
        val on = field("on") ?: return -1
        val idle = field("idle") ?: return -1
        val off = field("off") ?: 0L
        val pOn = psOn
        val pIdle = psIdle
        val pOff = psOff
        psOn = on
        psIdle = idle
        psOff = off
        if (pOn < 0) return -1
        val dOn = on - pOn
        val all = dOn + (idle - pIdle) + (off - pOff)
        return if (dOn < 0 || all <= 0) -1 else ((dOn * 100) / all).toInt().coerceIn(0, 100)
    }

    private fun parseGpu(text: String, path: String): Int {
        if (path.endsWith("gpu_power_state")) return parsePowerState(text)
        val nums = Regex("\\d+").findAll(text).map { it.value.toLong() }.toList()
        if (nums.isEmpty()) return -1
        // Adreno "gpubusy": "<busy> <total>" counters
        if (path.endsWith("gpubusy") && nums.size >= 2) {
            return if (nums[1] > 0) ((nums[0] * 100) / nums[1]).toInt().coerceIn(0, 100) else -1
        }
        // everything else: the first number is a percentage (ignore nodes that return something else)
        return if (nums[0] in 0..100) nums[0].toInt() else -1
    }

    /**
     * Some kernels expose a GPU node that exists but always reads 0 (the real load is somewhere
     * else). A flat 0% for a long time while a game runs is shown as "--" instead of a fake 0%.
     */
    private fun deadGpuFilter(gpu: Int): Int {
        if (gpu == 0) {
            gpuZeroStreak++
            if (gpuZeroStreak >= 8) return -1
        } else {
            gpuZeroStreak = 0
        }
        return gpu
    }

    // ===================================================================== FPS

    private fun readFps(pkg: String): Int {
        if (fpsPkg != pkg) {
            fpsPkg = pkg
            fpsLayer = null
            lastNewest = 0L
            layerCheckedAt = 0L
            tsLastFrames.clear()
        }

        val lat = fpsLatency(pkg)
        // missing or 0 from latency: cross-check with the frame counters
        val ts = if (lat <= 0) fpsTimeStats(pkg) else -1
        val best = max(lat, ts)
        if (best >= 0) return best
        return fpsDisplay()
    }

    // ---- SurfaceFlinger --latency

    private class Lat(val newest: Long, val count: Int)

    private fun validTs(t: Long) = t > 0 && t < Long.MAX_VALUE / 2

    /** Newest present time and the number of frames in the last second, or null without data. */
    private fun parseLatency(text: String): Lat? {
        val stamps = ArrayList<Long>()
        for (line in text.lines().drop(1)) {
            val cols = line.trim().split(Regex("\\s+"))
            if (cols.size < 3) continue
            val a = cols[1].toLongOrNull()
            val b = cols[2].toLongOrNull()
            val ts = when {
                a != null && validTs(a) -> a
                b != null && validTs(b) -> b
                else -> null
            } ?: continue
            stamps.add(ts)
        }
        if (stamps.isEmpty()) return null
        stamps.sort()
        val newest = stamps.last()
        val recent = stamps.filter { it > newest - 1_000_000_000L }
        val n = recent.size
        // rate over the real time span, so a ring covering <1 s (120 fps) or gaps do not undercount
        val span = recent.last() - recent.first()
        val fps = if (n >= 3 && span >= 100_000_000L) ((n - 1) * 1_000_000_000.0 / span).toInt() else n
        return Lat(newest, fps)
    }

    /**
     * Android 16+ prints layers as "RequestedLayerState{<name> parentId=.. z=..}" in
     * `--list`, and `--latency` only understands the bare <name>. Older versions print the
     * name alone, which passes through unchanged.
     */
    fun cleanLayerName(line: String): String {
        val t = line.trim()
        return LAYER_RE.find(t)?.groupValues?.get(1)?.trim() ?: t
    }

    private fun findLayers(pkg: String): List<String> {
        val out = RootSession.exec("dumpsys SurfaceFlinger --list") ?: return emptyList()
        val all = out.lines().map { cleanLayerName(it) }
            .filter { it.isNotEmpty() && it.contains(pkg) }
            .filter {
                !it.startsWith("Background") && !it.contains("Letterbox") &&
                    !it.contains("Bounds for") && !it.contains("InputSink") &&
                    !it.startsWith("ActivityRecord")
            }
        val views = all.filter { it.contains("SurfaceView") }
        return (views + all.filter { !it.contains("SurfaceView") }).distinct().take(8)
    }

    /** Latency of one layer; retries once without the trailing "#id" some versions do not accept. */
    private fun latencyOf(name: String): Pair<String, Lat>? {
        val names = listOf(name, name.replace(Regex("#\\d+$"), "")).distinct()
        for (n in names) {
            val out = RootSession.exec("dumpsys SurfaceFlinger --latency '$n'") ?: continue
            val lat = parseLatency(out) ?: continue
            return Pair(n, lat)
        }
        return null
    }

    /** The layer that presented a frame most recently is the one the game is drawing to. */
    private fun pickLayer(pkg: String): String? {
        var best: String? = null
        var bestNewest = 0L
        var bestCount = 0
        for (cand in findLayers(pkg)) {
            val (name, lat) = latencyOf(cand) ?: continue
            if (lat.newest > bestNewest || (lat.newest == bestNewest && lat.count > bestCount)) {
                best = name
                bestNewest = lat.newest
                bestCount = lat.count
            }
        }
        return best
    }

    private fun fpsLatency(pkg: String): Int {
        val now = SystemClock.elapsedRealtime()
        var layer = fpsLayer
        if (layer == null || now - layerCheckedAt > 5000) {
            val picked = pickLayer(pkg)
            layerCheckedAt = now
            if (picked != null) {
                if (picked != layer) lastNewest = 0L
                layer = picked
                fpsLayer = picked
            }
        }
        if (layer == null) return -1

        val out = RootSession.exec("dumpsys SurfaceFlinger --latency '$layer'") ?: return -1
        val lat = parseLatency(out)
        if (lat == null) {
            fpsLayer = null
            return -1
        }
        // no new frame since the last sample: paused, or we are on an idle layer (look again)
        val stale = lat.newest == lastNewest
        lastNewest = lat.newest
        if (stale) {
            layerCheckedAt = 0L
            return 0
        }
        return lat.count.coerceAtMost(480)
    }

    // ---- SurfaceFlinger --timestats

    private fun parseTimeStats(text: String, pkg: String): Map<String, Long> {
        val map = HashMap<String, Long>()
        var layer: String? = null
        var pkgField: String? = null
        for (raw in text.lines()) {
            val line = raw.trim()
            if (line.startsWith("layerName")) {
                layer = line.substringAfter("=", "").trim()
                pkgField = null
            } else if (line.startsWith("packageName")) {
                pkgField = line.substringAfter("=", "").trim()
            } else if (line.startsWith("totalFrames")) {
                val n = line.substringAfter("=", "").trim().toLongOrNull()
                val l = layer
                if (l != null && n != null && (l.contains(pkg) || pkgField == pkg)) map[l] = n
                layer = null
            }
        }
        return map
    }

    private fun fpsTimeStats(pkg: String): Int {
        if (!tsEnabled) {
            RootSession.exec("dumpsys SurfaceFlinger --timestats -enable")
            tsEnabled = true
        }
        val out = RootSession.exec("dumpsys SurfaceFlinger --timestats -dump") ?: return -1
        val now = SystemClock.elapsedRealtime()
        val frames = parseTimeStats(out, pkg)
        val dt = (now - tsLastTime) / 1000.0
        val hadBaseline = tsLastFrames.isNotEmpty() && dt in 0.2..4.0

        var best = -1.0
        if (hadBaseline) {
            for ((name, total) in frames) {
                val prev = tsLastFrames[name] ?: continue
                if (total >= prev) best = max(best, (total - prev) / dt)
            }
        }
        tsLastFrames.clear()
        tsLastFrames.putAll(frames)
        tsLastTime = now
        return if (best < 0) -1 else best.roundToInt().coerceIn(0, 240)
    }

    // ---- Qualcomm display driver (display commit rate, close to game FPS on VRR panels)

    private fun fpsDisplay(): Int {
        val out = RootSession.exec(
            "for f in /sys/class/drm/sde-crtc-0/measured_fps /sys/class/graphics/fb0/measured_fps; do " +
                "if [ -r \"\$f\" ]; then cat \"\$f\"; break; fi; done"
        ) ?: return -1
        val withLabel = Regex("fps:\\s*([0-9]+(?:\\.[0-9]+)?)").find(out)?.groupValues?.get(1)
        val bare = Regex("^\\s*([0-9]+(?:\\.[0-9]+)?)").find(out)?.groupValues?.get(1)
        val v = (withLabel ?: bare)?.toFloatOrNull() ?: return -1
        return v.roundToInt().coerceIn(0, 240)
    }

    companion object {
        private const val MARK = "@@P:"
        private const val FMARK = "@@F"
        private const val CMARK = "@@C"

        /** Kernel clock nodes report Hz (GPU devfreq) or kHz (cpufreq); the HUD wants MHz. */
        private fun toMhz(v: Long): Int = when {
            v >= 10_000_000L -> (v / 1_000_000L).toInt() // Hz
            v >= 10_000L -> (v / 1_000L).toInt()         // kHz
            else -> v.toInt()                            // already MHz
        }
        private val LAYER_RE = Regex("^RequestedLayerState\\{(.*?)(?: (?:parentId|relativeParentId|z)=.*)?\\}$")

        /** Known GPU-load nodes: Adreno (kgsl), MediaTek (ged / mali), Exynos / generic devfreq. */
        val GPU_PATHS = listOf(
            "/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage",
            "/sys/class/kgsl/kgsl-3d0/devfreq/gpu_load",
            "/sys/class/kgsl/kgsl-3d0/gpubusy",
            "/sys/kernel/ged/hal/gpu_utilization",
            "/sys/kernel/debug/ged/hal/gpu_utilization",
            "/sys/module/ged/parameters/gpu_loading",
            "/sys/kernel/ged/hal/gpu_power_state",
            "/proc/mali/utilization",
            "/sys/kernel/gpu/gpu_busy",
            "/sys/class/misc/mali0/device/utilisation",
            "/sys/devices/platform/soc/*.mali/utilisation",
            "/sys/devices/platform/*.mali/utilization",
            "/sys/class/devfreq/*mali*/load",
            "/sys/class/devfreq/*gpu*/load"
        )
    }
}
