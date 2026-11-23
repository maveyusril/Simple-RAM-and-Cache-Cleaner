#!/system/bin/sh
# Simple Ram and Cache Cleaner - installer
# Author: MaveYusril

SKIPUNZIP=0

ui_print "*********************************"
ui_print "  Simple Ram and Cache Cleaner"
ui_print "  by MaveYusril"
ui_print "*********************************"

DATA=/data/adb/simple_ram_cleaner
WL="$DATA/whitelist.txt"
mkdir -p "$DATA"

# Keep whitelist/config across updates
[ -f "$WL" ] || echo "# Simple Ram and Cache Cleaner whitelist (one package per line)" > "$WL"
if [ ! -f "$DATA/config.prop" ]; then
  printf 'DROP_CACHES=0\nINCLUDE_SYSTEM=0\nLANG=en\n' > "$DATA/config.prop"
fi

# Add the default whitelist apps once (later removals by the user are kept)
MARK="$DATA/.defaults_v1.1"
if [ ! -f "$MARK" ] && [ -f "$MODPATH/default_whitelist.txt" ]; then
  while read -r p; do
    case "$p" in ''|'#'*) continue ;; esac
    grep -qxF "$p" "$WL" || echo "$p" >> "$WL"
  done < "$MODPATH/default_whitelist.txt"
  touch "$MARK"
  ui_print "- Default whitelist added"
fi

set_perm_recursive "$MODPATH" 0 0 0755 0644
set_perm "$MODPATH/ramclean.sh" 0 0 0755
set_perm "$MODPATH/action.sh" 0 0 0755
set_perm "$MODPATH/uninstall.sh" 0 0 0755
set_perm "$MODPATH/render.sh" 0 0 0755
set_perm "$MODPATH/post-fs-data.sh" 0 0 0755
set_perm "$MODPATH/service.sh" 0 0 0755

ui_print "- Open the WebUI from your root manager"
ui_print "- Action button = quick 'Kill apps'"
