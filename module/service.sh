#!/system/bin/sh
# Grant GameSpace the permissions that normally need manual setup.

PKG=android.gamespace

until [ "$(getprop sys.boot_completed)" = "1" ]; do
  sleep 2
done
sleep 10

# Only act if the app is actually installed
pm path "$PKG" >/dev/null 2>&1 || exit 0

pm grant "$PKG" android.permission.WRITE_SECURE_SETTINGS 2>/dev/null
pm grant "$PKG" android.permission.POST_NOTIFICATIONS 2>/dev/null
pm grant "$PKG" android.permission.MEDIA_CONTENT_CONTROL 2>/dev/null
appops set "$PKG" GET_USAGE_STATS allow 2>/dev/null
appops set "$PKG" SYSTEM_ALERT_WINDOW allow 2>/dev/null
appops set "$PKG" WRITE_SETTINGS allow 2>/dev/null
cmd notification allow_dnd "$PKG" 2>/dev/null
cmd deviceidle whitelist +"$PKG" 2>/dev/null

# Floating Window: Android only creates freeform windows when these are enabled.
# The module also ships the freeform feature flag in system/etc/permissions.
settings put global development_settings_enabled 1 2>/dev/null
settings put global force_resizable_activities 1 2>/dev/null
settings put global enable_freeform_support 1 2>/dev/null
settings put global enable_non_resizable_multi_window 1 2>/dev/null
# Lets Floating Window create a trusted virtual display, so every app (also the ones that
# launch their own activities, like WhatsApp or TikTok) stays inside its window.
pm grant "$PKG" android.permission.ADD_TRUSTED_DISPLAY 2>/dev/null

# Start the monitor service
am start-foreground-service -n "$PKG/.GameMonitorService" 2>/dev/null
