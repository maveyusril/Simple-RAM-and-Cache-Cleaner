package android.gamespace

import android.content.Context
import android.os.Build
import android.os.Looper
import android.telephony.TelephonyManager

/**
 * SIM Options (Quick Tools): power one SIM slot down so a game only sees one radio.
 * Mode 0 = default (SIM 1 + SIM 2 on), 1 = SIM 1 only, 2 = SIM 2 only.
 *
 * Uses TelephonyManager.setSimPowerStateForSlot (Android 11+, needs MODIFY_PHONE_STATE, which the
 * module whitelists for this priv-app). If the in-app call is refused (hidden-API policy or
 * missing permission), the same call is made from a root `app_process` helper ([SimShell]).
 * Never call on the main thread.
 */
object SimControl {

    private const val POWER_DOWN = 0
    private const val POWER_UP = 1
    const val OK_MARK = "GS_SIM_OK"

    fun slotCount(ctx: Context): Int = try {
        @Suppress("DEPRECATION")
        ctx.getSystemService(TelephonyManager::class.java)?.phoneCount ?: 1
    } catch (_: Exception) {
        1
    }

    /** Desired power state per slot for a mode. */
    fun wanted(mode: Int): IntArray = when (mode) {
        1 -> intArrayOf(POWER_UP, POWER_DOWN)
        2 -> intArrayOf(POWER_DOWN, POWER_UP)
        else -> intArrayOf(POWER_UP, POWER_UP)
    }

    fun apply(ctx: Context, mode: Int): Boolean {
        val want = wanted(mode)
        return viaApp(ctx, want) || viaRoot(ctx, want)
    }

    private fun viaApp(ctx: Context, want: IntArray): Boolean = try {
        if (Build.VERSION.SDK_INT < 30) {
            false
        } else {
            val tm = ctx.getSystemService(TelephonyManager::class.java)
            setPower(tm, want)
            true
        }
    } catch (_: Throwable) {
        false
    }

    private fun viaRoot(ctx: Context, want: IntArray): Boolean {
        val cmd = "CLASSPATH=${ctx.packageCodePath} app_process /system/bin " +
            "android.gamespace.SimShell ${want[0]} ${want[1]} 2>&1"
        return Root.run(cmd)?.contains(OK_MARK) == true
    }

    /** Power up the wanted SIM first, then power down the other one. */
    internal fun setPower(tm: TelephonyManager, want: IntArray) {
        val m = TelephonyManager::class.java.getMethod(
            "setSimPowerStateForSlot", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType
        )
        val order = want.indices.sortedByDescending { want[it] }
        for (slot in order) m.invoke(tm, slot, want[slot])
    }
}

/**
 * Runs as root through `app_process` (see [SimControl.viaRoot]): builds a system Context without
 * an app process, so no hidden-API or permission limits apply, then switches the SIM slots.
 */
object SimShell {
    @JvmStatic
    fun main(args: Array<String>) {
        try {
            val want = intArrayOf(args[0].toInt(), args[1].toInt())
            if (Looper.getMainLooper() == null) Looper.prepareMainLooper()
            val at = Class.forName("android.app.ActivityThread")
            val thread = at.getMethod("systemMain").invoke(null)
            val sys = at.getMethod("getSystemContext").invoke(thread) as Context
            val tm = sys.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
            SimControl.setPower(tm, want)
            println(SimControl.OK_MARK)
        } catch (t: Throwable) {
            println("GS_SIM_ERR $t")
        }
        System.exit(0)
    }
}
