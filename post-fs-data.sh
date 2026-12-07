#!/system/bin/sh
# Simple Ram and Cache Cleaner - apply the saved render engine early at boot
# Safety net: if the previous boot with this setting never finished, go back to Default.
# Author: MaveYusril

MODDIR=${0%/*}
DATA="${SRC_DATA:-/data/adb/simple_ram_cleaner}"
CFG="$DATA/config.prop"
FLAG="$DATA/.render_boot"

R=$(grep '^RENDER=' "$CFG" 2>/dev/null | tail -n 1 | cut -d= -f2)
if [ -z "$R" ] || [ "$R" = "default" ]; then
  rm -f "$FLAG"
  exit 0
fi

if [ -f "$FLAG" ]; then
  sed -i 's/^RENDER=.*/RENDER=default/' "$CFG"
  rm -f "$FLAG"
  exit 0
fi

touch "$FLAG"
sh "$MODDIR/render.sh" boot "$R"
exit 0
