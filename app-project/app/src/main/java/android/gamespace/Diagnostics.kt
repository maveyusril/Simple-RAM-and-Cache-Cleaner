package android.gamespace

/**
 * Writes /sdcard/Download/GameSpace-diag.txt with everything needed to see why FPS or GPU
 * show "--" on a given device (SurfaceFlinger layers, latency data, timestats, GPU nodes).
 * Run it from the panel while the game is open. Needs root.
 */
object Diagnostics {
    private const val FILE = "/storage/emulated/0/Download/GameSpace-diag.txt"

    fun run(pkg: String?): Boolean {
        val p = (pkg ?: "SurfaceView").replace("'", "").replace("\"", "")
        val gpu = Sampler.GPU_PATHS.joinToString(" ")

        // "§" stands for "$" (Kotlin raw strings would try to interpolate it)
        val script = """
mkdir -p /storage/emulated/0/Download
{
echo "== GameSpace diagnostics"
date
echo "== device"
getprop ro.product.manufacturer
getprop ro.product.model
getprop ro.build.version.release
getprop ro.build.version.sdk
getprop ro.board.platform
getprop ro.hardware
getprop ro.soc.model
echo "== game package: @PKG@"
echo "== surfaceflinger layers matching the game (cleaned names)"
dumpsys SurfaceFlinger --list | grep -F "@PKG@" | sed -E -e 's/^RequestedLayerState\{//' -e 's/ (parentId|relativeParentId|z)=.*§//' -e 's/\}§//' | head -20
echo "== latency per layer (first 3 and last 3 lines each)"
dumpsys SurfaceFlinger --list | grep -F "@PKG@" | sed -E -e 's/^RequestedLayerState\{//' -e 's/ (parentId|relativeParentId|z)=.*§//' -e 's/\}§//' | head -8 | while IFS= read -r l; do
  echo "-- layer: §l"
  dumpsys SurfaceFlinger --latency "§l" > /data/local/tmp/gs_lat.txt
  wc -l < /data/local/tmp/gs_lat.txt
  head -3 /data/local/tmp/gs_lat.txt
  echo "   ..."
  tail -3 /data/local/tmp/gs_lat.txt
done
rm -f /data/local/tmp/gs_lat.txt
echo "== uptime / monotonic clock (ns) for comparing with the timestamps above"
cat /proc/uptime
echo "== timestats"
dumpsys SurfaceFlinger --timestats -enable
sleep 2
dumpsys SurfaceFlinger --timestats -dump > /data/local/tmp/gs_ts.txt
grep -n -B1 -A6 -F "@PKG@" /data/local/tmp/gs_ts.txt | head -60
rm -f /data/local/tmp/gs_ts.txt
echo "== gpu nodes"
for p in @GPU@; do
  if [ -r "§p" ]; then echo "-- §p"; head -c 300 "§p"; echo; fi
done
echo "== mediatek: ged + fpsgo + devfreq values"
for f in /sys/kernel/ged/hal/gpu_fps /sys/kernel/ged/hal/gpu_sum_loading /sys/kernel/ged/hal/current_freqency /sys/kernel/ged/hal/gpu_power_state; do
  echo "-- §f"; head -c 300 "§f" 2>&1
done
for d in /sys/kernel/fpsgo/fstb /sys/kernel/fpsgo/common /sys/kernel/fpsgo/fbt /sys/kernel/fpsgo/xgf /sys/kernel/fpsgo/composer /sys/class/devfreq/13000000.mali; do
  echo "-- dir §d"; ls "§d" 2>&1 | head -40
  for f in §(ls "§d" 2>/dev/null | head -40); do
    if [ -f "§d/§f" ] && [ -r "§d/§f" ]; then echo "---- §d/§f"; head -c 400 "§d/§f" 2>&1; echo; fi
  done
done
echo "== touch sampling rate (gs_touch.sh)"
sh /data/adb/gamespace/gs_touch.sh discover 2>&1 | head -60
tail -n 10 /data/adb/gamespace/touch.log 2>&1
echo "== keyboard / input focus"
dumpsys input_method 2>&1 | grep -E 'mInputShown|mCurId|mCurTokenDisplayId|mCurFocusedWindow|mShowRequested|mImeWindowVis' | head -12
dumpsys activity activities 2>&1 | grep -E 'mTopFocusedDisplayId|topDisplayFocusedRootTask|topDisplayFocusedStack|ResumedActivity' | head -12
dumpsys window 2>&1 | grep -E 'mCurrentFocus|mFocusedApp|mTopFocusedDisplayId|mImeShowing' | head -12
echo "== audio focus (who holds it; who is blocked)"
dumpsys audio 2>&1 | sed -n '/Audio Focus stack/,/^$/p' | head -40
for pkg in com.zhiliaoapp.musically com.google.android.youtube; do
  echo "-- §pkg: §(cmd appops get --user 0 §pkg TAKE_AUDIO_FOCUS 2>&1 | head -2)"
done
echo "== performance modes (gs_perf.sh)"
sh /data/adb/gamespace/gs_perf.sh caps 2>&1
cat /data/adb/gamespace/perf.state 2>&1 | head -20
for d in /sys/devices/system/cpu/cpufreq/policy*; do
  [ -d "§d" ] || continue
  echo "-- §d gov=§(cat §d/scaling_governor 2>&1) avail=§(cat §d/scaling_available_governors 2>&1) min=§(cat §d/scaling_min_freq 2>&1) max=§(cat §d/scaling_max_freq 2>&1) hw=§(cat §d/cpuinfo_min_freq 2>&1)-§(cat §d/cpuinfo_max_freq 2>&1)"
done
echo "-- devfreq"
ls /sys/class/devfreq 2>&1 | head -30
echo "-- perf.log (last lines)"
tail -n 15 /data/adb/gamespace/perf.log 2>&1
echo "== directory listings"
for d in /sys/kernel/ged/hal /sys/kernel/gpu /proc/mali /proc/gpufreq /sys/class/kgsl/kgsl-3d0 /sys/class/drm/sde-crtc-0 /sys/kernel/fpsgo /sys/class/devfreq; do
  echo "-- §d"
  ls "§d" 2>&1 | head -40
done
} > "@FILE@" 2>&1
echo done
""".replace('§', '$')
            .replace("@PKG@", p)
            .replace("@GPU@", gpu)
            .replace("@FILE@", FILE)

        return Root.run(script) != null
    }
}
