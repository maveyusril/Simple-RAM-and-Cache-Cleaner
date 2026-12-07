#!/system/bin/sh
# GameSpace installer (Magisk / KernelSU)

APK="$MODPATH/system/priv-app/GameSpace/GameSpace.apk"

ui_print "- GameSpace by MaveYusril"
ui_print ""
ui_print "=================================================="
ui_print "  NOTICE & DISCLAIMER (DWYOR - DO WITH YOUR OWN RISK)"
ui_print "=================================================="
ui_print " This module only modifies the Android system and"
ui_print " does not alter any game files whatsoever."
ui_print ""
ui_print " However, using GameSpace in online games carries"
ui_print " a ban risk, as it may be detected as a"
ui_print " third-party application. Proceed at your own risk."
ui_print ""
ui_print " Recommendations:"
ui_print " - Disable Crosshair and Display Filter features in"
ui_print "   competitive online games (no guarantee)."
ui_print " - Use the HMA OSS Zygisk module to hide GameSpace"
ui_print "   for better safety (risk remains low, not zero)."
ui_print " - Test on a dummy account for 3-7 days before"
ui_print "   using your main account. Based on my experience,"
ui_print "   hiding GameSpace via HMA OSS helps keep your"
ui_print "   account safe, though no guarantee is provided."
ui_print "=================================================="
ui_print ""

if [ ! -f "$APK" ]; then
  abort "! GameSpace.apk missing in zip. Build the APK first (see README)."
fi

if [ "$API" -lt 26 ]; then
  abort "! Android 8.0+ (API 26) required. Your API: $API"
fi

ui_print "- Installing GameSpace (android.gamespace) as a system priv-app"

set_perm_recursive "$MODPATH/system/priv-app/GameSpace" 0 0 0755 0644
set_perm "$MODPATH/system/etc/permissions/privapp-permissions-gamespace.xml" 0 0 0644
set_perm "$MODPATH/system/etc/permissions/gamespace-freeform.xml" 0 0 0644
set_perm "$MODPATH/service.sh" 0 0 0755
set_perm "$MODPATH/action.sh" 0 0 0755

ui_print "- Done. Reboot, then open GameSpace (or press Action in the module list)."
ui_print "- The package name changed, so pick your games again after the first start."
