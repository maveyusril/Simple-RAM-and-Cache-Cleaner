package android.gamespace

/**
 * Quick Tools tiles: which ones are shown and in what order. A tile is identified by its icon kind
 * (the number [GamePanel] gives it). The user edits this in Settings > Panel > Quick Tools.
 */
object QuickTools {

    /** Default order (the order the tiles were always shown in). */
    val DEFAULT = listOf(6, 9, 5, 2, 14, 10, 3, 11, 12, 4, 13, 1, 0, 7, 15, 17)

    fun nameRes(kind: Int): Int = when (kind) {
        6 -> R.string.tool_alert_name
        9 -> R.string.tool_heads_up
        5 -> R.string.tool_bypass
        2 -> R.string.tool_clean
        14 -> R.string.tool_invert
        10 -> R.string.tool_dnd
        3 -> R.string.tool_dual
        11 -> R.string.tool_gesture
        12 -> R.string.tool_keep_on
        4 -> R.string.tool_mic_name
        13 -> R.string.tool_performance
        1 -> R.string.tool_record
        0 -> R.string.panel_screenshot
        7 -> R.string.tool_sniper
        17 -> R.string.tool_touch_name
        else -> R.string.tool_sim_name
    }

    private fun ints(csv: String) = csv.split(',').mapNotNull { it.trim().toIntOrNull() }

    /** Saved order; unknown ids are dropped and tools the list does not know yet are added at the end. */
    fun order(prefs: Prefs): List<Int> {
        val saved = ints(prefs.toolOrder).filter { it in DEFAULT }.distinct()
        return saved + DEFAULT.filter { it !in saved }
    }

    fun hidden(prefs: Prefs): Set<Int> = ints(prefs.toolHidden).filter { it in DEFAULT }.toSet()

    /** The tiles to show, in order. */
    fun visible(prefs: Prefs): List<Int> {
        val h = hidden(prefs)
        return order(prefs).filter { it !in h }
    }
}
