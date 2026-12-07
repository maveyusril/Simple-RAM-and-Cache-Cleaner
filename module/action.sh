#!/system/bin/sh
# Action button (Magisk / KernelSU module list): open the GameSpace app.

PKG=android.gamespace

if ! pm path "$PKG" >/dev/null 2>&1; then
  echo "GameSpace is not installed yet."
  echo "Reboot your phone once after flashing the module."
  exit 1
fi

echo "Opening GameSpace..."
am start --user 0 -n "$PKG/.MainActivity" >/dev/null 2>&1 \
  || monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1 \
  || echo "Could not open GameSpace. Open it from your app drawer."
