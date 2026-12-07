package android.gamespace

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Bypass Charging: the battery stops charging while the charger keeps powering the phone (root).
 *
 * Every device exposes this through a different kernel switch, so a list of known switches is
 * tried in order. A switch is only accepted when the battery really stops charging (checked
 * through the battery status while a charger is connected). Extra switches for devices that are
 * not in the list can be added to [CUSTOM_FILE], one per line: `path|bypass_value|normal_value`.
 *
 * The state is shared by the game panel tile and the system quick tile ([BypassTileService]).
 */
object BypassCharging {

    enum class Result { ON, OFF, NO_ROOT, NO_NODE, NOT_WORKING }

    private class Node(val path: String, val bypass: String, val normal: String)

    /** Charge-disable switches first (charger still powers the phone), input-suspend switches last. */
    private val BUILTIN = listOf(
        Node("/sys/class/power_supply/battery/charging_enabled", "0", "1"),
        Node("/sys/class/power_supply/battery/battery_charging_enabled", "0", "1"),
        Node("/sys/class/power_supply/battery/mmi_charging_enable", "0", "1"),
        Node("/sys/class/power_supply/battery/charge_disable", "1", "0"),
        Node("/sys/class/power_supply/battery/batt_slate_mode", "1", "0"),
        Node("/proc/mtk_battery_cmd/current_cmd", "0 1", "0 0"),
        Node("/sys/devices/platform/google,charger/charge_disable", "1", "0"),
        Node("/sys/class/power_supply/battery/input_suspend", "1", "0"),
        Node("/sys/class/qcom-battery/input_suspend", "1", "0"),
        Node("/sys/kernel/debug/google_charger/input_suspend", "1", "0")
    )

    const val CUSTOM_FILE = "/data/adb/gamespace/bypass_nodes.conf"

    /** Called (on the main thread) whenever the bypass state changed. */
    val listeners = CopyOnWriteArrayList<() -> Unit>()

    @Volatile
    var busy = false
        private set

    private val main = Handler(Looper.getMainLooper())

    fun notifyChanged() {
        for (l in listeners) {
            try {
                l()
            } catch (_: Exception) {
            }
        }
    }

    fun toggle(ctx: Context, done: ((Result) -> Unit)? = null) =
        set(ctx, !Prefs(ctx).bypassOn, done)

    /** Runs on its own thread (root). [done] is called on the main thread. */
    fun set(ctx: Context, on: Boolean, done: ((Result) -> Unit)? = null) {
        if (busy) return
        busy = true
        val app = ctx.applicationContext
        Thread {
            val r = try {
                if (on) enable(app) else disable(app)
            } catch (_: Exception) {
                Result.NOT_WORKING
            }
            busy = false
            main.post {
                notifyChanged()
                done?.invoke(r)
            }
        }.start()
    }

    /** Kernel switches are reset by a reboot: forget a bypass that was switched on before it. */
    fun reconcile(ctx: Context) {
        val p = Prefs(ctx)
        if (p.bypassOn && bootCount(ctx) != p.bypassBoot) {
            p.bypassOn = false
            notifyChanged()
        }
    }

    /** Bypass is switched on AND the battery is really not charging while a charger is connected. */
    fun isWorking(ctx: Context, intent: Intent? = null): Boolean {
        if (!Prefs(ctx).bypassOn) return false
        val i = intent ?: battery(ctx) ?: return false
        val plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        val charging = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1) == BatteryManager.BATTERY_STATUS_CHARGING
        return plugged && !charging
    }

    // ================================================================ internals

    private fun enable(ctx: Context): Result {
        val prefs = Prefs(ctx)
        val nodes = candidates(prefs) ?: return Result.NO_ROOT
        if (nodes.isEmpty()) return Result.NO_NODE

        // A switch can only be proven while the battery is charging right now.
        val canVerify = isCharging(ctx)
        for (n in nodes) {
            if (!write(n.path, n.bypass)) continue
            if (!canVerify) return saveOn(ctx, prefs, n)
            SystemClock.sleep(2500)
            if (!isCharging(ctx)) return saveOn(ctx, prefs, n)
            write(n.path, n.normal) // did nothing: put it back and try the next switch
        }
        return Result.NOT_WORKING
    }

    private fun saveOn(ctx: Context, prefs: Prefs, n: Node): Result {
        prefs.bypassNode = n.path
        prefs.bypassBoot = bootCount(ctx)
        prefs.bypassOn = true
        return Result.ON
    }

    private fun disable(ctx: Context): Result {
        val prefs = Prefs(ctx)
        val nodes = candidates(prefs) ?: return Result.NO_ROOT
        val cached = prefs.bypassNode
        val targets = nodes.filter { it.path == cached }.ifEmpty { nodes }
        for (n in targets) write(n.path, n.normal)
        prefs.bypassOn = false
        return Result.OFF
    }

    /** Existing switches (custom file first, last working one before the rest); null = no root. */
    private fun candidates(prefs: Prefs): List<Node>? {
        val all = ArrayList<Node>()
        val custom = Root.run("cat $CUSTOM_FILE 2>/dev/null") ?: return null
        for (line in custom.lines()) {
            val t = line.trim()
            if (t.isEmpty() || t.startsWith("#")) continue
            val p = t.split("|")
            if (p.size == 3 && p[0].trim().startsWith("/") && !p[0].contains('\'') && !p[1].contains('\'') && !p[2].contains('\'')) {
                all.add(Node(p[0].trim(), p[1].trim(), p[2].trim()))
            }
        }
        all.addAll(BUILTIN)

        val script = all.joinToString("; ") { "[ -e '${it.path}' ] && echo '${it.path}'" }
        val found = Root.run(script)?.lines()?.map { it.trim() }?.toSet() ?: return null
        val list = all.filter { it.path in found }.distinctBy { it.path }.toMutableList()

        val cached = prefs.bypassNode
        val i = list.indexOfFirst { it.path == cached }
        if (i > 0) list.add(0, list.removeAt(i))
        return list
    }

    private fun write(path: String, value: String): Boolean =
        Root.run("echo '$value' > '$path' && echo GS_OK")?.contains("GS_OK") == true

    private fun battery(ctx: Context): Intent? =
        ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))

    private fun isCharging(ctx: Context): Boolean {
        val i = battery(ctx) ?: return false
        return i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0 &&
            i.getIntExtra(BatteryManager.EXTRA_STATUS, -1) == BatteryManager.BATTERY_STATUS_CHARGING
    }

    private fun bootCount(ctx: Context): Int =
        Settings.Global.getInt(ctx.contentResolver, Settings.Global.BOOT_COUNT, -1)
}
