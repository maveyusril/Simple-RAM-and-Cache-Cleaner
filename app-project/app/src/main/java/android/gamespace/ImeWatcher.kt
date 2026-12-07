package android.gamespace

import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Tells the Floating Windows when the on-screen keyboard is open and where its top edge is.
 *
 * Our overlay windows get no keyboard insets from Android, so root reads them from the window
 * manager: `dumpsys activity activities` prints an `InsetsSource ... type=ime frame=[l,t][r,b]
 * ... visible=true|false` line for the keyboard. As a second opinion `dumpsys input_method`
 * reports `mInputShown`, which also catches a keyboard whose frame is not in the first dump (then
 * only "shown" is known, not its height). Polling only runs while a Floating Window is open,
 * every 600 ms, and at once when [poke] is called (after a tap).
 *
 * The listener gets the keyboard's top edge in pixels, 0 when the keyboard is shown but its
 * height could not be read, or -1 when it is hidden.
 */
object ImeWatcher {
    private val listeners = CopyOnWriteArraySet<(Int) -> Unit>()

    @Volatile
    private var thread: Thread? = null

    @Volatile
    private var last = Int.MIN_VALUE

    private val pokes = LinkedBlockingQueue<Unit>()

    // InsetsSource id=3 type=ime frame=[0,380][2712,1220] (visibleFrame=[..][..])? visible=true flags=...
    private val IME = Regex(
        """type=ime frame=\[(\d+),(\d+)\]\[(\d+),(\d+)\](?: visibleFrame=\[(\d+),(\d+)\]\[(\d+),(\d+)\])? visible=(true|false)"""
    )

    @Synchronized
    fun add(listener: (Int) -> Unit) {
        listeners.add(listener)
        // a window that opens while the keyboard is already up must hear about it too
        if (last != Int.MIN_VALUE) listener(last)
        if (thread == null) {
            last = Int.MIN_VALUE
            val t = Thread { loop() }
            t.isDaemon = true
            thread = t
            t.start()
        }
    }

    /** Look now instead of waiting for the next round (a tap in a window may just have opened the keyboard). */
    fun poke() {
        pokes.offer(Unit)
    }

    @Synchronized
    fun remove(listener: (Int) -> Unit) {
        listeners.remove(listener)
        if (listeners.isEmpty()) {
            thread?.interrupt()
            thread = null
            last = Int.MIN_VALUE
        }
    }

    private fun loop() {
        val me = Thread.currentThread()
        while (thread === me && !me.isInterrupted) {
            val top = probe()
            if (top != null && top != last) {
                last = top
                for (l in listeners) {
                    try { l(top) } catch (_: Exception) { }
                }
            }
            try {
                pokes.poll(600, TimeUnit.MILLISECONDS)
                pokes.clear()
            } catch (_: InterruptedException) {
                break
            }
        }
    }

    /** null when root could not be asked (keep the last known state). */
    private fun probe(): Int? {
        val out = RootSession.exec(
            "dumpsys activity activities | grep -E 'type=ime|mImeShowing'; " +
                "dumpsys input_method | grep -E 'mInputShown'"
        ) ?: return null
        var shown = false
        var top = 0
        for (line in out.lineSequence()) {
            if (line.contains("mImeShowing=true") || line.contains("mInputShown=true")) shown = true
            val m = IME.find(line) ?: continue
            if (m.groupValues[9] != "true") continue
            shown = true
            var t = m.groupValues[2].toIntOrNull() ?: 0
            val b = m.groupValues[4].toIntOrNull() ?: 0
            if (b <= t) t = m.groupValues[6].toIntOrNull() ?: 0   // frame empty: use visibleFrame
            if (t > 0 && (top == 0 || t < top)) top = t
        }
        return if (shown) top else -1
    }
}
