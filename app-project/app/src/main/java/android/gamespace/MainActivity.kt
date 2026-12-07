package android.gamespace

import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.imageview.ShapeableImageView
import com.google.android.material.materialswitch.MaterialSwitch

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: Prefs
    private lateinit var gamesBox: LinearLayout
    private lateinit var permBox: LinearLayout
    private lateinit var heroStatus: TextView
    private var perfProfilesStatus: TextView? = null
    private var touchStatus: TextView? = null
    private val ui = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = Prefs(this)
        UiTheme.apply(this, prefs) // theme first, before the window is created
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        UiTheme.decorate(this, prefs)

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
        }

        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.inflateMenu(R.menu.main_menu)
        toolbar.setOnMenuItemClickListener {
            when (it.itemId) {
                R.id.action_info -> showInfo()
                R.id.action_language -> showLanguages()
            }
            true
        }

        gamesBox = findViewById(R.id.games_box)
        permBox = findViewById(R.id.perm_box)
        heroStatus = findViewById(R.id.hero_status)
        findViewById<View>(R.id.btn_games).setOnClickListener {
            startActivity(Intent(this, GameListActivity::class.java))
        }

        // hero: master switch
        val heroSwitch = findViewById<MaterialSwitch>(R.id.hero_switch)
        heroSwitch.isChecked = prefs.serviceEnabled
        updateHero()
        heroSwitch.setOnCheckedChangeListener { _, on ->
            prefs.serviceEnabled = on
            if (on || prefs.sidebarMode) GameMonitorService.start(this) else GameMonitorService.stop(this)
            updateHero()
        }

        // appearance: theme, light / dark, transparency, AMOLED
        val look = findViewById<LinearLayout>(R.id.appearance_box)
        addChoice(
            look, R.string.ui_theme_title,
            listOf(R.string.ui_theme_m3, R.string.ui_theme_glass), prefs.uiTheme
        ) {
            prefs.uiTheme = it
            recreate()
        }
        addChoice(
            look, R.string.ui_mode_title,
            listOf(R.string.ui_mode_system, R.string.ui_mode_light, R.string.ui_mode_dark), prefs.uiMode
        ) {
            prefs.uiMode = it
            UiTheme.applyNightMode(prefs) // recreates this screen when the effective mode changes
        }
        if (prefs.uiTheme == UiTheme.GLASS) {
            addSwitch(look, R.string.ui_trans_title, R.string.ui_trans_desc, prefs.uiTransGlass) {
                prefs.uiTransGlass = it
                recreate()
            }
        } else {
            addSwitch(look, R.string.ui_trans_title, R.string.ui_trans_desc, prefs.uiTransM3) {
                prefs.uiTransM3 = it
                recreate()
            }
            addSwitch(look, R.string.ui_amoled_title, R.string.ui_amoled_desc, prefs.uiAmoled) {
                prefs.uiAmoled = it
                recreate()
            }
        }

        // device information
        val dev = findViewById<LinearLayout>(R.id.device_box)
        addInfo(dev, R.string.dev_device, DeviceInfo.name)
        addInfo(dev, R.string.dev_chipset, DeviceInfo.chipset)
        val gpuValue = addInfo(dev, R.string.dev_gpu, DeviceInfo.gpu.ifEmpty { "…" })
        addInfo(dev, R.string.dev_android, "${DeviceInfo.android} (API ${android.os.Build.VERSION.SDK_INT})")
        val am = getSystemService(android.app.ActivityManager::class.java)
        val mi = android.app.ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        addInfo(dev, R.string.dev_ram, DeviceInfo.gb(mi.totalMem))
        addInfo(dev, R.string.dev_storage, DeviceInfo.storage().second)
        DeviceInfo.loadGpu { ui.post { gpuValue.text = DeviceInfo.gpu.ifEmpty { "--" } } }

        // game mode
        val mode = findViewById<LinearLayout>(R.id.mode_box)
        addSwitch(mode, R.string.dnd_title, R.string.dnd_desc, prefs.dnd) { prefs.dnd = it }
        addSwitch(mode, R.string.heads_title, R.string.heads_desc, prefs.blockHeadsUp) { prefs.blockHeadsUp = it }
        addSwitch(mode, R.string.ram_title, R.string.ram_desc, prefs.cleanRam) { prefs.cleanRam = it }
        // performance mode (root): ROM default / Eco / Balance / Perf+, plus a mode per app
        addChoice(
            mode, R.string.perf_title,
            PerfModes.ALL.map { PerfModes.labelRes(it) }, prefs.perfMode
        ) { prefs.perfMode = it }
        addPerfProfilesRow(mode)
        addTouchRateRow(mode)
        addSwitch(mode, R.string.gesture_title, R.string.gesture_desc, prefs.gestureGuard) { prefs.gestureGuard = it }

        // panel & HUD
        val panel = findViewById<LinearLayout>(R.id.panel_box)
        // panel theme: Default, Liquid Glass or Ego+ (light / dark applies to Liquid Glass only)
        lateinit var glassModeRow: View
        addChoice(
            panel, R.string.panel_theme_title,
            listOf(R.string.panel_theme_default, R.string.panel_theme_glass, R.string.panel_theme_ego), prefs.panelTheme
        ) {
            prefs.panelTheme = it
            glassModeRow.visibility = if (it == 1) View.VISIBLE else View.GONE
        }
        glassModeRow = addChoice(
            panel, R.string.panel_glass_mode_title,
            listOf(R.string.ui_mode_system, R.string.ui_mode_light, R.string.ui_mode_dark), prefs.panelGlassMode
        ) { prefs.panelGlassMode = it }
        glassModeRow.visibility = if (prefs.panelTheme == 1) View.VISIBLE else View.GONE
        addSwitch(panel, R.string.overlay_title, R.string.overlay_desc, prefs.overlay) { prefs.overlay = it }
        addSwitch(panel, R.string.hud_title, R.string.hud_desc, prefs.hud) { prefs.hud = it }
        addChoice(
            panel, R.string.side_title,
            listOf(R.string.side_left, R.string.side_right), prefs.handleSide
        ) { prefs.handleSide = it }
        addChoice(
            panel, R.string.hudpos_title,
            listOf(R.string.hudpos_left, R.string.hudpos_center, R.string.hudpos_right), prefs.hudPos
        ) { prefs.hudPos = it }
        addQuickToolsRow(panel)
        addSwitch(panel, R.string.fx_anim_title, R.string.fx_anim_desc, prefs.panelAnim) { prefs.panelAnim = it }
        addSwitch(panel, R.string.fx_haptic_title, R.string.fx_haptic_desc, prefs.panelHaptic) { prefs.panelHaptic = it }

        // floating window
        val floating = findViewById<LinearLayout>(R.id.float_box)
        addSwitch(floating, R.string.float_kill_title, R.string.float_kill_desc, prefs.floatKillOnClose) {
            prefs.floatKillOnClose = it
        }
        addSwitch(floating, R.string.float_voice_title, R.string.float_voice_desc, prefs.floatKeepVoice) {
            prefs.floatKeepVoice = it
        }
        addKeepAliveRow(floating)
        addSwitch(floating, R.string.sidebar_title, R.string.sidebar_desc, prefs.sidebarMode) { on ->
            prefs.sidebarMode = on
            if (on || prefs.serviceEnabled) {
                try {
                    GameMonitorService.start(this) // the service (re)reads the option on every start
                } catch (_: Exception) {
                }
            } else {
                GameMonitorService.stop(this)
            }
        }

        if (prefs.serviceEnabled || prefs.sidebarMode) {
            try {
                GameMonitorService.start(this)
            } catch (_: Exception) {
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshGames()
        refreshPerfProfiles()
        refreshTouchRate()
        refreshPermissions()
    }

    private fun updateHero() {
        heroStatus.setText(if (prefs.serviceEnabled) R.string.hero_on else R.string.hero_off)
    }

    // ------------------------------------------------------------ dialogs

    private fun showInfo() {
        MaterialAlertDialogBuilder(this)
            .setIcon(R.drawable.ic_info)
            .setTitle(R.string.info_title)
            .setMessage(R.string.info_body)
            .setPositiveButton(R.string.ok, null)
            .show()
    }

    /** Per-app language (AppCompat keeps it on every Android version, Android 13+ also lists it in Settings). */
    private fun showLanguages() {
        val tags = listOf("", "en-US", "in", "zh-CN", "ru", "hi", "es")
        val names = listOf(
            getString(R.string.language_system),
            "English (US)", "Bahasa Indonesia", "中文（简体）", "Русский", "हिन्दी", "Español"
        )
        val current = AppCompatDelegate.getApplicationLocales().toLanguageTags()
        var checked = tags.indexOfFirst { it.isNotEmpty() && current.startsWith(it.substringBefore('-')) }
        if (checked < 0) checked = 0
        MaterialAlertDialogBuilder(this)
            .setIcon(R.drawable.ic_language)
            .setTitle(R.string.language_title)
            .setSingleChoiceItems(names.toTypedArray(), checked) { dialog, which ->
                val list = if (tags[which].isEmpty()) LocaleListCompat.getEmptyLocaleList()
                else LocaleListCompat.forLanguageTags(tags[which])
                dialog.dismiss()
                AppCompatDelegate.setApplicationLocales(list)
            }
            .show()
    }

    // ------------------------------------------------------------ games

    private fun refreshGames() {
        gamesBox.removeAllViews()
        val pm = packageManager
        val games = prefs.games.mapNotNull { pkg ->
            try {
                Triple(
                    pkg,
                    pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString(),
                    pm.getApplicationIcon(pkg)
                )
            } catch (e: Exception) {
                null
            }
        }.sortedBy { it.second.lowercase() }

        val inflater = LayoutInflater.from(this)
        if (games.isEmpty()) {
            val empty = inflater.inflate(R.layout.item_perm, gamesBox, false)
            empty.findViewById<TextView>(R.id.title).setText(R.string.games_empty)
            empty.findViewById<View>(R.id.status).visibility = View.GONE
            gamesBox.addView(empty)
        } else {
            for ((pkg, name, icon) in games) {
                val row = inflater.inflate(R.layout.item_game, gamesBox, false)
                row.findViewById<ShapeableImageView>(R.id.icon).setImageDrawable(icon)
                row.findViewById<TextView>(R.id.name).text = name
                row.setOnClickListener {
                    packageManager.getLaunchIntentForPackage(pkg)?.let { startActivity(it) }
                }
                gamesBox.addView(row)
            }
        }
    }

    // ------------------------------------------------------------ permissions

    private fun refreshPermissions() {
        permBox.removeAllViews()
        val nm = getSystemService(NotificationManager::class.java)

        addPerm(R.string.perm_usage, Perms.hasUsageAccess(this)) {
            startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        }
        addPerm(R.string.perm_overlay, Perms.hasOverlay(this)) {
            startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            )
        }
        addPerm(R.string.perm_dnd, nm.isNotificationPolicyAccessGranted) {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
        }
        addPerm(R.string.perm_secure, Perms.hasSecureSettings(this), null)

        val rootRow = addPerm(R.string.perm_root, null, null)
        Thread {
            val ok = Root.available()
            ui.post { if (!isFinishing && !isDestroyed) setStatus(rootRow, ok) }
        }.start()
    }

    private fun addPerm(titleRes: Int, granted: Boolean?, onClick: (() -> Unit)?): View {
        val row = LayoutInflater.from(this).inflate(R.layout.item_perm, permBox, false)
        row.findViewById<TextView>(R.id.title).setText(titleRes)
        if (granted == null) row.findViewById<TextView>(R.id.status).setText(R.string.checking)
        else setStatus(row, granted)
        if (onClick != null) row.setOnClickListener { onClick() } else row.isClickable = false
        permBox.addView(row)
        return row
    }

    private fun setStatus(row: View, granted: Boolean) {
        val tv = row.findViewById<TextView>(R.id.status)
        tv.setText(if (granted) R.string.granted else R.string.not_granted)
        tv.setTextColor(
            MaterialColors.getColor(
                tv,
                if (granted) androidx.appcompat.R.attr.colorPrimary else androidx.appcompat.R.attr.colorError
            )
        )
    }

    // ------------------------------------------------------------ widgets

    private fun addInfo(parent: ViewGroup, titleRes: Int, value: String): TextView {
        val row = LayoutInflater.from(this).inflate(R.layout.item_perm, parent, false)
        row.findViewById<TextView>(R.id.title).setText(titleRes)
        val v = row.findViewById<TextView>(R.id.status)
        v.text = value
        v.gravity = Gravity.END
        row.isClickable = false
        parent.addView(row)
        return v
    }

    private fun addSwitch(
        parent: ViewGroup, titleRes: Int, descRes: Int, checked: Boolean, onChange: (Boolean) -> Unit
    ) {
        val row = LayoutInflater.from(this).inflate(R.layout.item_switch, parent, false)
        row.findViewById<TextView>(R.id.title).setText(titleRes)
        row.findViewById<TextView>(R.id.desc).setText(descRes)
        val sw = row.findViewById<MaterialSwitch>(R.id.sw)
        sw.isChecked = checked
        sw.setOnCheckedChangeListener { _, on -> onChange(on) }
        row.setOnClickListener { sw.toggle() }
        parent.addView(row)
    }

    /**
     * Touch sampling rate (root). The row shows what this phone supports: "Not supported" when its touch
     * controller matches no profile, otherwise the rate that will be used in games; a tap lists the
     * rates the phone offers.
     */
    private fun addTouchRateRow(parent: ViewGroup) {
        val row = LayoutInflater.from(this).inflate(R.layout.item_perm, parent, false)
        row.findViewById<TextView>(R.id.title).setText(R.string.touch_title)
        touchStatus = row.findViewById(R.id.status)
        row.setOnClickListener { showTouchPicker() }
        parent.addView(row)
        refreshTouchRate()
        // ask the phone (root) what its touch controller can do; the answer is cached
        TouchRate.refreshCaps(this, prefs) { ui.post { refreshTouchRate() } }
    }

    private fun refreshTouchRate() {
        val caps = TouchRate.cached(prefs)
        touchStatus?.text = when {
            caps == null -> getString(R.string.touch_checking)
            !caps.supported -> getString(R.string.touch_unsupported)
            else -> getString(TouchRate.labelRes(TouchRate.effective(prefs)))
        }
    }

    private fun showTouchPicker() {
        val caps = TouchRate.cached(prefs)
        if (caps == null || !caps.supported) {
            Toast.makeText(
                this,
                if (caps == null) R.string.touch_checking else R.string.touch_unsupported_long,
                Toast.LENGTH_LONG
            ).show()
            return
        }
        val names = caps.presets.map { getString(TouchRate.labelRes(it)) }.toTypedArray()
        val current = caps.presets.indexOf(TouchRate.effective(prefs)).coerceAtLeast(0)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.touch_title)
            .setSingleChoiceItems(names, current) { dialog, which ->
                prefs.touchRate = caps.presets[which]
                dialog.dismiss()
                refreshTouchRate()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** Performance profiles: opens the list where each app gets its own performance mode. */
    private fun addPerfProfilesRow(parent: ViewGroup) {
        val row = LayoutInflater.from(this).inflate(R.layout.item_perm, parent, false)
        row.findViewById<TextView>(R.id.title).setText(R.string.perf_profiles_title)
        perfProfilesStatus = row.findViewById(R.id.status)
        refreshPerfProfiles()
        row.setOnClickListener { startActivity(Intent(this, PerfProfilesActivity::class.java)) }
        parent.addView(row)
    }

    private fun refreshPerfProfiles() {
        val n = prefs.perfProfiles().size
        perfProfilesStatus?.text =
            if (n == 0) getString(R.string.perf_profiles_none) else getString(R.string.perf_profiles_count, n)
    }

    /** Row that opens the whitelist of apps that are never stopped when their window closes. */
    /** Quick Tools: show / hide the panel tiles and put them in the order you like. */
    private fun addQuickToolsRow(parent: ViewGroup) {
        val row = LayoutInflater.from(this).inflate(R.layout.item_perm, parent, false)
        row.findViewById<TextView>(R.id.title).setText(R.string.qt_title)
        val status = row.findViewById<TextView>(R.id.status)
        fun refresh() {
            status.text = getString(R.string.qt_status, QuickTools.visible(prefs).size, QuickTools.DEFAULT.size)
        }
        refresh()
        row.setOnClickListener { showQuickToolsEditor(::refresh) }
        parent.addView(row)
    }

    private fun showQuickToolsEditor(onDone: () -> Unit) {
        fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
        val order = QuickTools.order(prefs).toMutableList()
        val hidden = QuickTools.hidden(prefs).toMutableSet()
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(4), dp(12), dp(4))
        }
        val bg = TypedValue()
        theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, bg, true)

        fun save() {
            prefs.toolOrder = order.joinToString(",")
            prefs.toolHidden = hidden.joinToString(",")
            onDone()
        }

        lateinit var render: () -> Unit
        fun arrow(text: String, enabled: Boolean, onClick: () -> Unit) = TextView(this).apply {
            this.text = text
            textSize = 20f
            gravity = Gravity.CENTER
            alpha = if (enabled) 1f else 0.25f
            setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface))
            setBackgroundResource(bg.resourceId)
            if (enabled) setOnClickListener { onClick() }
            minimumWidth = dp(44)
            minimumHeight = dp(44)
        }
        render = {
            list.removeAllViews()
            order.forEachIndexed { i, kind ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                val name = TextView(this).apply {
                    setText(QuickTools.nameRes(kind))
                    textSize = 16f
                    setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface))
                }
                row.addView(name, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                row.addView(arrow("▲", i > 0) {
                    order.add(i - 1, order.removeAt(i))
                    save(); render()
                })
                row.addView(arrow("▼", i < order.size - 1) {
                    order.add(i + 1, order.removeAt(i))
                    save(); render()
                })
                val sw = MaterialSwitch(this).apply {
                    isChecked = kind !in hidden
                    setOnCheckedChangeListener { _, on ->
                        if (on) hidden.remove(kind) else hidden.add(kind)
                        save()
                    }
                }
                row.addView(sw, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = dp(8) })
                list.addView(row, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(52)
                ))
            }
        }
        render()

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.qt_title)
            .setMessage(R.string.qt_hint)
            .setView(ScrollView(this).apply { addView(list) })
            .setPositiveButton(R.string.ok, null)
            .setNeutralButton(R.string.qt_reset, null)
            .show()
        // Reset keeps the dialog open so the list can be seen going back to default
        dialog.getButton(android.content.DialogInterface.BUTTON_NEUTRAL).setOnClickListener {
            order.clear()
            order.addAll(QuickTools.DEFAULT)
            hidden.clear()
            save(); render()
        }
    }

    private fun addKeepAliveRow(parent: ViewGroup) {
        val row = LayoutInflater.from(this).inflate(R.layout.item_perm, parent, false)
        row.findViewById<TextView>(R.id.title).setText(R.string.float_keep_title)
        val status = row.findViewById<TextView>(R.id.status)
        fun refresh() {
            val n = prefs.floatKeepAlive.size
            status.text = if (n == 0) getString(R.string.float_keep_none) else getString(R.string.float_keep_count, n)
        }
        refresh()
        row.setOnClickListener { showKeepAlivePicker(::refresh) }
        parent.addView(row)
    }

    private fun showKeepAlivePicker(onDone: () -> Unit) {
        val pm = packageManager
        val apps = pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0
        ).map { it.activityInfo.applicationInfo }
            .distinctBy { it.packageName }
            .filter { it.packageName != packageName }
            .sortedBy { pm.getApplicationLabel(it).toString().lowercase() }
        val labels = apps.map { pm.getApplicationLabel(it).toString() }.toTypedArray()
        val selected = prefs.floatKeepAlive.toMutableSet()
        val checked = BooleanArray(apps.size) { apps[it].packageName in selected }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.float_keep_title)
            .setMultiChoiceItems(labels, checked) { _, which, on ->
                if (on) selected.add(apps[which].packageName) else selected.remove(apps[which].packageName)
            }
            .setPositiveButton(R.string.ok) { _, _ ->
                prefs.floatKeepAlive = selected
                onDone()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** Segmented buttons (single choice). */
    private fun addChoice(
        parent: ViewGroup, titleRes: Int, options: List<Int>, current: Int, onChange: (Int) -> Unit
    ): View {
        val row = LayoutInflater.from(this).inflate(R.layout.item_choice, parent, false)
        row.findViewById<TextView>(R.id.title).setText(titleRes)
        val group = row.findViewById<MaterialButtonToggleGroup>(R.id.group)
        val ids = ArrayList<Int>()
        options.forEach { res ->
            val b = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle)
            b.id = View.generateViewId()
            b.setText(res)
            b.isSingleLine = true
            group.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            ids.add(b.id)
        }
        group.check(ids[current.coerceIn(0, ids.size - 1)])
        group.addOnButtonCheckedListener { _, id, isChecked ->
            if (isChecked) onChange(ids.indexOf(id))
        }
        parent.addView(row)
        return row
    }
}
