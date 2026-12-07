package android.gamespace

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.view.ContextThemeWrapper
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings

/** Foreground service: watches which app is in front and toggles game mode. */
class GameMonitorService : Service() {

    private lateinit var prefs: Prefs
    private lateinit var mode: GameMode
    private lateinit var overlay: OverlayController
    private val ui = Handler(Looper.getMainLooper())

    private var currentGame: String? = null

    /** A non-game app whose performance profile is applied right now. */
    private var currentProfileApp: String? = null
    private var lastForeground: String? = null
    private var firstTick = true
    private var screenOn = true

    /**
     * Battery: the detector is one tiny UsageEvents query every few seconds, and it stops
     * completely while the screen is off. Everything heavy (root shell, FPS/CPU sampling,
     * overlay windows) only exists while a game is open and is torn down when it closes.
     */
    private val poll = object : Runnable {
        override fun run() {
            if (!screenOn) return
            try {
                tick()
                // vendor power daemons may write their own CPU / GPU values back over the active mode
                if (currentGame != null || currentProfileApp != null) PerfModes.guard(this@GameMonitorService, prefs)
                if (currentGame != null) TouchRate.guard(this@GameMonitorService, prefs)
            } catch (_: Exception) {
            }
            ui.postDelayed(this, if (currentGame != null) 2000L else 3000L)
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    screenOn = false
                    ui.removeCallbacks(poll)
                    overlay.setScreenOn(false)
                }
                Intent.ACTION_SCREEN_ON -> {
                    screenOn = true
                    firstTick = true // re-check what is in front after the screen was off
                    if (currentGame != null) TouchRate.guard(this@GameMonitorService, prefs, force = true) // the driver may reset the rate on screen off
                    overlay.setScreenOn(true)
                    ui.removeCallbacks(poll)
                    ui.post(poll)
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        mode = GameMode(this, prefs)
        BypassCharging.reconcile(this) // a reboot resets the kernel switch
        mode.recoverPerf() // a performance mode left behind by a crash / reboot is undone
        TouchRate.refreshCaps(this, prefs) // what this phone's touch controller can do
        Thread { AudioFocusGuard.recover(prefs) }.start() // an app left blocked by a crashed window
        // overlay views get a plain framework theme (the app theme is Material 3 / AppCompat)
        overlay = OverlayController(ContextThemeWrapper(this, android.R.style.Theme_Material_NoActionBar), mode)

        val channel = NotificationChannel(
            CHANNEL, getString(R.string.channel_name), NotificationManager.IMPORTANCE_MIN
        )
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)

        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, notification)
        }
        registerReceiver(
            screenReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
            }
        )
        screenOn = getSystemService(android.os.PowerManager::class.java).isInteractive
        if (screenOn) ui.post(poll)
        overlay.syncSidebar()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        overlay.syncSidebar() // every start (also from the settings switch) re-reads the sidebar option
        return START_STICKY
    }

    override fun onDestroy() {
        ui.removeCallbacks(poll)
        try {
            unregisterReceiver(screenReceiver)
        } catch (_: Exception) {
        }
        mode.exit()
        overlay.shutdown()
        super.onDestroy()
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val text = if (Perms.hasUsageAccess(this)) R.string.notif_text else R.string.notif_no_usage
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_game)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(getString(text))
            .setContentIntent(open)
            .setOngoing(true)
            .build()
    }

    private fun tick() {
        // nothing to watch for: no games, no app profiles and nothing to restore
        if (prefs.games.isEmpty() && currentGame == null && currentProfileApp == null &&
            !mode.hasSavedState() && prefs.perfProfiles().isEmpty()
        ) return
        val fg = foregroundPackage() ?: return
        if (fg == lastForeground) return
        lastForeground = fg

        if (fg in prefs.games) {
            if (currentGame != fg) {
                currentGame = fg
                currentProfileApp = null // the game's own mode replaces a profile app's mode
                mode.enter(fg)
                if (prefs.overlay) overlay.show(fg)
            }
        } else if (!isTransient(fg)) {
            if (currentGame != null || mode.hasSavedState()) {
                currentGame = null
                mode.exit() // also puts CPU / GPU limits back
                overlay.hide()
            }
            // an app with its own performance profile, outside the game list
            val profile = prefs.perfProfile(fg)
            if (profile != PerfModes.GLOBAL) {
                if (currentProfileApp != fg) {
                    currentProfileApp = fg
                    mode.applyPerf(profile)
                }
            } else if (currentProfileApp != null) {
                currentProfileApp = null
                mode.restorePerf()
            }
        }
    }

    /** Most recent app that came to the foreground, or null when nothing changed recently. */
    @Suppress("DEPRECATION")
    private fun foregroundPackage(): String? {
        val usm = getSystemService(UsageStatsManager::class.java)
        val now = System.currentTimeMillis()
        // first run: look back an hour so a game that is already open is detected
        val window = if (firstTick) 3_600_000L else 6_000L
        firstTick = false
        val events = usm.queryEvents(now - window, now) ?: return null
        val e = UsageEvents.Event()
        var pkg: String? = null
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            // MOVE_TO_FOREGROUND == ACTIVITY_RESUMED (1)
            if (e.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) pkg = e.packageName
        }
        return pkg
    }

    /** Overlays that appear on top of a game without meaning the game was left. */
    private fun isTransient(pkg: String): Boolean {
        if (pkg == packageName || pkg == "com.android.systemui" || pkg == "android") return true
        // an app opened in a Floating Window sits on top of the game: the game was not left
        if (FloatingApps.isFloating(pkg)) return true
        val ime = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            ?.substringBefore('/')
        return pkg == ime
    }

    companion object {
        private const val CHANNEL = "gamespace_service"

        fun start(ctx: Context) {
            ctx.startForegroundService(Intent(ctx, GameMonitorService::class.java))
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, GameMonitorService::class.java))
        }
    }
}
