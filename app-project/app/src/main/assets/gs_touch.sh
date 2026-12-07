#!/system/bin/sh
# GameSpace touch sampling rate engine (runs as root, POSIX sh / mksh compatible).
#
#   gs_touch.sh caps                   what this device supports (profile, node, presets)
#   gs_touch.sh apply <preset>         preset: default | 120 | 240 | 360 | 480 | max
#   gs_touch.sh restore                put the touch controller back to what the ROM had
#   gs_touch.sh verify                 re-apply the active preset if the driver changed it
#   gs_touch.sh discover               list touch nodes of this device (for bug reports / new profiles)
#
# There is NO universal kernel interface for the touch report rate: every touch driver (Xiaomi,
# OPlus, Samsung, Goodix, FocalTech, ...) has its own. So this script works with *profiles*. A profile
# says which node controls the rate and which value each preset writes. The first profile whose node
# exists on the device wins; a device that matches none is reported as unsupported and nothing is
# ever written. Presets a profile does not define are not offered.
#
# Profile format, one per line:   name|node|preset=value,preset=value,...|pre-command (optional)
#   presets: 120 240 360 480 max   ("max" = the highest rate the controller offers)
# Built-in profiles are below. Add or override your own in $DIR/touch_profiles.conf (same format,
# lines starting with # are comments). Your profiles are tried first. A node that cannot be read needs
# a default=<value> entry so the original can be restored. Example for a driver that
# takes an index (this is the mapping reported for one Goodix phone, check yours before using it):
#   mydevice|/proc/touchscreen/tp_report_rate|120=0,240=1,480=3,max=4|echo 0 > /proc/touchscreen/play_game
#
# The original value is saved once per boot before the first change and `restore` writes it back.
# Every write is read back; a driver that ignores it is reported, never silently trusted.

NODEPREFIX="${GS_PREFIX:-}"
DIR="${GS_DIR:-/data/adb/gamespace}"
BOOTID="${GS_BOOTID:-/proc/sys/kernel/random/boot_id}"
CONF="$DIR/touch_profiles.conf"
SNAP="$DIR/touch.snap"
STATE="$DIR/touch.state"
LOG="$DIR/touch.log"

# Built-in profiles. Both are "high touch polling rate" switches: the same two nodes LineageOS's
# touch HAL drives on these platforms. They have two states, so only default and max exist.
BUILTIN='oplus_game_switch|/proc/touchpanel/game_switch_enable|max=1|
xiaomi_bump_sample_rate|/sys/devices/virtual/touch/touch_dev/bump_sample_rate|max=1|'

log() {
  [ -d "$DIR" ] || return 0
  if [ -f "$LOG" ] && [ "$(wc -c < "$LOG" 2>/dev/null)" -gt 32768 ] 2>/dev/null; then : > "$LOG"; fi
  echo "$(date '+%m-%d %H:%M:%S') $*" >> "$LOG" 2>/dev/null
}

boot_id() { [ -r "$BOOTID" ] && cat "$BOOTID" 2>/dev/null; }

# last word of the first line of a node: "1", "game_switch_enable = 1" and "rate: 0x03" all give the value
token() {
  [ -r "$1" ] || return 1
  head -n 1 "$1" 2>/dev/null | tr '=:' '  ' | tr -s ' \t' '\n\n' | grep -v '^$' | tail -n 1 | tr -cd '0-9a-zA-Z'
}

wr() {
  [ -e "$1" ] || return 1
  [ -w "$1" ] || chmod 644 "$1" 2>/dev/null
  echo "$2" > "$1" 2>/dev/null
}

# value of preset $2 in a "preset=value,preset=value" list
map_get() {
  for kv in $(echo "$1" | tr ',' ' '); do
    case "$kv" in
      "$2="*) echo "${kv#*=}"; return 0 ;;
    esac
  done
  return 1
}

# ---------------------------------------------------------------- profiles

# Sets P_NAME P_NODE P_MAP P_PRE from the first profile whose node exists. 1 = none.
find_profile() {
  tmp="$DIR/.touch.$$"
  mkdir -p "$DIR" 2>/dev/null
  { [ -f "$CONF" ] && cat "$CONF"; echo "$BUILTIN"; } > "$tmp" 2>/dev/null
  P_NAME=""
  while IFS='|' read -r n node map pre; do
    case "$n" in ''|'#'*) continue ;; esac
    [ -n "$node" ] && [ -n "$map" ] || continue
    node="$NODEPREFIX$node"
    [ -e "$node" ] || continue
    P_NAME="$n"; P_NODE="$node"; P_MAP="$map"; P_PRE="$pre"
    break
  done < "$tmp"
  rm -f "$tmp"
  [ -n "$P_NAME" ]
}

# presets of the matched profile, in a fixed order
presets() {
  out="default"
  for p in 120 240 360 480 max; do
    map_get "$P_MAP" "$p" > /dev/null && out="$out,$p"
  done
  echo "$out"
}

# ---------------------------------------------------------------- snapshot / state

# Without a way back nothing is changed: the value to restore is what the node reads now, or the
# profile's own `default=` value for a node that cannot be read.
snapshot_once() {
  if [ -f "$SNAP" ] && [ "$(head -n 1 "$SNAP")" = "boot=$(boot_id)" ]; then return 0; fi
  orig=$(token "$P_NODE")
  [ -n "$orig" ] || orig=$(map_get "$P_MAP" default)
  [ -n "$orig" ] || return 1
  {
    echo "boot=$(boot_id)"
    echo "$P_NODE|$orig"
  } > "$SNAP" 2>/dev/null
}

do_restore() {
  [ -f "$SNAP" ] || { rm -f "$STATE"; return 0; }
  if [ "$(head -n 1 "$SNAP")" != "boot=$(boot_id)" ]; then
    rm -f "$SNAP" "$STATE" # the controller was reset by the reboot
    return 0
  fi
  while IFS='|' read -r node orig; do
    case "$node" in boot=*|'') continue ;; esac
    [ -n "$orig" ] && wr "$node" "$orig"
    log "restored $node -> $orig"
  done < "$SNAP"
  rm -f "$SNAP" "$STATE"
}

# ---------------------------------------------------------------- apply

# write the value of a preset and read it back; prints OK:<preset>:verified|unverified or ERR:...
write_preset() { # $1 preset
  val=$(map_get "$P_MAP" "$1") || { echo "ERR:preset"; return 1; }
  [ -n "$P_PRE" ] && sh -c "$P_PRE" > /dev/null 2>&1
  if ! wr "$P_NODE" "$val"; then
    log "write $val -> $P_NODE failed"
    echo "ERR:write"
    return 1
  fi
  sleep 0.15
  cur=$(token "$P_NODE")
  if [ -z "$cur" ]; then
    echo "OK:$1:unverified"
  elif [ "$cur" = "$val" ]; then
    echo "OK:$1:verified"
  else
    log "$P_NODE took $val but reads $cur (driver ignored it)"
    echo "ERR:rejected"
    return 1
  fi
}

apply_preset() {
  preset="$1"
  case "$preset" in
    default) do_restore; echo "OK:default:restored"; return 0 ;;
    120|240|360|480|max) ;;
    *) echo "ERR:preset"; return 1 ;;
  esac
  find_profile || { echo "ERR:unsupported"; return 1; }
  map_get "$P_MAP" "$preset" > /dev/null || { echo "ERR:preset"; return 1; }
  snapshot_once || { log "no way to restore $P_NODE, nothing changed"; echo "ERR:norestore"; return 1; }
  res=$(write_preset "$preset")
  case "$res" in
    OK:*)
      { echo "preset=$preset"; echo "node=$P_NODE"; echo "value=$(map_get "$P_MAP" "$preset")"; } > "$STATE" 2>/dev/null
      log "applied $preset via $P_NAME ($res)"
      ;;
    *) log "apply $preset via $P_NAME failed: $res" ;;
  esac
  echo "$res"
  case "$res" in OK:*) return 0 ;; esac
  return 1
}

# The driver may reset the rate when the screen goes off or a game launcher takes over: write it again.
verify_preset() {
  [ -f "$STATE" ] || { echo "IDLE"; return 0; }
  preset=$(grep '^preset=' "$STATE" | head -n 1 | sed 's/^preset=//')
  node=$(grep '^node=' "$STATE" | head -n 1 | sed 's/^node=//')
  want=$(grep '^value=' "$STATE" | head -n 1 | sed 's/^value=//')
  cur=$(token "$node")
  if [ -n "$cur" ] && [ "$cur" != "$want" ]; then
    log "drift: $node reads $cur, wanted $want ($preset), re-applying"
    apply_preset "$preset"
  else
    echo "OK:$preset:steady"
  fi
}

caps() {
  if find_profile; then
    echo "profile=$P_NAME"
    echo "node=$P_NODE"
    echo "presets=$(presets)"
    if [ -r "$P_NODE" ]; then echo "readback=yes"; else echo "readback=no"; fi
    [ -f "$STATE" ] && echo "active=$(grep '^preset=' "$STATE" | head -n 1 | sed 's/^preset=//')"
  else
    echo "profile=none"
  fi
}

# Everything that looks like a touch rate control. Read-only; used by the diagnostics file.
discover() {
  echo "-- touch directories"
  for d in /proc/touchpanel /proc/touchscreen /proc/touch /sys/class/touch/touch_dev /sys/devices/virtual/touch/touch_dev /sys/class/sec/tsp /sys/class/input; do
    [ -d "$d" ] || continue
    case "$d" in
      /sys/class/input) continue ;;
    esac
    echo "$d: $(ls "$d" 2>/dev/null | tr '\n' ' ' | cut -c1-400)"
  done
  echo "-- nodes named like a rate / game switch"
  timeout 8 find /proc/touchpanel /proc/touchscreen /sys/class/touch /sys/devices/virtual/touch /sys/class/sec /sys/devices/platform -maxdepth 5 \
    \( -iname '*report_rate*' -o -iname '*sample_rate*' -o -iname '*sampling*' -o -iname '*polling*' -o -iname '*game_switch*' -o -iname '*game_mode*' -o -iname '*bump*' -o -iname '*touch_rate*' \) 2>/dev/null |
    head -n 40 | while read -r f; do
      [ -f "$f" ] && echo "$f = $(head -c 60 "$f" 2>/dev/null | head -n 1)"
    done
  echo "-- /dev"
  ls -l /dev/xiaomi-touch 2>/dev/null
  echo "-- matched profile"
  caps
}

case "$1" in
  apply) apply_preset "$2" ;;
  restore) apply_preset default ;;
  verify) verify_preset ;;
  caps) caps ;;
  discover) discover ;;
  *) echo "usage: gs_touch.sh caps | apply <default|120|240|360|480|max> | restore | verify | discover"; exit 2 ;;
esac
