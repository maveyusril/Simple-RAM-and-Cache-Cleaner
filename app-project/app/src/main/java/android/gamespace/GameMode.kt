package android.gamespace

import android.app.ActivityManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.media.AudioManager
import android.provider.Settings

/**
 * Applies / reverts everything that "game mode" does.
 * All previous values are persisted in [Prefs] so they can be restored even after a crash.
 */
class GameMode(private val ctx: Context, private val prefs: Prefs) {

    private val nm = ctx.getSystemService(NotificationManager::class.java)
    private val am = ctx.getSystemService(ActivityManager::class.java)
    private val audio = ctx.getSystemService(AudioManager::class.java)

    fun hasSavedState(): Boolean =
        prefs.savedFilter != -1 ||
            prefs.savedHeadsUp != -1 ||
            prefs.savedPeak.isNotEmpty() ||
            prefs.savedRinger != -1 ||
            prefs.savedBackL.isNotEmpty() ||
            prefs.savedDualAlways != -1 ||
            prefs.savedMic != -1 ||
            prefs.bypassBeforeGame != -1 ||
            prefs.savedInvert != -1 ||
            prefs.simMode != 0 ||
            prefs.filterApplied

    fun enter(game: String) {
        // remember whether Bypass Charging was already on, so only a bypass started in-game is undone on exit
        if (prefs.bypassBeforeGame == -1) prefs.bypassBeforeGame = if (prefs.bypassOn) 1 else 0
        if (prefs.dnd) setDnd(true)
        if (prefs.blockHeadsUp) setHeadsUp(true)
        if (prefs.cleanRam) Thread { cleanRam(game) }.start()
        applyPerf(prefs.effectivePerf(game))
        applyTouch()
        if (prefs.gestureGuard) setGestureGuard(true)
    }

    fun exit() {
        setDnd(false)
        setHeadsUp(false)
        restoreRinger()
        restoreRefresh()
        setGestureGuard(false)
        if (prefs.savedDualAlways != -1) setDualInternet(false)
        restoreMic()
        restoreInvert()
        if (prefs.simMode != 0) setSimMode(0)
        if (prefs.bypassBeforeGame == 0 && prefs.bypassOn) BypassCharging.set(ctx, false)
        prefs.bypassBeforeGame = -1
        prefs.filter = "off"
        if (prefs.filterApplied) {
            prefs.filterApplied = false
            Thread { Filters.clearMatrix() }.start()
        }
        restorePerf()
        restoreTouch()
    }

    // ------------------------------------------------------- Do Not Disturb

    fun setDnd(on: Boolean) {
        if (!nm.isNotificationPolicyAccessGranted) return
        try {
            if (on) {
                if (prefs.savedFilter == -1) prefs.savedFilter = nm.currentInterruptionFilter
                nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
            } else {
                val f = prefs.savedFilter
                if (f != -1) {
                    nm.setInterruptionFilter(
                        if (f <= 0) NotificationManager.INTERRUPTION_FILTER_ALL else f
                    )
                    prefs.savedFilter = -1
                }
            }
        } catch (_: Exception) {
        }
    }

    // ------------------------------------------------ heads-up notifications

    fun setHeadsUp(on: Boolean) {
        if (!Perms.hasSecureSettings(ctx)) return
        try {
            if (on) {
                if (prefs.savedHeadsUp == -1) {
                    prefs.savedHeadsUp = Settings.Global.getInt(ctx.contentResolver, HEADS_UP, 1)
                }
                Settings.Global.putInt(ctx.contentResolver, HEADS_UP, 0)
            } else {
                val h = prefs.savedHeadsUp
                if (h != -1) {
                    Settings.Global.putInt(ctx.contentResolver, HEADS_UP, h)
                    prefs.savedHeadsUp = -1
                }
            }
        } catch (_: Exception) {
        }
    }

    // ------------------------------------------------ gesture navigation guard

    /**
     * With gesture navigation the "back" swipe starts at the screen edge, which is where thumbs
     * rest in games. The AOSP setting back_gesture_inset_scale_* shrinks that edge zone
     * (1.0 = normal). Not every OEM ROM honours it; the home swipe has no such setting.
     */
    fun setGestureGuard(on: Boolean) {
        if (!Perms.hasSecureSettings(ctx)) return
        val cr = ctx.contentResolver
        try {
            if (on) {
                if (prefs.savedBackL.isEmpty()) {
                    prefs.savedBackL = Settings.Secure.getString(cr, BACK_L) ?: "null"
                    prefs.savedBackR = Settings.Secure.getString(cr, BACK_R) ?: "null"
                }
                Settings.Secure.putString(cr, BACK_L, GUARD_SCALE)
                Settings.Secure.putString(cr, BACK_R, GUARD_SCALE)
            } else if (prefs.savedBackL.isNotEmpty()) {
                Settings.Secure.putString(cr, BACK_L, prefs.savedBackL.takeIf { it != "null" })
                Settings.Secure.putString(cr, BACK_R, prefs.savedBackR.takeIf { it != "null" })
                prefs.savedBackL = ""
                prefs.savedBackR = ""
            }
        } catch (_: Exception) {
        }
    }

    // ------------------------------------------------------ ringer (sound / vibrate / silent)

    fun setRinger(m: Int) {
        try {
            if (prefs.savedRinger == -1) prefs.savedRinger = audio.ringerMode
            audio.ringerMode = m
        } catch (_: Exception) {
        }
    }

    private fun restoreRinger() {
        val r = prefs.savedRinger
        if (r == -1) return
        try {
            audio.ringerMode = r
        } catch (_: Exception) {
        }
        prefs.savedRinger = -1
    }

    // ------------------------------------------ Dual Internet (Wi-Fi + mobile data)

    /** True while GameSpace keeps mobile data connected next to Wi-Fi (original values are saved). */
    fun isDualInternet(): Boolean = prefs.savedDualAlways != -1

    /**
     * "Mobile data always active": the mobile network stays connected while Wi-Fi is the default
     * network, so both links are up at the same time and a Wi-Fi drop falls back instantly
     * instead of reconnecting. If mobile data itself is off it is switched on (root) and switched
     * off again afterwards. Runs on its own thread; [done] is called from that thread.
     */
    fun setDualInternet(on: Boolean, done: ((Boolean) -> Unit)? = null) {
        Thread {
            val ok = try {
                if (on) dualOn() else dualOff()
            } catch (_: Exception) {
                false
            }
            done?.invoke(ok)
        }.start()
    }

    private fun dualOn(): Boolean {
        val cr = ctx.contentResolver
        if (prefs.savedDualAlways == -1) {
            prefs.savedDualAlways = Settings.Global.getInt(cr, ALWAYS_ON, 0)
            prefs.savedDualData = Settings.Global.getInt(cr, MOBILE_DATA, 1)
        }
        val ok = putGlobal(ALWAYS_ON, 1)
        if (!ok) {
            prefs.savedDualAlways = -1
            prefs.savedDualData = -1
            return false
        }
        if (Settings.Global.getInt(cr, MOBILE_DATA, 1) == 0) Root.run("svc data enable")
        return true
    }

    private fun dualOff(): Boolean {
        val a = prefs.savedDualAlways
        if (a == -1) return true
        val ok = putGlobal(ALWAYS_ON, a)
        if (prefs.savedDualData == 0 &&
            Settings.Global.getInt(ctx.contentResolver, MOBILE_DATA, 1) == 1
        ) {
            Root.run("svc data disable")
        }
        if (ok) {
            prefs.savedDualAlways = -1
            prefs.savedDualData = -1
        }
        return ok
    }

    /** Settings.Global write with WRITE_SECURE_SETTINGS, falling back to root. */
    private fun putGlobal(key: String, value: Int): Boolean {
        try {
            if (Settings.Global.putInt(ctx.contentResolver, key, value)) return true
        } catch (_: Exception) {
        }
        return Root.run("settings put global $key $value; echo GS_OK")?.contains("GS_OK") == true
    }

    // ------------------------------------------------------------ microphone

    fun isMicMuted(): Boolean = try {
        audio.isMicrophoneMute
    } catch (_: Exception) {
        false
    }

    /** System-wide microphone mute (every app, including game voice chat). */
    fun setMicMuted(muted: Boolean): Boolean = try {
        if (prefs.savedMic == -1) prefs.savedMic = if (audio.isMicrophoneMute) 1 else 0
        audio.isMicrophoneMute = muted
        audio.isMicrophoneMute == muted
    } catch (_: Exception) {
        false
    }

    private fun restoreMic() {
        val s = prefs.savedMic
        if (s == -1) return
        try {
            audio.isMicrophoneMute = s == 1
        } catch (_: Exception) {
        }
        prefs.savedMic = -1
    }

    // ------------------------------------------------------- Color Inversion

    /** Same switch as Android's accessibility "Color inversion". */
    fun isInverted(): Boolean = try {
        Settings.Secure.getInt(ctx.contentResolver, INVERSION, 0) == 1
    } catch (_: Exception) {
        false
    }

    /** Runs on its own thread (root fallback); [done] is called from that thread. */
    fun setInverted(on: Boolean, done: ((Boolean) -> Unit)? = null) {
        Thread {
            val ok = try {
                if (prefs.savedInvert == -1) prefs.savedInvert = if (isInverted()) 1 else 0
                putSecure(INVERSION, if (on) 1 else 0) && isInverted() == on
            } catch (_: Exception) {
                false
            }
            done?.invoke(ok)
        }.start()
    }

    private fun restoreInvert() {
        val s = prefs.savedInvert
        if (s == -1) return
        prefs.savedInvert = -1
        Thread { putSecure(INVERSION, s) }.start()
    }

    /** Settings.Secure write with WRITE_SECURE_SETTINGS, falling back to root. */
    private fun putSecure(key: String, value: Int): Boolean {
        try {
            if (Settings.Secure.putInt(ctx.contentResolver, key, value)) return true
        } catch (_: Exception) {
        }
        return Root.run("settings put secure $key $value; echo GS_OK")?.contains("GS_OK") == true
    }

    // ------------------------------------------------------------ SIM options

    /** 0 = both SIMs on, 1 = SIM 1 only, 2 = SIM 2 only. Runs on its own thread. */
    fun setSimMode(m: Int, done: ((Boolean) -> Unit)? = null) {
        Thread {
            val ok = try {
                SimControl.apply(ctx, m)
            } catch (_: Exception) {
                false
            }
            if (ok) prefs.simMode = m
            done?.invoke(ok)
        }.start()
    }

    // ---------------------------------------------------------- refresh rate

    /** Forces both min and peak refresh rate (root). Original values are saved for [restoreRefresh]. */
    fun setRefreshRate(hz: Int) {
        Thread {
            if (prefs.savedPeak.isEmpty()) {
                prefs.savedPeak = readSetting("peak_refresh_rate")
                prefs.savedMin = readSetting("min_refresh_rate")
            }
            Root.run(
                "settings put system peak_refresh_rate ${hz}.0; " +
                    "settings put system min_refresh_rate ${hz}.0"
            )
        }.start()
    }

    fun restoreRefresh() {
        val p = prefs.savedPeak
        val m = prefs.savedMin
        if (p.isEmpty()) return
        prefs.savedPeak = ""
        prefs.savedMin = ""
        Thread {
            Root.run(restoreCmd("peak_refresh_rate", p) + "; " + restoreCmd("min_refresh_rate", m))
        }.start()
    }

    private fun readSetting(key: String): String {
        val v = Root.run("settings get system $key")?.trim()
        return if (v.isNullOrEmpty()) "null" else v
    }

    private fun restoreCmd(key: String, value: String): String =
        if (value == "null" || value.isEmpty()) "settings delete system $key"
        else "settings put system $key $value"

    // ------------------------------------------------------------- RAM clean

    /** Kill background processes of user apps (system apps, launcher, IME and a keep-list are skipped). */
    fun cleanRam(game: String?): Long {
        val before = availMb()
        val pm = ctx.packageManager
        val keep = HashSet<String>(KEEP).apply { add(ctx.packageName) }
        if (game != null) keep.add(game)

        Settings.Secure.getString(ctx.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            ?.substringBefore('/')?.let { keep.add(it) }
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        pm.resolveActivity(home, 0)?.activityInfo?.packageName?.let { keep.add(it) }

        for (app in pm.getInstalledApplications(0)) {
            if ((app.flags and ApplicationInfo.FLAG_SYSTEM) != 0) continue
            if (app.packageName in keep) continue
            try {
                am.killBackgroundProcesses(app.packageName)
            } catch (_: Exception) {
            }
        }
        // the kernel frees the memory a moment after the kills: take the best of two readings
        var freed = 0L
        for (wait in longArrayOf(1000L, 1000L)) {
            try { Thread.sleep(wait) } catch (_: InterruptedException) { }
            freed = maxOf(freed, availMb() - before)
        }
        return freed.coerceAtLeast(0L)
    }

    /** Free RAM in MB (what the system can hand out without killing anything foreground). */
    private fun availMb(): Long {
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        return mi.availMem / (1024L * 1024L)
    }

    // ------------------------------------------------------ performance modes

    /**
     * Applies one of the [PerfModes] with root (ROM default = put everything back). Runs on the
     * performance worker; [done] is called from that thread.
     */
    fun applyPerf(mode: Int, done: ((PerfModes.Result) -> Unit)? = null) {
        if (mode == PerfModes.DEFAULT && prefs.perfApplied == -1) {
            done?.invoke(PerfModes.Result(true, 0, 0)) // nothing was changed, so nothing to do
            return
        }
        PerfModes.apply(ctx, prefs, mode, done)
    }

    /** Puts CPU / GPU limits and governors back to what the ROM had. */
    fun restorePerf() {
        if (prefs.perfApplied != -1) PerfModes.restore(ctx, prefs)
    }

    // ------------------------------------------------------ touch sampling rate

    /**
     * Applies the touch sampling rate the user chose, if this device supports it (root). Does nothing
     * for [TouchRate.DEFAULT], and restores whatever was applied before.
     */
    fun applyTouch(done: ((TouchRate.Result) -> Unit)? = null) {
        val preset = TouchRate.effective(prefs)
        if (preset == TouchRate.DEFAULT) {
            restoreTouch()
            done?.invoke(TouchRate.Result(true, true, null))
            return
        }
        TouchRate.apply(ctx, prefs, preset, done)
    }

    /** Puts the touch controller back to the ROM's rate (nothing happens when nothing was changed). */
    fun restoreTouch() {
        if (prefs.touchApplied.isNotEmpty()) TouchRate.restore(ctx, prefs)
    }

    /** A mode that outlived its game (the process died): undo it. Called when the service starts. */
    fun recoverPerf() {
        restorePerf()
        restoreTouch()
    }

    companion object {
        private const val HEADS_UP = "heads_up_notifications_enabled"
        private const val BACK_L = "back_gesture_inset_scale_left"
        private const val BACK_R = "back_gesture_inset_scale_right"
        private const val GUARD_SCALE = "0.3"
        private const val ALWAYS_ON = "mobile_data_always_on"
        private const val MOBILE_DATA = "mobile_data"
        private const val INVERSION = "accessibility_display_inversion_enabled"

        /** Never killed by "Clean RAM". Edit to taste. */
        val KEEP = setOf(
            "com.topjohnwu.magisk",
            "me.weishu.kernelsu",
            "com.rifsxd.ksunext",
            "com.sukisu.ultra",
            "com.termux",
            "com.whatsapp",
            "com.discord",
            "org.telegram.messenger"
        )
    }
}
