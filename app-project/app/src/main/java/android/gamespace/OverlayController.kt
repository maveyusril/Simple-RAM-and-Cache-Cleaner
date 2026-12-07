package android.gamespace

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min

/**
 * All floating windows of GameSpace while a game is running:
 *  - a thin edge handle (top left / top right) that opens the panel when swiped
 *  - the slide-in panel
 *  - the mini HUD and the crosshair (display filters use the colour matrix, no window needed)
 */
class OverlayController(private val ctx: Context, private val mode: GameMode) {

    private val wm = ctx.getSystemService(WindowManager::class.java)
    private val ui = Handler(Looper.getMainLooper())
    private val prefs = Prefs(ctx)
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop

    private var game: String? = null
    private var startTime = 0L

    private var handle: HandleView? = null
    private var handleLp: WindowManager.LayoutParams? = null
    private var hudBox: View? = null
    private var hudBar: StatBar? = null
    private var crosshair: View? = null
    private var panelRoot: FrameLayout? = null
    private var panel: GamePanel? = null
    private var dock: FloatingDock? = null

    // sidebar mode: edge handle + Floating Window dock only, no game needed, no GameSpace panel
    private var sideHandle: HandleView? = null
    private var sideRoot: FrameLayout? = null
    private var sideDock: FloatingDock? = null
    private var released = false
    private var sideOpened = false

    private var screenOn = true
    private var downX = 0f
    private var downY = 0f
    private var opened = false

    private val sampler = Sampler(ctx) { s ->
        hudBar?.bind(s)
        panel?.updateStats(s)
    }

    /** "Repeat one" watcher for the media card: 1 s tick only while it is on, 5 s otherwise. */
    private val repeatTick = object : Runnable {
        override fun run() {
            if (game == null || !screenOn) return
            val on = prefs.repeatOne
            if (on) {
                try {
                    MediaRepeat.check(ctx)
                } catch (_: Exception) {
                }
            }
            ui.postDelayed(this, if (on) 1000L else 5000L)
        }
    }

    private val host = object : PanelHost {
        override fun close() = closePanel(true)
        override fun onHudChanged() = syncHud()
        override fun onCrosshairChanged() = syncCrosshair()
        override fun onFilterChanged() = syncFilter()
        override fun onKeepOnChanged() = applyKeepOn()
        override fun screenshot() = takeScreenshot()
        override fun toggleRecord() = doToggleRecord()
        override fun cleanRam() = doCleanRam()
        override fun diagnostics() = doDiagnostics()
    }

    // ================================================================ public

    fun show(g: String) {
        if (!Perms.hasOverlay(ctx)) return
        removeSidebar() // the game panel already contains the Floating Window dock
        val changed = game != g
        game = g
        sampler.gamePkg = g
        if (handle != null) {
            if (changed) resetFilter() // switched straight to another game
            return
        }

        startTime = SystemClock.elapsedRealtime()
        addHandle()
        if (handle == null) return

        resetFilter() // every launch starts with the display filter off
        ui.removeCallbacks(repeatTick)
        ui.post(repeatTick)
        syncHud()
        syncCrosshair()
        if (prefs.refreshHz > 0) mode.setRefreshRate(prefs.refreshHz)
    }

    /**
     * Display filters are never kept between games: every launch starts with the filter "off",
     * and any matrix a crashed session left behind is cleared.
     */
    private fun resetFilter() {
        prefs.filter = "off"
        prefs.filterApplied = false
        Thread { Filters.clearMatrix() }.start()
    }

    fun hide() {
        ui.removeCallbacks(repeatTick)
        closePanel(false)
        hudBox?.let { safeRemove(it) }
        hudBox = null
        hudBar = null
        crosshair?.let { safeRemove(it) }
        crosshair = null
        // in sidebar mode the floating windows are not tied to the game
        if (!prefs.sidebarMode) FloatingApps.hide()
        SniperScope.disable()
        resetFilter()
        handle?.let { safeRemove(it) }
        handle = null
        handleLp = null
        sampler.stop()
        RootSession.close() // no idle root shell once the game is closed
        game = null
        sampler.gamePkg = null
        syncSidebar()
    }

    /** Service is going away: everything goes, including the sidebar and any floating windows. */
    fun shutdown() {
        released = true
        hide()
        removeSidebar()
        FloatingApps.hide()
    }

    // ================================================================ sidebar

    /** Shows or removes the sidebar handle according to the setting (never while a game is running). */
    fun syncSidebar() {
        if (released) return
        if (prefs.sidebarMode && game == null && Perms.hasOverlay(ctx)) addSideHandle() else removeSidebar()
    }

    private fun addSideHandle() {
        if (sideHandle != null) return
        val right = prefs.handleSide == 1
        val v = HandleView(ctx, right, PanelTheme.from(ctx, prefs))
        val lp = params(dp(22), dp(110), WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
        lp.gravity = Gravity.TOP or (if (right) Gravity.END else Gravity.START)
        lp.y = dp(70)
        v.setOnTouchListener { _, e -> onSideTouch(e, right) }
        try {
            wm.addView(v, lp)
            sideHandle = v
        } catch (_: Exception) {
        }
    }

    private fun removeSidebar() {
        closeSidebar(false)
        sideHandle?.let { safeRemove(it) }
        sideHandle = null
    }

    private fun onSideTouch(e: MotionEvent, right: Boolean): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.rawX
                downY = e.rawY
                sideOpened = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.rawX - downX
                if (!sideOpened && (if (right) -dx else dx) > dp(14)) {
                    sideOpened = true
                    openSidebar()
                }
            }
            MotionEvent.ACTION_UP -> {
                val still = abs(e.rawX - downX) < slop && abs(e.rawY - downY) < slop
                if (!sideOpened && still) openSidebar()
            }
        }
        return true
    }

    private fun openSidebar() {
        if (sideRoot != null || sideHandle == null) return
        val right = prefs.handleSide == 1
        val dockW = dp(FloatingDock.WIDTH_DP)
        val fd = FloatingDock(ctx, prefs) { pkg -> launchFloating(pkg) }
        val dockView = fd.build()
        val theme = PanelTheme.from(ctx, prefs)

        val scrim = FrameLayout(ctx)
        val scrimGlass = theme.scrimBg(right)
        if (scrimGlass != null) scrim.background = scrimGlass else scrim.setBackgroundColor(theme.dockScrim)
        scrim.setOnClickListener { closeSidebar(true) }
        val clp = FrameLayout.LayoutParams(
            dockW, FrameLayout.LayoutParams.WRAP_CONTENT,
            (if (right) Gravity.END else Gravity.START) or Gravity.CENTER_VERTICAL
        )
        clp.setMargins(dp(8), dp(24), dp(8), dp(24))
        scrim.addView(dockView, clp)

        val lp = params(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            0,
            full = true
        )
        theme.applyBlur(lp)
        try {
            wm.addView(scrim, lp)
        } catch (_: Exception) {
            fd.destroy()
            return
        }
        sideRoot = scrim
        sideDock = fd
        dockView.translationX = if (right) (dockW + dp(16)).toFloat() else -(dockW + dp(16)).toFloat()
        dockView.animate().translationX(0f).setDuration(200).start()
        scrim.alpha = 0f
        scrim.animate().alpha(1f).setDuration(200).start()
        sideHandle?.visibility = View.INVISIBLE
    }

    private fun closeSidebar(animate: Boolean) {
        val root = sideRoot ?: return
        sideRoot = null
        sideDock?.destroy()
        sideDock = null
        if (animate && root.childCount > 0) {
            val c = root.getChildAt(0)
            val out = if (prefs.handleSide == 1) (c.width + dp(16)).toFloat() else -(c.width + dp(16)).toFloat()
            c.animate().translationX(out).setDuration(160).withEndAction { safeRemove(root) }.start()
            root.animate().alpha(0f).setDuration(160).start()
        } else {
            safeRemove(root)
        }
        sideHandle?.visibility = View.VISIBLE
    }

    /** The screen turned off / on: no sampling while nobody can see the HUD. */
    fun setScreenOn(on: Boolean) {
        screenOn = on
        ui.removeCallbacks(repeatTick)
        if (on && game != null) ui.post(repeatTick)
        updateSampler()
    }

    // ================================================================ handle

    private fun addHandle() {
        val right = prefs.handleSide == 1
        val v = HandleView(ctx, right, PanelTheme.from(ctx, prefs))
        val lp = params(dp(22), dp(110), WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or keepFlag())
        lp.gravity = Gravity.TOP or (if (right) Gravity.END else Gravity.START)
        lp.y = dp(70)
        v.setOnTouchListener { _, e -> onHandleTouch(e, right) }
        try {
            wm.addView(v, lp)
            handle = v
            handleLp = lp
        } catch (_: Exception) {
        }
    }

    private fun onHandleTouch(e: MotionEvent, right: Boolean): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.rawX
                downY = e.rawY
                opened = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.rawX - downX
                val inward = if (right) -dx else dx
                if (!opened && inward > dp(14)) {
                    opened = true
                    openPanel()
                }
            }
            MotionEvent.ACTION_UP -> {
                val still = abs(e.rawX - downX) < slop && abs(e.rawY - downY) < slop
                if (!opened && still) openPanel()
            }
        }
        return true
    }

    private fun keepFlag() = if (prefs.keepOn) WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON else 0

    private fun applyKeepOn() {
        val v = handle ?: return
        val lp = handleLp ?: return
        lp.flags = (lp.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON.inv()) or keepFlag()
        try {
            wm.updateViewLayout(v, lp)
        } catch (_: Exception) {
        }
    }

    // ================================================================ panel

    private fun openPanel() {
        if (panelRoot != null || handle == null) return
        GS.ACCENT = GS.RED
        val right = prefs.handleSide == 1

        val sw = ctx.resources.displayMetrics.widthPixels
        var w = if (sw > dp(700)) min(dp(600), (sw * 0.64f).toInt()) else (sw * 0.92f).toInt()
        // the Floating Window panel sits next to the GameSpace panel: both must fit on screen
        val dockW = dp(FloatingDock.WIDTH_DP)
        val gap = dp(8)
        if (w + gap + dockW > sw - dp(16)) w = sw - dp(16) - gap - dockW
        val twoCol = w >= dp(500)
        // Ego+ is one wide card (nearly the whole screen next to the dock) with up to three columns
        val ego = PanelTheme.from(ctx, prefs).ego
        if (ego) w = min(dp(900), sw - dp(16) - gap - dockW)
        val cols = if (ego) (if (w >= dp(620)) 3 else if (w >= dp(430)) 2 else 1) else if (twoCol) 2 else 1

        val gp = GamePanel(ctx, prefs, mode, host)
        val gamePanelView = gp.build(game, startTime, twoCol, cols)
        val fd = FloatingDock(ctx, prefs) { pkg -> launchFloating(pkg) }
        val dockView = fd.build()

        // dock on the inner side (towards the game), GameSpace panel stays on the screen edge
        val dockHolder = FrameLayout(ctx)
        dockHolder.addView(dockView, FrameLayout.LayoutParams(dockW, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        val content = LinearLayout(ctx)
        content.orientation = LinearLayout.HORIZONTAL
        // Ego+ card is as tall as its content (centred, like the dock); the others fill the height
        val panelLp = if (ego) LinearLayout.LayoutParams(w, LinearLayout.LayoutParams.WRAP_CONTENT)
            .apply { gravity = Gravity.CENTER_VERTICAL }
        else LinearLayout.LayoutParams(w, LinearLayout.LayoutParams.MATCH_PARENT)
        val dockLp = LinearLayout.LayoutParams(dockW, LinearLayout.LayoutParams.MATCH_PARENT)
        if (right) {
            dockLp.marginEnd = gap
            content.addView(dockHolder, dockLp)
            content.addView(gamePanelView, panelLp)
        } else {
            dockLp.marginStart = gap
            content.addView(gamePanelView, panelLp)
            content.addView(dockHolder, dockLp)
        }
        val totalW = w + gap + dockW

        val theme = PanelTheme.from(ctx, prefs)
        val scrim = FrameLayout(ctx)
        val scrimGlass = theme.scrimBg(right)
        if (scrimGlass != null) scrim.background = scrimGlass else scrim.setBackgroundColor(theme.scrim)
        scrim.setOnClickListener { closePanel(true) }
        scrim.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 28) {
                val cut = insets.displayCutout
                if (cut != null) {
                    v.setPadding(cut.safeInsetLeft, cut.safeInsetTop, cut.safeInsetRight, cut.safeInsetBottom)
                }
            }
            insets
        }
        val clp = FrameLayout.LayoutParams(
            totalW, FrameLayout.LayoutParams.MATCH_PARENT,
            (if (right) Gravity.END else Gravity.START) or Gravity.CENTER_VERTICAL
        )
        clp.setMargins(dp(8), dp(8), dp(8), dp(8))
        scrim.addView(content, clp)

        val lp = params(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            0,
            full = true
        )
        theme.applyBlur(lp) // Liquid Glass / Ego+: frost the game behind the panel (Android 12+)
        try {
            wm.addView(scrim, lp)
        } catch (_: Exception) {
            gp.destroy()
            fd.destroy()
            return
        }
        panelRoot = scrim
        panel = gp
        dock = fd

        content.translationX = if (right) totalW.toFloat() else -totalW.toFloat()
        content.animate().translationX(0f).setDuration(200).start()
        scrim.alpha = 0f
        scrim.animate().alpha(1f).setDuration(200).start()

        handle?.visibility = View.INVISIBLE
        updateSampler()
    }

    private fun closePanel(animate: Boolean) {
        val root = panelRoot ?: return
        panelRoot = null
        panel?.destroy()
        panel = null
        dock?.destroy()
        dock = null
        GS.ACCENT = GS.RED

        fun finish() {
            safeRemove(root)
        }

        if (animate && root.childCount > 0) {
            val c = root.getChildAt(0)
            val right = prefs.handleSide == 1
            val out = if (right) c.width.toFloat() else -c.width.toFloat()
            c.animate().translationX(out).setDuration(160).withEndAction { finish() }.start()
            root.animate().alpha(0f).setDuration(160).start()
        } else {
            finish()
        }
        handle?.visibility = View.VISIBLE
        updateSampler()
    }

    // ================================================================== HUD

    private fun syncHud() {
        if (prefs.hud && game != null && handle != null) {
            if (hudBox == null) {
                val bar = StatBar(ctx, STAT_LABELS, compact = true, weighted = false)
                val box = LinearLayout(ctx)
                box.setPadding(dp(8), dp(4), dp(8), dp(4))
                box.background = GradientDrawable().apply {
                    setColor(0xD0000000.toInt())
                    cornerRadius = dp(8).toFloat()
                }
                box.addView(bar.view)

                val lp = params(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    alpha = HUD_ALPHA
                )
                val g = when (prefs.hudPos) {
                    0 -> Gravity.START
                    2 -> Gravity.END
                    else -> Gravity.CENTER_HORIZONTAL
                }
                lp.gravity = Gravity.TOP or g
                lp.x = if (prefs.hudPos == 1) 0 else dp(8)
                lp.y = dp(4)
                try {
                    wm.addView(box, lp)
                    hudBox = box
                    hudBar = bar
                } catch (_: Exception) {
                }
            }
        } else {
            hudBox?.let { safeRemove(it) }
            hudBox = null
            hudBar = null
        }
        updateSampler()
    }

    private fun updateSampler() {
        if (screenOn && (hudBox != null || panelRoot != null)) sampler.start() else sampler.stop()
    }

    // ============================================================ crosshair

    private fun syncCrosshair() {
        if (!(prefs.crosshair && game != null && handle != null)) {
            crosshair?.let { safeRemove(it) }
            crosshair = null
            return
        }
        val jet = prefs.crossStyle == 5
        val size = if (jet) dp((prefs.crossSize * 5).coerceIn(160, 360)) else dp(prefs.crossSize)
        var v = crosshair
        if (v != null && (v is JetHudView) != jet) { // style family changed: rebuild the window
            safeRemove(v)
            crosshair = null
            v = null
        }
        if (v == null) {
            v = if (jet) JetHudView(ctx) else CrosshairView(ctx)
            val lp = params(
                size, size,
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                full = true,
                alpha = if (jet) JET_ALPHA else CROSS_ALPHA
            )
            lp.gravity = Gravity.CENTER
            try {
                wm.addView(v, lp)
            } catch (_: Exception) {
                return
            }
            crosshair = v
        }
        if (v is JetHudView) v.color = prefs.crossColor
        else if (v is CrosshairView) {
            v.style = prefs.crossStyle
            v.color = prefs.crossColor
        }

        val lp = v.layoutParams as? WindowManager.LayoutParams
        if (lp != null && lp.width != size) {
            lp.width = size
            lp.height = size
            try {
                wm.updateViewLayout(v, lp)
            } catch (_: Exception) {
            }
        }
    }

    // ================================================================ filter

    private fun syncFilter() {
        val m = Filters.find(prefs.filter).matrix
        if (m == null) {
            if (prefs.filterApplied) {
                prefs.filterApplied = false
                Thread { Filters.clearMatrix() }.start()
            }
        } else {
            prefs.filterApplied = true
            Thread { Filters.applyMatrix(m) }.start()
        }
    }

    // ================================================================ actions

    private fun timestamp() = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

    private fun setOverlaysVisible(visible: Boolean) {
        val vis = if (visible) View.VISIBLE else View.INVISIBLE
        handle?.visibility = vis
        hudBox?.visibility = vis
        crosshair?.visibility = vis
    }

    private fun takeScreenshot() {
        closePanel(false)
        setOverlaysVisible(false) // keep our own UI out of the picture
        ui.postDelayed({
            Thread {
                val dir = "/storage/emulated/0/Pictures/Screenshots"
                val path = "$dir/GameSpace_${timestamp()}.png"
                val out = RootSession.exec("mkdir -p $dir && screencap -p $path && echo OK")
                    ?: Root.run("mkdir -p $dir && screencap -p $path && echo OK")
                val ok = out?.contains("OK") == true
                ui.post {
                    setOverlaysVisible(true)
                    if (ok) MediaScannerConnection.scanFile(ctx, arrayOf(path), null, null)
                    toast(if (ok) R.string.toast_screenshot else R.string.toast_screenshot_fail)
                }
            }.start()
        }, 90)
    }

    private fun doToggleRecord() {
        closePanel(true)
        Thread {
            val running = !Root.run("pidof screenrecord").isNullOrBlank()
            if (running) {
                Root.run("pkill -2 screenrecord") // SIGINT so the mp4 is finalised
                ui.post { toast(R.string.toast_record_stopped) }
            } else {
                val dir = "/storage/emulated/0/Movies"
                Root.run("mkdir -p $dir")
                Root.spawn(
                    "screenrecord --bit-rate 12000000 --time-limit 180 $dir/GameSpace_${timestamp()}.mp4"
                )
                ui.post { toast(R.string.toast_record_started) }
            }
        }.start()
    }

    private fun doCleanRam() {
        closePanel(true)
        Thread {
            val freed = mode.cleanRam(game)
            ui.post {
                // how much RAM the clean really freed (0 when it was already clean)
                val text = if (freed > 0) ctx.getString(R.string.toast_cleaned_mb, freed)
                else ctx.getString(R.string.toast_cleaned_none)
                Toast.makeText(ctx, text, Toast.LENGTH_LONG).show()
            }
        }.start()
    }

    /** Close the panels first so the floating window opens over the game, not behind the scrim. */
    private fun launchFloating(pkg: String) {
        closePanel(true)
        closeSidebar(true)
        ui.postDelayed({ if (game != null || prefs.sidebarMode) FloatingApps.launch(ctx, pkg) }, 220)
    }

    private fun doDiagnostics() {
        closePanel(true)
        val g = game
        Thread {
            val ok = Diagnostics.run(g)
            ui.post { toast(if (ok) R.string.toast_diag else R.string.toast_diag_fail) }
        }.start()
    }

    // ================================================================ helpers

    private fun toast(res: Int) = Toast.makeText(ctx, res, Toast.LENGTH_SHORT).show()

    private fun safeRemove(v: View) {
        try {
            wm.removeView(v)
        } catch (_: Exception) {
        }
    }

    private fun dp(v: Int) = (v * ctx.resources.displayMetrics.density).toInt()

    /**
     * @param full  lay the window out over the whole physical display, also behind the camera
     *              cutout and the system bars, so its centre is the real screen centre
     * @param alpha window alpha. Since Android 12 touches that pass through another app's overlay
     *              windows are blocked when their combined opacity is above 0.8, so every
     *              see-through overlay stays low and their sum stays under that limit.
     */
    private fun params(
        w: Int,
        h: Int,
        flags: Int,
        full: Boolean = false,
        alpha: Float = 1f
    ): WindowManager.LayoutParams {
        val lp = WindowManager.LayoutParams(
            w, h,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        lp.alpha = alpha
        if (full) {
            lp.flags = lp.flags or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
            if (Build.VERSION.SDK_INT >= 30) {
                lp.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                lp.fitInsetsTypes = 0
            } else if (Build.VERSION.SDK_INT >= 28) {
                lp.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        return lp
    }
}

// HUD (top) and crosshair (centre) never overlap, so each stays under Android's 0.8 untrusted-touch limit.
private const val HUD_ALPHA = 0.7f
private const val CROSS_ALPHA = 0.7f
private const val JET_ALPHA = 0.55f
