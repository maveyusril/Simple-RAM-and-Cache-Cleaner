package android.gamespace

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.ViewConfiguration
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/**
 * One Floating Window: a rounded window that is only the app content plus a slim bottom bar.
 * There is no title bar, so the app gets the whole window (default ratio 12:20).
 *
 * The app does not run inside this window. It runs on a private virtual display whose output is
 * drawn into a [TextureView]; touches on the TextureView are injected back into that display
 * through [InputBridge]. Because the window is our own overlay, it can be dragged and resized
 * freely on every ROM, with no freeform-mode support needed.
 *
 * Bottom bar:
 *  - left / right dot: tap = Back, drag = resize
 *  - centre pill (the "navigation bar"): quick swipe up = close the window,
 *    touch and hold, then drag = move the window
 */
@SuppressLint("ClickableViewAccessibility")
class FloatWindow(
    private val ctx: Context,
    private val wm: WindowManager,
    val pkg: String,
    private val component: ComponentName,
    private val onClosed: (String) -> Unit
) {
    private val ui = Handler(Looper.getMainLooper())
    private val density = ctx.resources.displayMetrics.density
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop

    private val bottomH = dp(32)
    private val minW = dp(190)
    private val minH = dp(280)

    /**
     * Apps that restart themselves on a configuration change (TikTok, and any app the root
     * watchdog ever catches escaping after a resize: it is remembered and handled this way from then on). When their virtual display
     * is resized, or its density changes, they relaunch themselves; that launch is refused on our
     * (untrusted) virtual display and the app opens full screen on the main display instead.
     * These apps are resized only once, when the finger is lifted (never while dragging, so the
     * app restarts at most once per resize; the picture is stretched during the drag), and a root
     * watchdog ([startGuard]) moves any task that escapes back into the window.
     */
    private val scaleOnly: Boolean
        get() = SCALE_ONLY_PREFIXES.any { pkg.startsWith(it) } ||
            launchPrefs.getBoolean("restart_$pkg", false)

    /** Set when a resize just happened: a task escaping now proves the app restarts on resize. */
    @Volatile private var resizeTriggered = false

    @Volatile private var guardUntil = 0L
    @Volatile private var guardRunning = false
    private val commitResize = Runnable { applyPendingResize() }

    private lateinit var root: LinearLayout
    private lateinit var lp: WindowManager.LayoutParams
    private lateinit var texture: TextureView

    private var surfaceTexture: SurfaceTexture? = null
    private var surface: Surface? = null
    private var display: VirtualDisplay? = null
    private var displayId = -1
    private var displayW = 0
    private var displayH = 0
    private var displayDpi = 0

    private var added = false
    private var closed = false

    // tasks this window created and whether the app was started directly (see launchApp / cleanup)
    @Volatile private var ownTasks: List<Int> = emptyList()
    @Volatile private var directLaunch = false
    private var resizeScheduled = false
    private var pendingW = 0
    private var pendingH = 0

    // keyboard handling: while the keyboard is open the window is pushed up above it
    private var imeShift = false
    private var savedY = 0
    private val imeListener: (Int) -> Unit = { top -> ui.post { onIme(top) } }
    private val pokeIme = Runnable { ImeWatcher.poke() }

    private fun dp(v: Int) = (v * density).toInt()

    /**
     * The app always sees a phone-sized screen (about 360dp wide), whatever the window size, so
     * buttons, icons and text shrink and grow together with the window. The density moves in small
     * steps so a drag does not make the app rebuild itself on every pixel.
     */
    private fun dpiFor(widthPx: Int): Int {
        val raw = widthPx * 160f / 360f
        val stepped = (raw / 8f).toInt() * 8
        return stepped.coerceIn(100, ctx.resources.displayMetrics.densityDpi)
    }

    @Suppress("DEPRECATION")
    private fun screenSize(): IntArray {
        val m = DisplayMetrics()
        wm.defaultDisplay.getRealMetrics(m)
        return intArrayOf(m.widthPixels, m.heightPixels)
    }

    /**
     * The part of the screen between the system bars (status bar, navigation bar / gesture pill,
     * camera cutout), with a small margin. Windows are sized and kept inside this area so they
     * never run into the system navigation bar.
     */
    private fun usableArea(): Rect {
        val screen = screenSize()
        val r = Rect(0, 0, screen[0], screen[1])
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                val ins = wm.currentWindowMetrics.windowInsets.getInsetsIgnoringVisibility(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
                )
                r.set(ins.left, ins.top, screen[0] - ins.right, screen[1] - ins.bottom)
            } catch (_: Exception) {
            }
        }
        // some ROMs report no insets to a service: fall back to the system dimensions
        val res = ctx.resources
        fun dimen(name: String): Int {
            val id = res.getIdentifier(name, "dimen", "android")
            return if (id > 0) res.getDimensionPixelSize(id) else 0
        }
        val portrait = screen[1] >= screen[0]
        if (r.top == 0 && portrait) r.top = dimen("status_bar_height")
        if (r.bottom == screen[1] && portrait) r.bottom = screen[1] - dimen("navigation_bar_height")
        // keep clear of the system bars (and of the gesture pill, which is thin but touchable)
        r.top += dp(8)
        r.bottom -= dp(16)
        if (r.bottom - r.top < dp(300)) r.set(0, 0, screen[0], screen[1]) // absurd values: ignore insets
        return r
    }

    fun open(offsetPx: Int) {
        val screen = screenSize()
        val sw = screen[0]
        val area = usableArea()
        val areaH = area.height()

        // default 12:20 window: as tall as fits between the system bars, at most 94% of the
        // width (in portrait the width is the limit, which keeps the window well clear of the
        // navigation bar)
        var h = (areaH * 0.96f).toInt()
        var w = (h * RATIO_W / RATIO_H).toInt()
        if (w > sw * 0.90f) {
            w = (sw * 0.90f).toInt()
            h = (w * RATIO_H / RATIO_W).toInt()
        }
        val xOffset = offsetPx.coerceAtMost(maxOf(0, (sw - w) / 2))
        val yOffset = offsetPx.coerceAtMost(maxOf(0, (areaH - h) / 2))

        // the app sees a phone-sized screen (about 360dp wide) however large the window is
        displayDpi = dpiFor(w)

        lp = WindowManager.LayoutParams(
            w, h,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (sw - w) / 2 + xOffset
            y = area.top + (areaH - h) / 2 + yOffset
        }

        buildViews()
        try {
            wm.addView(root, lp)
            added = true
            ImeWatcher.add(imeListener)
        } catch (_: Exception) {
            fail()
        }
    }

    /**
     * Keeps the keyboard usable. Our overlay would cover the keys, so while the keyboard is open
     * the window moves up until its bottom edge (the message field) sits right above it. If the
     * window is taller than the free space, its top part goes off screen until the keyboard is
     * closed; then it returns to where it was.
     */
    private fun onIme(top: Int) {
        if (closed || !added) return
        val screen = screenSize()
        val t = when {
            top < 0 -> -1
            top in 1 until screen[1] -> top
            // shown but height unknown: typical keyboard, much taller in landscape
            else -> (screen[1] * (if (screen[0] > screen[1]) 0.30f else 0.58f)).toInt()
        }
        if (t < 0) {
            if (imeShift) {
                imeShift = false
                lp.y = savedY
                try { wm.updateViewLayout(root, lp) } catch (_: Exception) { }
            }
            return
        }
        if (!imeShift) {
            if (lp.y + lp.height <= t) return // already above the keyboard
            savedY = lp.y
            imeShift = true
        }
        lp.y = t - lp.height - dp(4)
        try { wm.updateViewLayout(root, lp) } catch (_: Exception) { }
    }

    private fun buildViews() {
        root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(BAR)
                cornerRadius = dp(22).toFloat()
                setStroke(dp(1), 0x33FFFFFF)
            }
            clipToOutline = true
        }

        // ---- content: the virtual display ----
        texture = TextureView(ctx)
        texture.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                surfaceTexture = st
                startDisplay(width, height)
            }

            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
                scheduleResize(width, height)
            }

            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean = true

            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
        }
        texture.setOnTouchListener { v, e ->
            forwardTouch(v, e)
            true
        }
        root.addView(texture, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // ---- bottom bar: navigation pill in the middle, back / resize dots at both corners ----
        val bottom = FrameLayout(ctx)
        bottom.setOnTouchListener(navListener())
        val pill = View(ctx).apply {
            background = GradientDrawable().apply {
                setColor(0x99FFFFFF.toInt())
                cornerRadius = dp(2).toFloat()
            }
        }
        bottom.addView(pill, FrameLayout.LayoutParams(dp(110), dp(5), Gravity.CENTER))
        bottom.addView(
            resizeHandle(Gravity.START, MODE_RESIZE_LEFT),
            FrameLayout.LayoutParams(dp(64), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START)
        )
        bottom.addView(
            resizeHandle(Gravity.END, MODE_RESIZE_RIGHT),
            FrameLayout.LayoutParams(dp(64), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END)
        )
        root.addView(bottom, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, bottomH))
    }

    private fun resizeHandle(side: Int, mode: Int): View {
        val handle = FrameLayout(ctx)
        val dot = View(ctx).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xCCFFFFFF.toInt())
            }
        }
        handle.addView(dot, FrameLayout.LayoutParams(dp(8), dp(8), Gravity.CENTER_VERTICAL or side).apply {
            if (side == Gravity.START) marginStart = dp(14) else marginEnd = dp(14)
        })
        handle.setOnTouchListener(dragListener(mode))
        return handle
    }

    // ------------------------------------------------------------------ move / resize

    /**
     * Dot in the bottom bar. A tap (no real movement) sends Back; dragging past the touch slop
     * resizes the window.
     */
    private fun dragListener(mode: Int): View.OnTouchListener {
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var startW = 0
        var startH = 0
        var dragging = false
        return View.OnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX
                    downY = e.rawY
                    startX = lp.x
                    startY = lp.y
                    startW = lp.width
                    startH = lp.height
                    dragging = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (e.rawX - downX).toInt()
                    val dy = (e.rawY - downY).toInt()
                    if (!dragging && Math.hypot(dx.toDouble(), dy.toDouble()) > slop) dragging = true
                    if (dragging) {
                        val screen = screenSize()
                        if (mode == MODE_RESIZE_RIGHT) {
                            setBounds(startX, startY, startW + dx, startH + dy)
                        } else {
                            // left dot: the right edge stays put, the left edge follows the finger
                            val nw = (startW - dx).coerceIn(minW, screen[0])
                            setBounds(startX + startW - nw, startY, nw, startH + dy, anchorRight = true)
                        }
                    }
                }
                MotionEvent.ACTION_UP -> if (!dragging) sendBack() else onDragEnd()
                MotionEvent.ACTION_CANCEL -> if (dragging) onDragEnd()
            }
            true
        }
    }

    /**
     * Centre of the bottom bar, used like the system navigation bar: a quick swipe up closes the
     * window; touching and holding for a moment (a tick confirms it) lets you drag the window.
     */
    private fun navListener(): View.OnTouchListener {
        var downX = 0f
        var downY = 0f
        var downTime = 0L
        var startX = 0
        var startY = 0
        var holding = false   // long press reached: the window follows the finger
        var gone = false      // the swipe was too slow or sideways: ignore the rest of this touch
        var target: View? = null
        val hold = Runnable {
            holding = true
            target?.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        }
        return View.OnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    target = v
                    downX = e.rawX
                    downY = e.rawY
                    downTime = e.eventTime
                    startX = lp.x
                    startY = lp.y
                    holding = false
                    gone = false
                    ui.postDelayed(hold, HOLD_MS)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (holding) {
                        setBounds(startX + dx.toInt(), startY + dy.toInt(), lp.width, lp.height)
                    } else if (!gone) {
                        if (Math.hypot(dx.toDouble(), dy.toDouble()) > slop * 2) ui.removeCallbacks(hold)
                        val elapsed = e.eventTime - downTime
                        if (-dy > dp(SWIPE_DP) && -dy > Math.abs(dx) && elapsed <= SWIPE_MS) {
                            gone = true
                            ui.removeCallbacks(hold)
                            close()
                        } else if (elapsed > SWIPE_MS && Math.hypot(dx.toDouble(), dy.toDouble()) > slop * 2) {
                            gone = true // slow drag before the hold: neither a swipe nor a move
                        }
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    ui.removeCallbacks(hold)
                    holding = false
                }
            }
            true
        }
    }

    /**
     * @param anchorRight the right edge of the window must stay where it is (left resize dot)
     */
    private fun setBounds(x: Int, y: Int, w: Int, h: Int, anchorRight: Boolean = false) {
        if (closed || !added || imeShift) return
        val screen = screenSize()
        val area = usableArea()
        val nw = w.coerceIn(minW, screen[0])
        val nh = h.coerceIn(minH, area.height())
        val nx = x
        lp.width = nw
        lp.height = nh
        // there is no title bar to grab, so the bottom bar (and its centre pill) must stay on screen
        // and above the system navigation bar
        lp.x = nx.coerceIn(dp(48) - nw / 2, screen[0] - dp(48) - nw / 2)
        lp.y = y.coerceIn(minOf(area.top, area.top + dp(160) - nh), maxOf(area.top, area.bottom - nh))
        try { wm.updateViewLayout(root, lp) } catch (_: Exception) { }
    }

    // ------------------------------------------------------------------ virtual display

    private fun startDisplay(w: Int, h: Int) {
        val st = surfaceTexture ?: return
        if (display != null || closed) return
        displayW = w
        displayH = h
        st.setDefaultBufferSize(w, h)
        val s = Surface(st)
        surface = s

        val dm = ctx.getSystemService(DisplayManager::class.java)
        var created: VirtualDisplay? = null
        for (flags in intArrayOf(FLAGS_TRUSTED, FLAGS_FULL, FLAGS_BASIC)) {
            try {
                created = dm.createVirtualDisplay("GameSpace-$pkg", w, h, displayDpi, s, flags)
                if (created != null) break
            } catch (_: Exception) {
            }
        }
        val vd = created
        if (vd == null) {
            fail()
            return
        }
        display = vd
        displayId = vd.display.displayId
        launchApp()
    }

    private fun scheduleResize(w: Int, h: Int) {
        pendingW = w
        pendingH = h
        // scaleOnly apps are resized once, when the drag ends (see onDragEnd); until then the
        // TextureView just stretches the picture
        if (scaleOnly) return
        if (resizeScheduled) return
        resizeScheduled = true
        // the app re-lays itself out on every resize, so limit it to about 16 per second
        // (a bit slower while the density changes, which restarts some apps)
        val slower = dpiFor(w) != displayDpi
        ui.postDelayed({
            resizeScheduled = false
            if (closed) return@postDelayed
            val vd = display ?: return@postDelayed
            if (pendingW <= 0 || pendingH <= 0) return@postDelayed
            val dpi = dpiFor(pendingW)
            if (pendingW == displayW && pendingH == displayH && dpi == displayDpi) return@postDelayed
            displayW = pendingW
            displayH = pendingH
            displayDpi = dpi // the whole UI follows the window size
            surfaceTexture?.setDefaultBufferSize(displayW, displayH)
            // every app is watched, not only the known ones: a restart that escapes is pulled back
            resizeTriggered = true
            startGuard(GUARD_MS * GUARD_ROUNDS)
            try { vd.resize(displayW, displayH, displayDpi) } catch (_: Exception) { }
        }, if (slower) 120L else 60L)
    }

    /**
     * `--display` starts the app on the virtual display. NEW_TASK | MULTIPLE_TASK (0x18000000)
     * asks for a fresh task there.
     *
     * Why WhatsApp / WhatsApp Business used to open full screen: they start through a trampoline
     * activity (`.Main`) that launches the real home activity from inside the app. This ROM does
     * not give ADD_TRUSTED_DISPLAY to apps, so the virtual display is untrusted, and Android
     * refuses a launch made by another app onto it ("Failed to put Task ... on display N"). The
     * home activity then opens on the main display, rotates the screen and pauses the game.
     * Root (uid 0) may start anything on any display, so for those apps we skip the trampoline
     * and start the real activity directly (see [directComponent]). Other apps start as before.
     *
     * Safety net for any other app with a trampoline: after the start we look at where its new
     * task really is. If it escaped to another display we read its real activity, force-stop the
     * app, start that activity directly (and remember it), and as a last step try to move the task.
     * Failing is decided only on positive evidence (the task seen on another display); if the
     * dump simply does not show the app yet, the window is kept instead of being torn down.
     */
    private fun launchApp() {
        InputBridge.start(ctx)
        val id = displayId
        val direct = directComponent()
        val first = direct ?: component.flattenToShortString()
        val keepRunning = pkg == ctx.packageName || pkg in Prefs(ctx).games
        fun startCmd(c: String) = "am start --display $id -f $LAUNCH_FLAGS -n $c"
        fun isStarted(out: String) = out.contains("Starting:", true) &&
            !out.contains("Error", true) &&
            !out.contains("Activity not started", true)

        Thread {
            var baseline: Set<Int> = emptySet()
            // Root for every app: windowing settings that let any activity (resizable or not) live
            // on a secondary display, and make sure our own app may use a trusted display.
            Root.run(
                "settings put global force_resizable_activities 1; " +
                "settings put global enable_non_resizable_multi_window 1; " +
                "settings put global enable_freeform_support 1; " +
                "pm grant ${ctx.packageName} android.permission.ADD_TRUSTED_DISPLAY"
            )
            // the app must not be able to take audio focus from the game (friends in voice chat)
            AudioFocusGuard.block(ctx, Prefs(ctx), pkg)
            if (closed) AudioFocusGuard.release(Prefs(ctx), pkg) // the window was closed in the meantime
            if (!keepRunning) {
                // fresh start for every app: a singleTask / already running app would otherwise be
                // brought to the front on the main display instead of starting on the virtual display
                directLaunch = true
                Root.run("am force-stop $pkg; sleep 0.3")
                // cards left in Recents by earlier floating windows (force-stop does not remove them)
                Root.run(helperCmd("purge $pkg"))
            } else {
                // a game GameSpace manages is never stopped; tasks that already exist must not be
                // mistaken for the new one
                baseline = records(Root.run("dumpsys activity activities").orEmpty().replace("\r", ""))
                    .map { it.task }.toSet()
            }
            var out = Root.run(startCmd(first)).orEmpty()
            var ok = isStarted(out)
            if (!ok && first != component.flattenToShortString()) {
                // the activity we guessed is not startable on this build: forget it and use the launcher one
                forgetComponent()
                out = Root.run(startCmd(component.flattenToShortString())).orEmpty()
                ok = isStarted(out)
                Log.i(TAG, "direct start of $pkg refused, launcher activity ok=$ok")
            }
            Log.i(TAG, "start $pkg on display $id with $first (direct=${direct != null}) ok=$ok")
            if (ok) {
                var res = waitLanding(id, baseline)
                if (res.tasks.isNotEmpty()) ownTasks = res.tasks
                if (res.state == Landing.ESCAPED) {
                    if (direct != null) forgetComponent()
                    directLaunch = true
                    val real = res.component ?: first
                    val retry = Root.run("am force-stop $pkg; sleep 0.3; ${startCmd(real)}").orEmpty()
                    ok = isStarted(retry)
                    Log.i(TAG, "retry $pkg with $real ok=$ok")
                    if (ok) {
                        res = waitLanding(id, emptySet())
                        if (res.state == Landing.ESCAPED && res.task != null) {
                            Root.run("am display move-stack ${res.task} $id")
                            res = waitLanding(id, emptySet())
                        }
                        if (res.tasks.isNotEmpty()) ownTasks = res.tasks
                        if (res.state == Landing.ESCAPED) ok = false else rememberComponent(real)
                    }
                }
            }
            val success = ok
            if (!success) {
                // the next logcat then shows why the app died or was refused
                val crash = Root.run("logcat -b crash -d -t 60").orEmpty().takeLast(4000)
                Log.w(TAG, "launch of $pkg failed. Recent crash log:\n$crash")
            }
            ui.post {
                if (!closed && !success) fail()
            }
            // any app may restart itself a few seconds after start (splash, consent, language); a
            // restart made by the app is refused on our display and lands on the main screen
            if (success) startGuard(GUARD_MS * GUARD_ROUNDS)
        }.start()
    }

    /** A resize drag of a [scaleOnly] window ended: resize its display once, shortly after. */
    private fun onDragEnd() {
        if (!scaleOnly) return
        ui.removeCallbacks(commitResize)
        ui.postDelayed(commitResize, 150L) // let the TextureView report its final size first
    }

    private fun applyPendingResize() {
        if (closed) return
        val vd = display ?: return
        val w = pendingW
        val h = pendingH
        if (w <= 0 || h <= 0) return
        val dpi = dpiFor(w)
        if (w == displayW && h == displayH && dpi == displayDpi) return
        displayW = w
        displayH = h
        displayDpi = dpi
        surfaceTexture?.setDefaultBufferSize(w, h)
        // the app may restart itself now: watch for it and pull it back if it escapes
        resizeTriggered = true
        startGuard(GUARD_MS * GUARD_ROUNDS)
        try { vd.resize(w, h, dpi) } catch (_: Exception) { }
    }

    /**
     * Root watchdog for [scaleOnly] apps (TikTok). For [durationMs] (extended by every call), any
     * task of the app that shows up on another display is moved back onto this window's display
     * with `am display move-stack`, so a self-restart after the start or after a resize never
     * leaves the app full screen on the main display (which rotates the screen and pauses the game).
     */
    private fun startGuard(durationMs: Long) {
        guardUntil = SystemClock.uptimeMillis() + durationMs
        if (guardRunning) return
        guardRunning = true
        Thread {
            try {
                while (!closed && SystemClock.uptimeMillis() < guardUntil) {
                    Thread.sleep(GUARD_MS)
                    val id = displayId
                    if (closed || id < 0) break
                    val dump = Root.run("dumpsys activity activities").orEmpty().replace("\r", "")
                    val recs = records(dump).filter { !it.finishing }
                    for (task in recs.filter { it.display >= 0 && it.display != id }.map { it.task }.distinct()) {
                        Log.w(TAG, "$pkg task $task left display $id, moving it back")
                        val moved = Root.run("am display move-stack $task $id").orEmpty()
                        if (resizeTriggered) launchPrefs.edit().putBoolean("restart_$pkg", true).apply()
                        if (moved.contains("Exception", true) || moved.contains("Error", true) ||
                            moved.contains("Unknown", true)
                        ) {
                            // this ROM cannot move the task: start the same activity again, straight
                            // onto our display (root may do that on any display)
                            val comp = recs.first { it.task == task }.component
                            Root.run("am force-stop $pkg; sleep 0.3; am start --display $id -f $LAUNCH_FLAGS -n $comp")
                            directLaunch = true
                        }
                    }
                    val here = recs.filter { it.display == id }.map { it.task }
                    if (here.isNotEmpty()) ownTasks = (ownTasks + here).distinct()
                }
            } catch (_: Exception) {
            } finally {
                guardRunning = false
            }
        }.start()
    }

    private enum class Landing { ON_DISPLAY, ESCAPED, UNKNOWN }

    private class Result(
        val state: Landing,
        val component: String?,
        val task: Int?,
        val tasks: List<Int> = emptyList()
    )

    /** One activity of this app in `dumpsys activity activities`, with the display it is on. */
    private class Rec(val display: Int, val task: Int, val component: String, val finishing: Boolean)

    /**
     * Reads the activities of this app from `dumpsys activity activities` and the display each one
     * belongs to. A display block starts at a "Display #N" line in column 0 and lasts until the
     * next line in column 0; blank lines between its tasks do not end it.
     */
    private fun records(dump: String): List<Rec> {
        val list = ArrayList<Rec>()
        var display = -1
        for (line in dump.lineSequence()) {
            if (line.isEmpty()) continue
            if (line[0] != ' ') {
                display = if (line.startsWith("Display #")) {
                    line.removePrefix("Display #").takeWhile { it.isDigit() }.toIntOrNull() ?: -1
                } else {
                    -1
                }
                continue
            }
            val m = HIST.find(line) ?: continue
            val comp = m.groupValues[1]
            if (!comp.startsWith("$pkg/")) continue
            val task = m.groupValues[2].toIntOrNull() ?: continue
            list.add(Rec(display, task, comp, m.groupValues[3].isNotEmpty()))
        }
        return list
    }

    /**
     * Polls until a new task of this app shows up. ON_DISPLAY: it is on the virtual display.
     * ESCAPED: it is on another display. UNKNOWN: the dump never showed it (kept as success).
     */
    private fun waitLanding(id: Int, baseline: Set<Int>): Result {
        var dump = ""
        for (attempt in 0 until 5) {
            Thread.sleep(if (attempt == 0) 700L else 500L)
            dump = Root.run("dumpsys activity activities").orEmpty().replace("\r", "")
            val recs = records(dump).filter { it.task !in baseline && !it.finishing }
            if (recs.any { it.display == id }) {
                Log.i(TAG, "$pkg is on display $id")
                return Result(Landing.ON_DISPLAY, null, null, recs.filter { it.display == id }.map { it.task }.distinct())
            }
            val away = recs.firstOrNull { it.display >= 0 && it.display != id }
            if (away != null) {
                Log.w(TAG, "$pkg escaped to display ${away.display} (task ${away.task}, ${away.component})")
                return Result(Landing.ESCAPED, away.component, away.task)
            }
        }
        val seen = dump.lineSequence()
            .filter { it.startsWith("Display #") || it.contains(pkg) }
            .take(30).joinToString("\n")
        Log.w(TAG, "$pkg not seen in dumpsys for display $id; keeping the window. Relevant lines:\n$seen")
        return Result(Landing.UNKNOWN, null, null)
    }

    // ------------------------------------------------------------------ real start activity

    private val launchPrefs get() = ctx.getSharedPreferences("floating_launch", Context.MODE_PRIVATE)

    /**
     * The activity to start directly, skipping the app's trampoline: one learned earlier, else the
     * built-in one for WhatsApp, YouTube and TikTok. Only returned if the app really has it.
     */
    private fun directComponent(): String? {
        val candidates = ArrayList<String>()
        launchPrefs.getString("real_$pkg", null)?.let { candidates.add(it) }
        knownReal(pkg)?.forEach { candidates.add("$pkg/$it") }
        for (flat in candidates) {
            val cn = ComponentName.unflattenFromString(flat) ?: continue
            try {
                ctx.packageManager.getActivityInfo(cn, 0)
                return cn.flattenToShortString()
            } catch (_: Exception) {
            }
        }
        return null
    }

    private fun rememberComponent(flat: String) {
        if (flat != component.flattenToShortString()) {
            launchPrefs.edit().putString("real_$pkg", flat).apply()
        }
    }

    private fun forgetComponent() {
        launchPrefs.edit().remove("real_$pkg").apply()
    }

    // ------------------------------------------------------------------ task cleanup

    /** Root command that runs [InputServer] (the root helper) once with these arguments. */
    private fun helperCmd(args: String): String =
        "CLASSPATH='${ctx.applicationInfo.sourceDir}' app_process /system/bin android.gamespace.InputServer $args"

    /**
     * Removes this window's tasks when it closes. Releasing the virtual display does not remove
     * them: depending on the ROM they move to the main display and stay as cards in Recents, so
     * every open of the same app stacked one more card (three WhatsApp windows = three cards).
     * Tasks are removed through the task service like swiping the cards away. If the dump never
     * showed our tasks (UNKNOWN landing), an app we started directly is purged by package, since
     * we had already force-stopped it at launch.
     */
    private fun shouldStopApp(): Boolean {
        val prefs = Prefs(ctx)
        return prefs.floatKillOnClose &&
            pkg != ctx.packageName &&
            pkg !in prefs.floatKeepAlive &&
            pkg !in prefs.games // never stop a game that GameSpace is managing
    }

    private fun cleanupTasks() {
        val ids = ownTasks
        val purge = directLaunch
        val kill = shouldStopApp()
        if (ids.isEmpty() && !purge && !kill) return
        Thread {
            try {
                Thread.sleep(400) // let the display release finish moving or destroying the tasks
                if (ids.isNotEmpty()) Root.run(helperCmd("remove " + ids.joinToString(" ")))
                if (purge) Root.run(helperCmd("purge $pkg"))
                // optional (Settings > Floating Window): also stop the process and its services
                if (kill) {
                    Root.run("am force-stop $pkg")
                    Log.i(TAG, "force-stopped $pkg after its window closed")
                }
            } catch (_: Exception) {
            }
        }.start()
    }

    // ------------------------------------------------------------------ input

    private fun forwardTouch(v: View, e: MotionEvent) {
        if (displayId < 0) return
        if (e.actionMasked == MotionEvent.ACTION_DOWN) focusApp()
        if (e.actionMasked == MotionEvent.ACTION_UP) {
            // the tap may just have opened the keyboard: check for it soon, so the window moves up at once
            ui.removeCallbacks(pokeIme)
            ui.postDelayed(pokeIme, 250)
        }
        val sx = displayW.toFloat() / v.width.coerceAtLeast(1)
        val sy = displayH.toFloat() / v.height.coerceAtLeast(1)
        val sb = StringBuilder("T ")
            .append(e.action).append(' ')
            .append(displayId).append(' ')
            .append(e.pointerCount)
        for (i in 0 until e.pointerCount) {
            sb.append(' ').append(e.getPointerId(i))
                .append(' ').append(e.getX(i) * sx)
                .append(' ').append(e.getY(i) * sy)
        }
        InputBridge.send(sb.toString())
    }

    /**
     * Android only shows the keyboard for an app whose display has the input focus, and a touch
     * does not always move that focus here (after you used the game, for instance), so a tap on a
     * text field could bring up nothing. Before every touch, root gives this window's task the
     * focus if another display has it (see [TaskFocus]); it costs nothing when it already is ours.
     */
    private fun focusApp() {
        val task = ownTasks.lastOrNull() ?: return
        InputBridge.send("F $displayId $task")
    }

    private fun sendBack() {
        if (displayId >= 0) InputBridge.send("K $displayId 4")
    }

    // ------------------------------------------------------------------ lifecycle

    private fun fail() {
        Toast.makeText(ctx, R.string.floating_window_unsupported, Toast.LENGTH_LONG).show()
        close()
    }

    fun close() {
        if (closed) return
        closed = true
        ui.removeCallbacks(pokeIme)
        ImeWatcher.remove(imeListener)
        ui.removeCallbacksAndMessages(null)
        try { display?.release() } catch (_: Exception) { }
        display = null
        cleanupTasks()
        Thread { AudioFocusGuard.release(Prefs(ctx), pkg) }.start()
        try { surface?.release() } catch (_: Exception) { }
        surface = null
        if (added) {
            try { wm.removeView(root) } catch (_: Exception) { }
            added = false
        }
        onClosed(pkg)
    }

    companion object {
        /** Default window ratio (width : height). */
        private const val RATIO_W = 12f
        private const val RATIO_H = 20f

        private const val TAG = "GameSpaceFloat"

        /** `* Hist #0: ActivityRecord{hash u0 pkg/.Activity t123 f}` in `dumpsys activity activities` */
        private val HIST = Regex("""\* Hist\s+#\d+: ActivityRecord\{[0-9a-f]+ u\d+ (\S+) t(\d+)( f)?\}""")

        /**
         * Apps whose launcher activity is only a trampoline, and the activity it hands over to
         * (first one the installed app really has wins). WhatsApp Business shares WhatsApp's
         * class names. YouTube starts through `Shell$HomeActivity`, which hands over to
         * `WatchWhileActivity`.
         */
        private val KNOWN_REAL = mapOf(
            "com.whatsapp" to listOf("com.whatsapp.home.ui.HomeActivity"),
            "com.whatsapp.w4b" to listOf("com.whatsapp.home.ui.HomeActivity"),
            "com.google.android.youtube" to listOf(
                "com.google.android.apps.youtube.app.WatchWhileActivity",
                "com.google.android.apps.youtube.app.watchwhile.WatchWhileActivity"
            )
        )

        /**
         * TikTok starts through `splash.SplashActivity`, a trampoline that launches `main.MainActivity`
         * from inside the app. Like WhatsApp and YouTube, it is started directly through root
         * (the first one the installed build really has wins). All TikTok builds share these
         * class names (com.zhiliaoapp.musically, the Lite / Go builds, TikTok Asia, Douyin).
         */
        private val TIKTOK_REAL = listOf("com.ss.android.ugc.aweme.main.MainActivity")

        private fun knownReal(pkg: String): List<String>? =
            KNOWN_REAL[pkg] ?: if (SCALE_ONLY_PREFIXES.any { pkg.startsWith(it) }) TIKTOK_REAL else null

        private const val GUARD_ROUNDS = 16
        private const val GUARD_MS = 500L

        /**
         * Package prefixes of the apps that restart on resize and are resized only after the drag (see [scaleOnly]):
         * TikTok (com.zhiliaoapp.musically, also the Lite / Go builds), TikTok Asia / Indonesia
         * (com.ss.android.ugc.trill) and Douyin (com.ss.android.ugc.aweme).
         */
        private val SCALE_ONLY_PREFIXES = listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.")

        /**
         * `am start -f` flags: NEW_TASK | MULTIPLE_TASK (0x18000000) asks for a fresh task on the
         * virtual display, EXCLUDE_FROM_RECENTS (0x00800000) keeps that task out of the Recents
         * screen, because the app belongs to the GameSpace window and not to the user's own task
         * list. Without it every Floating Window launch added another card for the same app.
         */
        private const val LAUNCH_FLAGS = "0x18800000"

        private const val HOLD_MS = 300L   // touch and hold on the pill before the window can be moved
        private const val SWIPE_MS = 450L  // a swipe up must be this quick to close the window
        private const val SWIPE_DP = 40    // and this long

        private const val MODE_MOVE = 0
        private const val MODE_RESIZE_LEFT = 1
        private const val MODE_RESIZE_RIGHT = 2

        private val BAR = 0xFF1C1C1F.toInt()
        private val TEXT = 0xFFEDEDED.toInt()

        // DisplayManager.VIRTUAL_DISPLAY_FLAG_*; some are @hide, so the values are written out
        private const val FLAG_PUBLIC = 1 shl 0
        private const val FLAG_OWN_CONTENT_ONLY = 1 shl 3
        private const val FLAG_SUPPORTS_TOUCH = 1 shl 6
        private const val FLAG_DESTROY_CONTENT_ON_REMOVAL = 1 shl 8
        private const val FLAG_TRUSTED = 1 shl 10

        /** Public display with its own content; the app on it is removed when the display goes. */
        private const val FLAGS_FULL =
            FLAG_PUBLIC or FLAG_OWN_CONTENT_ONLY or FLAG_SUPPORTS_TOUCH or FLAG_DESTROY_CONTENT_ON_REMOVAL

        /**
         * Trusted display: apps may start their own activities on it (WhatsApp does, and on an
         * untrusted display Android sends those to the main screen). Needs ADD_TRUSTED_DISPLAY,
         * which many ROMs will not grant, so this is only the first attempt.
         */
        private const val FLAGS_TRUSTED = FLAGS_FULL or FLAG_TRUSTED

        /** Fallback if a ROM rejects the hidden flags. */
        private const val FLAGS_BASIC = FLAG_PUBLIC or FLAG_OWN_CONTENT_ONLY or FLAG_DESTROY_CONTENT_ON_REMOVAL
    }
}
