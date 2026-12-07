# Changelog

Newest first. The current version is **v2.0**. Earlier release notes did not always say which version a change shipped in; those changes are grouped under *Also in v2.0 (version not recorded)*.

## v2.0 (current)

### Performance
- **Performance modes**: Default ROM, Eco, Balance and Perf+, with **per-app profiles** (*Game mode → Performance profiles*). Works on any chipset through `assets/gs_perf.sh` (root): CPU clusters from `cpufreq/policy*`, GPUs from devfreq / kgsl, limits as percentages of the hardware range, original values saved and restored. Tunable through `/data/adb/gamespace/perf.conf`. The old "Performance mode" switch is replaced (an install that had it on starts as Perf+).
- The panel's PERFORMANCE card, the Performance Quick Tools tile (tap = next mode) and the main screen all use the same modes, in every panel theme.

### Floating Window
- New **Floating Window panel** next to the GameSpace panel (replaces the old card and the old floating dock).
- **Game voice chat stays audible** while a floating app plays sound (`AudioFocusGuard.kt`). Setting: *Keep game voice chat*.

### Quick Tools
- New **Touch Sampling Rate** tool (`gs_touch.sh`, `TouchRate.kt`): Default ROM, 120 / 240 / 360 / 480 Hz and Max, but only the presets the phone's touch driver really supports. It works through profiles (built in for the OPlus `game_switch_enable` and Xiaomi `bump_sample_rate` nodes, extendable in `touch_profiles.conf`), reads every write back, restores the ROM's value after the game and re-applies it when the driver resets it (screen off). The tile and the app row are hidden / "Not supported" on a phone it cannot control.
- New Quick Tools: **Color Inversion** and **Simcard Options** (adds the `MODIFY_PHONE_STATE` privileged permission, so reboot after flashing).

### Also in v2.0 (version not recorded)

#### Floating Window rewrite
- **Rewrite**: no longer uses the ROM's freeform mode (`--windowingMode 5`), which gave a tiny window that could not be moved or resized. Each app runs on its own virtual display shown in a GameSpace overlay window (`FloatWindow.kt`); touches are injected by a small root helper (`InputServer.kt`). No reboot is needed for this feature.
- New layout: no title bar, default ratio 12:20; bottom bar with Back / resize dots and a centre pill (swipe up = close, hold and drag = move).
- New settings: **Sidebar mode** (the dock is available all the time, without a game) and **Stop app when its window closes** with a *Never stop these apps* whitelist.
- Floating apps are started with `FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS` and their tasks are removed when the window closes (before, every launch left a card in Recents).
- WhatsApp, WhatsApp Business, YouTube and TikTok start their real activity directly through root (their launcher activity is only a trampoline that Android refuses on a virtual display, so the app opened full screen). A root watchdog moves any task that escapes back into the window; TikTok is resized once, after the drag. Other trampoline apps are learned automatically. Logcat tag: `GameSpaceFloat`.
- Keyboard: when the on-screen keyboard opens the window moves up so the message field stays visible (`ImeWatcher.kt`).
- Keyboard fix: Android only shows the keyboard for an app whose display has the input focus, and a touch did not always move that focus to the floating window (for example after using the game), so tapping a text field could bring up nothing. Before every touch, the root helper now gives the window's task the focus when another display has it (`TaskFocus` in `InputServer.kt`). Keyboard detection also reads `dumpsys input_method` and runs right after a tap, so the window moves above the keyboard immediately.

#### Panel and app
- New panel theme **Ego+** (`EgoDrawable.kt`, `EgoViews.kt`).
- **Liquid Glass "Aurora"** redesigned from scratch as a stack of floating glass islands (`LiquidGlass.kt`).
- New app **Appearance** card: Material Design 3 (Transparency and AMOLED modes) or Liquid Glass, light / dark / system. Logic in `UiTheme.kt`.
- Quick Tools can be switched off and reordered (*Panel & HUD → Quick Tools*).
- Touch feedback: buttons squish and give a short vibration tick (`PanelFx.kt`), with two switches in *Panel & HUD*.
- Clean RAM shows how many MB were freed; brightness and volume sliders show the percentage while dragging.
- *Save FPS / GPU diagnostics* now also lists the CPU / GPU frequency layout, the performance log and the audio focus stack.

## v1.9.1
- Floating Window launched apps with the correct `am start --windowingMode 5` command (the old command passed a `--bounds` option that `am start` does not have, so every launch failed). *Replaced by the virtual-display rewrite in v2.0.*
- The panel section is now "VOLUME & DISPLAY", with the media volume slider above the brightness slider.
- The panel closes when the Floating Window dock opens, and the monitor service no longer stops game mode while a floating app is on screen.

## v1.9
- Sniper Scope partial-screen magnification is centered and re-centers if its window is moved.
- Performance mode, keep screen on, gesture guard, DND and block heads-up became individual Quick Tools tiles.
- Floating Window got its own card above Media, with a draggable dock to choose apps. At that time it used Android freeform windows, which needed the freeform feature flag and a reboot after flashing. *Replaced in v2.0.*

## v1.8
- Display and audio controls unified: brightness and media volume sliders are adjacent, with Display Filter below them.
- Notification alert became a Quick Tools cycle tile (Sound, Vibrate, Silent).
- Sniper Scope uses Android partial-screen magnification and needs the GameSpace accessibility service.
- The Floating Window card provided a selectable in-game launcher for apps with launcher activities.

## v1.7
- New Quick Tools: Dual Internet, Mic On/Off and Bypass Charging (with a Bypass Charging tile in Android quick settings and a bypass icon next to the ⓘ button in the panel header).

## v1.6
- The package name is now `android.gamespace`, a different app from `android.simple.gamespace`: settings and the game list start fresh (remove the old package data if you like).
- FPS is computed from the real timestamp span (fixes values at about half of the real FPS at 120 fps).
