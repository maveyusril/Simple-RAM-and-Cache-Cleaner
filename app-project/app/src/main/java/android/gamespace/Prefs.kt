package android.gamespace

import android.content.Context
import android.content.SharedPreferences

class Prefs(context: Context) {
    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences("gamespace", Context.MODE_PRIVATE)

    private fun bool(key: String, def: Boolean) = sp.getBoolean(key, def)
    private fun putBool(key: String, v: Boolean) = sp.edit().putBoolean(key, v).apply()
    private fun int(key: String, def: Int) = sp.getInt(key, def)
    private fun putInt(key: String, v: Int) = sp.edit().putInt(key, v).apply()
    private fun str(key: String, def: String) = sp.getString(key, def) ?: def
    private fun putStr(key: String, v: String) = sp.edit().putString(key, v).apply()

    var games: Set<String>
        get() = sp.getStringSet("games", emptySet()) ?: emptySet()
        set(v) {
            sp.edit().putStringSet("games", HashSet(v)).apply()
        }

    // ------------------------------------------------------------ game mode
    var serviceEnabled: Boolean
        get() = bool("service", true)
        set(v) = putBool("service", v)

    var dnd: Boolean
        get() = bool("dnd", true)
        set(v) = putBool("dnd", v)

    var blockHeadsUp: Boolean
        get() = bool("heads_up", true)
        set(v) = putBool("heads_up", v)

    /** Quick Tools: tile ids in the user's order (comma separated, empty = default) and hidden ones. */
    var toolOrder: String
        get() = str("tool_order", "")
        set(v) = putStr("tool_order", v)

    var toolHidden: String
        get() = str("tool_hidden", "")
        set(v) = putStr("tool_hidden", v)

    /** Panel touch feedback: press animation and vibration tick. */
    var panelAnim: Boolean
        get() = bool("panel_anim", true)
        set(v) = putBool("panel_anim", v)

    var panelHaptic: Boolean
        get() = bool("panel_haptic", true)
        set(v) = putBool("panel_haptic", v)

    var cleanRam: Boolean
        get() = bool("clean_ram", true)
        set(v) = putBool("clean_ram", v)

    // ---------------------------------------------------------- touch sampling rate (root)
    /** Touch sampling rate to use in games: default | 120 | 240 | 360 | 480 | max (see [TouchRate]). */
    var touchRate: String
        get() = str("touch_rate", TouchRate.DEFAULT)
        set(v) = putStr("touch_rate", v)

    /** The preset that is applied through root right now ("" = nothing applied, so nothing to restore). */
    var touchApplied: String
        get() = str("touch_applied", "")
        set(v) = putStr("touch_applied", v)

    /** What this device supports, cached from the last detection ("" = not detected yet). */
    var touchCaps: String
        get() = str("touch_caps", "")
        set(v) = putStr("touch_caps", v)

    // ---------------------------------------------------------- performance modes (root)
    /**
     * Global performance mode, see [PerfModes]: 0 = ROM default (nothing changed), 1 = Eco,
     * 2 = Balance, 3 = Perf+. Replaces the old "governor = performance" switch: an old install
     * that had that switch on starts out as Perf+.
     */
    var perfMode: Int
        get() = if (sp.contains("perf_mode")) int("perf_mode", 0).coerceIn(0, 3)
        else if (bool("performance", false)) PerfModes.PERF else PerfModes.DEFAULT
        set(v) = putInt("perf_mode", v.coerceIn(0, 3))

    /** Mode that is applied through root right now (-1 = nothing applied, so nothing to restore). */
    var perfApplied: Int
        get() = int("perf_applied", -1)
        set(v) = putInt("perf_applied", v)

    /** Per-app profiles as "package=mode;package=mode". */
    fun perfProfiles(): Map<String, Int> {
        val raw = str("perf_profiles", "")
        if (raw.isEmpty()) return emptyMap()
        val map = LinkedHashMap<String, Int>()
        for (entry in raw.split(';')) {
            val i = entry.indexOf('=')
            if (i <= 0) continue
            val mode = entry.substring(i + 1).toIntOrNull() ?: continue
            if (mode in 0..3) map[entry.substring(0, i)] = mode
        }
        return map
    }

    /** The profile of one app, or [PerfModes.GLOBAL] when it has none. */
    fun perfProfile(pkg: String): Int = perfProfiles()[pkg] ?: PerfModes.GLOBAL

    /** Save a profile; [PerfModes.GLOBAL] removes it. */
    fun setPerfProfile(pkg: String, mode: Int) {
        val map = LinkedHashMap<String, Int>(perfProfiles())
        if (mode in 0..3) map[pkg] = mode else map.remove(pkg)
        putStr("perf_profiles", map.entries.joinToString(";") { it.key + "=" + it.value })
    }

    /** Mode to use for [pkg]: its own profile, otherwise the global mode. */
    fun effectivePerf(pkg: String?): Int {
        val own = if (pkg == null) PerfModes.GLOBAL else perfProfile(pkg)
        return if (own == PerfModes.GLOBAL) perfMode else own
    }

    var overlay: Boolean
        get() = bool("overlay", true)
        set(v) = putBool("overlay", v)

    // -------------------------------------------------------------- overlay
    /** 0 = left, 1 = right */
    var handleSide: Int
        get() = int("handle_side", 1)
        set(v) = putInt("handle_side", v)

    var hud: Boolean
        get() = bool("hud", true)
        set(v) = putBool("hud", v)

    /** 0 = top left, 1 = top center, 2 = top right */
    var hudPos: Int
        get() = int("hud_pos", 0)
        set(v) = putInt("hud_pos", v)

    /** Make the edge "back" swipe harder to trigger by accident while gaming. */
    var gestureGuard: Boolean
        get() = bool("gesture_guard", true)
        set(v) = putBool("gesture_guard", v)

    /** Loop the current track in the media card (done by seeking to 0 before the track ends). */
    var repeatOne: Boolean
        get() = bool("repeat_one", false)
        set(v) = putBool("repeat_one", v)

    var keepOn: Boolean
        get() = bool("keep_on", false)
        set(v) = putBool("keep_on", v)

    /** 0 = system default (do not touch) */
    var refreshHz: Int
        get() = int("refresh_hz", 0)
        set(v) = putInt("refresh_hz", v)

    // ------------------------------------------------------------ crosshair
    var crosshair: Boolean
        get() = bool("crosshair", false)
        set(v) = putBool("crosshair", v)

    var crossStyle: Int
        get() = int("cross_style", 2)
        set(v) = putInt("cross_style", v)

    /** dp */
    var crossSize: Int
        get() = int("cross_size", 32)
        set(v) = putInt("cross_size", v)

    var crossColor: Int
        get() = int("cross_color", 0xFF39FF6A.toInt())
        set(v) = putInt("cross_color", v)

    // -------------------------------------------------------- display filter
    var filter: String
        get() = str("filter", "off")
        set(v) = putStr("filter", v)

    /** true while a SurfaceFlinger color matrix is active (so it can be cleared later) */
    var filterApplied: Boolean
        get() = bool("filter_applied", false)
        set(v) = putBool("filter_applied", v)

    // ------- state saved while game mode is active, so it can be restored even
    // ------- if the process dies in the middle of a game.
    var savedFilter: Int
        get() = int("saved_filter", -1)
        set(v) = putInt("saved_filter", v)

    var savedHeadsUp: Int
        get() = int("saved_heads_up", -1)
        set(v) = putInt("saved_heads_up", v)

    var savedPeak: String
        get() = str("saved_peak", "")
        set(v) = putStr("saved_peak", v)

    var savedMin: String
        get() = str("saved_min", "")
        set(v) = putStr("saved_min", v)

    var savedRinger: Int
        get() = int("saved_ringer", -1)
        set(v) = putInt("saved_ringer", v)

    /** Original back-gesture inset scales ("null" = was not set), "" = nothing saved. */
    var savedBackL: String
        get() = str("saved_back_l", "")
        set(v) = putStr("saved_back_l", v)

    var savedBackR: String
        get() = str("saved_back_r", "")
        set(v) = putStr("saved_back_r", v)

    /** Dual Internet: original "mobile_data_always_on" / "mobile_data" values (-1 = untouched). */
    var savedDualAlways: Int
        get() = int("saved_dual_always", -1)
        set(v) = putInt("saved_dual_always", v)

    var savedDualData: Int
        get() = int("saved_dual_data", -1)
        set(v) = putInt("saved_dual_data", v)

    /** Microphone: original mute state (-1 = untouched, 0 = was on, 1 = was muted). */
    var savedMic: Int
        get() = int("saved_mic", -1)
        set(v) = putInt("saved_mic", v)

    // ------------------------------------------------------- bypass charging
    /** Bypass Charging is switched on (shared by the game panel and the system quick tile). */
    var bypassOn: Boolean
        get() = bool("bypass_on", false)
        set(v) = putBool("bypass_on", v)

    /** Kernel switch that was verified to work on this device. */
    var bypassNode: String
        get() = str("bypass_node", "")
        set(v) = putStr("bypass_node", v)

    /** Boot counter at the time bypass was switched on (kernel switches reset on reboot). */
    var bypassBoot: Int
        get() = int("bypass_boot", -1)
        set(v) = putInt("bypass_boot", v)

    /** Bypass state when the current game session started (-1 = no session, 0 = off, 1 = on). */
    var bypassBeforeGame: Int
        get() = int("bypass_before_game", -1)
        set(v) = putInt("bypass_before_game", v)

    /** Color Inversion: original accessibility_display_inversion_enabled (-1 = untouched). */
    var savedInvert: Int
        get() = int("saved_invert", -1)
        set(v) = putInt("saved_invert", v)

    /** SIM Options: 0 = both SIMs on (default), 1 = SIM 1 only, 2 = SIM 2 only. */
    var simMode: Int
        get() = int("sim_mode", 0)
        set(v) = putInt("sim_mode", v)

    // ------------------------------------------------------------ appearance (main screen)
    /** 0 = Material Design 3, 1 = Liquid Glass */
    var uiTheme: Int
        get() = int("ui_theme", 0)
        set(v) = putInt("ui_theme", v)

    /** 0 = follow the system, 1 = light, 2 = dark */
    var uiMode: Int
        get() = int("ui_mode", 0)
        set(v) = putInt("ui_mode", v)

    /** Material 3: wallpaper shows through the app. */
    var uiTransM3: Boolean
        get() = bool("ui_trans_m3", false)
        set(v) = putBool("ui_trans_m3", v)

    /** Material 3: pure black surfaces in dark mode. */
    var uiAmoled: Boolean
        get() = bool("ui_amoled", false)
        set(v) = putBool("ui_amoled", v)

    /** Liquid Glass: wallpaper shows through the app. */
    var uiTransGlass: Boolean
        get() = bool("ui_trans_glass", false)
        set(v) = putBool("ui_trans_glass", v)

    // ------------------------------------------------------------ appearance (in-game panel)
    /** 0 = Default (red gaming look), 1 = Liquid Glass, 2 = Ego+ (grey glass card with a red / purple neon rim). Applies to the in-game GameSpace panel. */
    var panelTheme: Int
        get() = int("panel_theme", 0).let { if (it == 1 || it == 2) it else 0 }
        set(v) = putInt("panel_theme", v)

    /** Liquid Glass panel only: 0 = follow the system, 1 = light, 2 = dark. */
    var panelGlassMode: Int
        get() = int("panel_glass_mode", 0)
        set(v) = putInt("panel_glass_mode", v)

    /** Sidebar mode: the Floating Window dock is available all the time, without a game or the GameSpace panel. */
    var sidebarMode: Boolean
        get() = bool("sidebar_mode", false)
        set(v) = putBool("sidebar_mode", v)

    /** Force-stop an app when its Floating Window is closed (off = it stays as a cached process). */
    var floatKillOnClose: Boolean
        get() = bool("float_kill_on_close", false)
        set(v) = putBool("float_kill_on_close", v)

    /**
     * Floating apps cannot take audio focus (root, see [AudioFocusGuard]), so the game's voice chat
     * keeps playing while they make sound.
     */
    var floatKeepVoice: Boolean
        get() = bool("float_keep_voice", true)
        set(v) = putBool("float_keep_voice", v)

    /** "package=mode;..." original AppOps mode of the apps whose audio focus is blocked right now. */
    var floatFocusSaved: String
        get() = str("float_focus_saved", "")
        set(v) = putStr("float_focus_saved", v)

    /** Apps that are never force-stopped by [floatKillOnClose] (whitelist). */
    var floatKeepAlive: Set<String>
        get() = sp.getStringSet("float_keep_alive", emptySet()) ?: emptySet()
        set(v) = sp.edit().putStringSet("float_keep_alive", HashSet(v)).apply()

    /** Packages shown in the Floating Window panel. */
    var floatingApps: Set<String>
        get() = sp.getStringSet("floating_apps", emptySet()) ?: emptySet()
        set(v) = sp.edit().putStringSet("floating_apps", HashSet(v)).apply()
}
