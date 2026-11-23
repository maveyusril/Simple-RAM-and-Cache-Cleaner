#!/system/bin/sh
# Simple Ram and Cache Cleaner - cleaning engine
# Author: MaveYusril
#
# Usage:
#   ramclean.sh kill    kill background processes of every non-whitelisted app
#   ramclean.sh force   kill + force stop every non-whitelisted app
#   ramclean.sh cache   clear the cache of every app (whitelist is ignored)

MODE="$1"
case "$0" in
  */*) MODDIR=${0%/*} ;;
  *) MODDIR=. ;;
esac
DATA="${SRC_DATA:-/data/adb/simple_ram_cleaner}"
APPDATA="${SRC_APPDATA:-/data}"
EXT="${SRC_EXT:-/storage/emulated/0}"
WL="$DATA/whitelist.txt"
CFG="$DATA/config.prop"
TMP="$DATA/.run.$$"

case "$MODE" in
  kill) LABEL="Kill apps" ;;
  force) LABEL="Kill & force stop" ;;
  cache) LABEL="Clear apps cache" ;;
  *) echo "Usage: $0 kill|force|cache"; exit 1 ;;
esac

mkdir -p "$DATA"
if [ ! -f "$WL" ]; then
  if [ -f "$MODDIR/default_whitelist.txt" ]; then cp "$MODDIR/default_whitelist.txt" "$WL"; else : > "$WL"; fi
fi
[ -f "$CFG" ] || : > "$CFG"
trap 'rm -f "$TMP".*' EXIT

cfg_on() { grep -qx "$1=1" "$CFG" 2>/dev/null; }

# prints "<MemTotal kB> <MemAvailable kB>"
mem_kb() {
  local t=0 a=0 k v u
  while read -r k v u; do
    case "$k" in
      MemTotal:) t=$v ;;
      MemAvailable:) a=$v ;;
    esac
  done < /proc/meminfo
  echo "$t $a"
}

# prints "<data total kB> <data free kB>"
storage_kb() {
  set -- $(df -k "$APPDATA" 2>/dev/null | tail -n 1)
  echo "${2:-0} ${4:-0}"
}

if command -v cmd >/dev/null 2>&1; then AM="cmd activity"; else AM="am"; fi

# ---------- automatic protection ----------
top_pkg() {
  local l
  l=$(dumpsys activity activities 2>/dev/null | grep -m1 -E 'topResumedActivity|mResumedActivity')
  [ -n "$l" ] || l=$(dumpsys window 2>/dev/null | grep -m1 'mCurrentFocus')
  echo "$l" | sed -n 's/.* u[0-9]* \([A-Za-z0-9_.]*\)\/.*/\1/p'
}

auto_protect() {
  top_pkg
  cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME 2>/dev/null | tail -n 1 | cut -d/ -f1
  settings get secure default_input_method 2>/dev/null | cut -d/ -f1
  settings get secure enabled_accessibility_services 2>/dev/null | tr ':' '\n' | cut -d/ -f1
  settings get secure enabled_notification_listeners 2>/dev/null | tr ':' '\n' | cut -d/ -f1
  printf '%s\n' android me.weishu.kernelsu com.topjohnwu.magisk io.github.huskydg.magisk \
    io.github.vvb2060.magisk com.rifsxd.ksunext com.sukisu.ultra
}

# core components that must never be touched when system apps are included
is_critical() {
  case "$1" in
    android|android.*|\
    com.android.systemui*|com.android.phone|com.android.settings*|com.android.providers.*|\
    com.android.server.*|com.android.bluetooth*|com.android.nfc|com.android.shell|\
    com.android.inputmethod.*|com.android.launcher*|com.android.packageinstaller|\
    com.android.permissioncontroller|com.android.networkstack*|com.android.cellbroadcast*|\
    com.android.location.*|com.android.mms.service|com.android.stk|com.android.emergency|\
    com.android.keychain|com.android.certinstaller|com.android.documentsui|\
    com.android.externalstorage|com.android.wallpaper*|com.android.webview|\
    com.android.deskclock|com.android.calendar|\
    com.google.android.gms*|com.google.android.gsf*|com.google.android.webview*|\
    com.google.android.trichromelibrary*|com.google.android.permissioncontroller|\
    com.google.android.packageinstaller|com.google.android.ext.*|\
    com.google.android.networkstack*|com.google.android.cellbroadcast*|\
    com.google.android.providers.*|com.google.android.deskclock|\
    com.google.android.apps.nexuslauncher|com.google.android.dialer|\
    com.google.android.apps.messaging|com.google.android.contacts|\
    com.google.android.setupwizard|com.google.android.modulemetadata|\
    com.google.android.documentsui|com.google.android.captiveportallogin)
      return 0 ;;
  esac
  return 1
}

# deletes the cache folders of one package; returns 0 if something was removed
clear_cache() {
  local p="$1" d had=1
  for d in "$APPDATA/data/$p/cache" "$APPDATA/data/$p/code_cache" \
           "$APPDATA/user_de/0/$p/cache" "$APPDATA/user_de/0/$p/code_cache" \
           "$EXT/Android/data/$p/cache"; do
    if [ -n "$(ls -A "$d" 2>/dev/null)" ]; then
      had=0
      rm -rf "$d"/* "$d"/.[!.]* 2>/dev/null
    fi
  done
  return $had
}

# ---------- build lists ----------
# protected = user whitelist + auto protected (never empty, "android" is always there)
{ cat "$WL"; auto_protect; } \
  | sed 's/#.*//; s/[[:space:]]//g; /^$/d; /^null$/d' | sort -u > "$TMP.protect"

list_candidates() {
  if [ "$MODE" = "cache" ]; then
    pm list packages 2>/dev/null | sed 's/^package://'
    return
  fi
  pm list packages -3 2>/dev/null | sed 's/^package://'
  if cfg_on INCLUDE_SYSTEM; then
    pm list packages -f -s 2>/dev/null | grep '^package:/data/app/' | sed 's/.*=//' | while read -r p; do
      is_critical "$p" || echo "$p"
    done
  fi
}
list_candidates | sed 's/[[:space:]]//g; /^$/d' | sort -u > "$TMP.all"

if [ "$MODE" = "cache" ]; then
  # clearing cache is safe for every app, so the whitelist is ignored here
  cp "$TMP.all" "$TMP.target"
  PROT=0
else
  grep -vxFf "$TMP.protect" "$TMP.all" > "$TMP.target"
  PROT=$(grep -cxFf "$TMP.protect" "$TMP.all")
fi
TOTAL=$(( $(wc -l < "$TMP.target") ))

if [ "$MODE" = "cache" ]; then set -- $(storage_kb); else set -- $(mem_kb); fi
TOTAL_KB=$1
BEFORE_KB=$2

echo "Mode: $LABEL"
echo "Protected apps: $PROT"
echo "Targets: $TOTAL"

# ---------- clean ----------
DONE=0
while read -r pkg; do
  [ -n "$pkg" ] || continue
  case "$MODE" in
    force)
      $AM force-stop "$pkg" </dev/null >/dev/null 2>&1
      DONE=$((DONE + 1)); echo "  - $pkg" ;;
    kill)
      $AM kill "$pkg" </dev/null >/dev/null 2>&1
      DONE=$((DONE + 1)); echo "  - $pkg" ;;
    cache)
      if clear_cache "$pkg"; then
        DONE=$((DONE + 1)); echo "  - $pkg"
      fi ;;
  esac
done < "$TMP.target"

if [ "$MODE" != "cache" ] && cfg_on DROP_CACHES; then
  sync
  if echo 3 > /proc/sys/vm/drop_caches 2>/dev/null; then
    echo "Caches dropped"
  fi
fi

if [ "$MODE" = "cache" ]; then
  sync
  sleep 1
  set -- $(storage_kb)
  AFTER_KB=$2
  echo "Cache cleared for $DONE apps"
  echo "Free storage: $((BEFORE_KB / 1024)) MB -> $((AFTER_KB / 1024)) MB"
  echo "@@RESULT cache=1 killed=$DONE protected=$PROT total_kb=$TOTAL_KB before_kb=$BEFORE_KB after_kb=$AFTER_KB"
else
  sleep 1
  set -- $(mem_kb)
  AFTER_KB=$2
  echo "Cleaned $DONE apps"
  echo "Available RAM: $((BEFORE_KB / 1024)) MB -> $((AFTER_KB / 1024)) MB"
  echo "@@RESULT cache=0 killed=$DONE protected=$PROT total_kb=$TOTAL_KB before_kb=$BEFORE_KB after_kb=$AFTER_KB"
fi
exit 0
