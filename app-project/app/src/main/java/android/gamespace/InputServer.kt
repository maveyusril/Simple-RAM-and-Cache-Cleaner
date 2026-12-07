package android.gamespace

import android.content.Context
import android.os.SystemClock
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.lang.reflect.Method
import java.util.concurrent.Executors

/**
 * Root helper process for the Floating Window. It is started with `app_process` from this APK and
 * reads one command per line from stdin:
 *
 *   T <action> <displayId> <pointerCount> <id> <x> <y> [<id> <x> <y> ...]   touch event
 *   K <displayId> <keyCode>                                                  key press (down + up)
 *   F <displayId> <taskId>                                                   give that display the input focus
 *
 * The events are injected into the virtual display that hosts the floating app. Injecting into a
 * specific display needs the INJECT_EVENTS permission, which only root/shell has, so this runs as root.
 */
object InputServer {

    @JvmStatic
    fun main(args: Array<String>) {
        // one-shot task cleanup (see TaskCleaner), no stdin loop:
        //   remove <taskId>...   removes those tasks, and their Recents cards
        //   purge <package>      removes every task of that package
        if (args.isNotEmpty() && (args[0] == "remove" || args[0] == "purge")) {
            try {
                if (args[0] == "remove") TaskCleaner.remove(args.drop(1).mapNotNull { it.toIntOrNull() })
                else if (args.size > 1) TaskCleaner.purge(args[1])
            } catch (_: Throwable) {
            }
            return
        }
        val injector = try {
            Injector()
        } catch (t: Throwable) {
            return
        }
        val reader = BufferedReader(InputStreamReader(System.`in`))
        while (true) {
            val line = reader.readLine() ?: break
            try {
                injector.handle(line)
            } catch (_: Throwable) {
            }
        }
    }

    private class Injector {
        private val manager: Any
        private val inject: Method
        private val setDisplayId: Method?
        private var downTime = 0L

        init {
            val managerClass: Class<*> = try {
                Class.forName("android.hardware.input.InputManagerGlobal")
            } catch (_: Throwable) {
                Class.forName("android.hardware.input.InputManager")
            }
            val getInstance = managerClass.getDeclaredMethod("getInstance")
            getInstance.isAccessible = true
            manager = getInstance.invoke(null)!!
            inject = manager.javaClass.getMethod(
                "injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType
            )
            setDisplayId = try {
                InputEvent::class.java.getMethod("setDisplayId", Int::class.javaPrimitiveType)
            } catch (_: Throwable) {
                null
            }
        }

        fun handle(line: String) {
            val p = line.trim().split(' ')
            when (p[0]) {
                "T" -> touch(p)
                "K" -> key(p[1].toInt(), p[2].toInt())
                "F" -> TaskFocus.focus(p[1].toInt(), p[2].toInt())
            }
        }

        private fun touch(p: List<String>) {
            val action = p[1].toInt()
            val display = p[2].toInt()
            val n = p[3].toInt()
            val props = Array(n) { i ->
                MotionEvent.PointerProperties().also {
                    it.id = p[4 + i * 3].toInt()
                    it.toolType = MotionEvent.TOOL_TYPE_FINGER
                }
            }
            val coords = Array(n) { i ->
                MotionEvent.PointerCoords().also {
                    it.x = p[5 + i * 3].toFloat()
                    it.y = p[6 + i * 3].toFloat()
                    it.pressure = 1f
                    it.size = 1f
                }
            }
            val now = SystemClock.uptimeMillis()
            if ((action and MotionEvent.ACTION_MASK) == MotionEvent.ACTION_DOWN) downTime = now
            val event = MotionEvent.obtain(
                downTime, now, action, n, props, coords,
                0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0
            )
            send(event, display)
            event.recycle()
        }

        private fun key(display: Int, code: Int) {
            val now = SystemClock.uptimeMillis()
            for (action in intArrayOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
                val event = KeyEvent(
                    now, now, action, code, 0, 0,
                    KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD
                )
                send(event, display)
            }
        }

        private fun send(event: InputEvent, display: Int) {
            setDisplayId?.invoke(event, display)
            inject.invoke(manager, event, 0)
        }
    }
}

/**
 * Removes tasks (and so their Recents cards) through the system's activity task service, exactly
 * like swiping a card away. Runs in the root helper process (uid 0), which holds REMOVE_TASKS and
 * GET_TASKS; the hidden service is reached by reflection, the same way [InputServer] reaches the
 * input manager. `am` has no command for this on current Android versions.
 */
internal object TaskCleaner {

    fun service(): Any {
        val sm = Class.forName("android.os.ServiceManager")
        val get = sm.getMethod("getService", String::class.java)
        var binder = get.invoke(null, "activity_task") as? android.os.IBinder
        var stub = "android.app.IActivityTaskManager\$Stub"
        if (binder == null) { // Android 9 and older
            binder = get.invoke(null, "activity") as android.os.IBinder
            stub = "android.app.IActivityManager\$Stub"
        }
        return Class.forName(stub)
            .getMethod("asInterface", android.os.IBinder::class.java)
            .invoke(null, binder)!!
    }

    fun remove(ids: List<Int>) {
        if (ids.isEmpty()) return
        val svc = service()
        val m = svc.javaClass.getMethod("removeTask", Int::class.javaPrimitiveType)
        for (id in ids) {
            try { m.invoke(svc, id) } catch (_: Throwable) { }
        }
    }

    fun purge(pkg: String) {
        val svc = service()
        val get = svc.javaClass.getMethod(
            "getRecentTasks",
            Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType
        )
        // RECENT_WITH_EXCLUDED (1): also tasks that are excluded from Recents
        val slice = try { get.invoke(svc, 100, 1, -2) } catch (_: Throwable) { get.invoke(svc, 100, 1, 0) }
        val list = slice!!.javaClass.getMethod("getList").invoke(slice) as? List<*> ?: return
        val ids = ArrayList<Int>()
        for (info in list) {
            if (info == null) continue
            val c = info.javaClass
            val id = try { c.getField("taskId").getInt(info) } catch (_: Throwable) { continue }
            val names = HashSet<String>()
            try {
                (c.getField("baseIntent").get(info) as? android.content.Intent)?.component
                    ?.let { names.add(it.packageName) }
            } catch (_: Throwable) { }
            for (f in arrayOf("origActivity", "realActivity", "baseActivity", "topActivity")) {
                try {
                    (c.getField(f).get(info) as? android.content.ComponentName)?.let { names.add(it.packageName) }
                } catch (_: Throwable) { }
            }
            if (pkg in names) ids.add(id)
        }
        remove(ids)
    }
}

/**
 * Gives the display of a floating app the input focus.
 *
 * Android only lets an app show the keyboard while its display is the focused one. A touch moves
 * that focus only when the touched window is not already the focused window of its display, so
 * after you used the game (or the panel) a floating app that was already "focused on its own
 * display" never took the focus back, and its keyboard was refused: you tapped a text field and
 * nothing came up. Root settles it: when another display has the focus, this app's task is
 * focused (the same call as `am task focus`).
 */
internal object TaskFocus {

    fun focus(displayId: Int, taskId: Int) {
        val svc = TaskCleaner.service()
        if (focusedDisplay(svc) == displayId) return // already ours, nothing to do
        svc.javaClass.getMethod("setFocusedTask", Int::class.javaPrimitiveType).invoke(svc, taskId)
    }

    /** Display of the focused root task, or -1 when this Android version does not tell. */
    private fun focusedDisplay(svc: Any): Int {
        for (name in arrayOf("getFocusedRootTaskInfo", "getFocusedStackInfo")) {
            try {
                val info = svc.javaClass.getMethod(name).invoke(svc) ?: continue
                return info.javaClass.getField("displayId").getInt(info)
            } catch (_: Throwable) {
            }
        }
        return -1
    }
}

/** App side of [InputServer]: starts the root process and feeds it command lines. */
object InputBridge {
    private val exec = Executors.newSingleThreadExecutor()

    // only touched on the single `exec` thread
    private var proc: Process? = null
    private var out: OutputStreamWriter? = null

    fun start(ctx: Context) {
        val apk = ctx.applicationInfo.sourceDir
        exec.execute { open(apk) }
    }

    fun send(line: String) {
        exec.execute {
            try {
                val w = out ?: return@execute
                w.write(line + "\n")
                w.flush()
            } catch (_: Exception) {
                closeNow()
            }
        }
    }

    fun stop() {
        exec.execute { closeNow() }
    }

    private fun open(apk: String) {
        try {
            if (proc?.isAlive == true) return
            val p = ProcessBuilder("su").redirectErrorStream(true).start()
            // drain output so the process can never block on a full pipe
            Thread {
                try {
                    val buf = ByteArray(1024)
                    while (p.inputStream.read(buf) >= 0) { /* discard */ }
                } catch (_: Exception) {
                }
            }.apply { isDaemon = true }.start()
            val w = OutputStreamWriter(p.outputStream)
            w.write(
                "CLASSPATH='$apk' exec app_process /system/bin " +
                    "--nice-name=gamespace_input android.gamespace.InputServer\n"
            )
            w.flush()
            proc = p
            out = w
        } catch (_: Exception) {
            closeNow()
        }
    }

    private fun closeNow() {
        try { proc?.destroy() } catch (_: Exception) { }
        proc = null
        out = null
    }
}
