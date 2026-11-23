#!/system/bin/sh
# Simple Ram and Cache Cleaner - render engine switcher
# Author: MaveYusril
#
# Usage:
#   render.sh get           print the render engine currently configured
#   render.sh set <id>      apply + remember a render engine (needs a reboot to fully apply)
#   render.sh boot [id]     apply the remembered engine early at boot (no settings, no saving)
#
# ids: default vulkan opengl skiavk skiagl angle

case "$0" in
  */*) MODDIR=${0%/*} ;;
  *) MODDIR=. ;;
esac
DATA="${SRC_DATA:-/data/adb/simple_ram_cleaner}"
CFG="$DATA/config.prop"
ACTION="$1"
ID="$2"

# id -> "<debug.hwui.renderer> <debug.renderengine.backend> <angle for all apps>"   ("-" = unset)
spec() {
  case "$1" in
    default)          echo "- - 0" ;;
    vulkan)           echo "skiavk - 0" ;;
    opengl|gles)      echo "opengl gles 0" ;;
    skiavk)           echo "skiavk skiavk 0" ;;
    skiagl)           echo "skiagl skiagl 0" ;;
    angle)            echo "skiagl skiaglthreaded 1" ;;
    # ids from v1.2.x: only kept so an already saved setting still applies at boot
    gles_threaded)    echo "opengl threaded 0" ;;
    skiavk_threaded)  echo "skiavk skiavkthreaded 0" ;;
    skiagl_threaded)  echo "skiagl skiaglthreaded 0" ;;
    *) return 1 ;;
  esac
}

put_prop() { # name value   (value "-" removes the property)
  if [ "$2" = "-" ]; then
    if command -v resetprop >/dev/null 2>&1; then
      resetprop -d "$1" >/dev/null 2>&1 || resetprop --delete "$1" >/dev/null 2>&1
    else
      setprop "$1" "" 2>/dev/null
    fi
  else
    setprop "$1" "$2" 2>/dev/null || { command -v resetprop >/dev/null 2>&1 && resetprop "$1" "$2"; }
  fi
}

cur_prop() { local v; v=$(getprop "$1" 2>/dev/null); echo "${v:--}"; }

apply_spec() { # id
  local sp
  sp=$(spec "$1") || return 1
  set -- $sp
  put_prop debug.hwui.renderer "$1"
  put_prop debug.renderengine.backend "$2"
  ANGLE=$3
}

get_state() {
  local hw be an id m pipe
  hw=$(cur_prop debug.hwui.renderer)
  be=$(cur_prop debug.renderengine.backend)
  an=$(settings get global angle_gl_driver_all_angle 2>/dev/null)
  [ "$an" = "1" ] || an=0
  id=custom
  for m in default vulkan opengl skiavk skiagl angle; do
    if [ "$(spec $m)" = "$hw $be $an" ]; then id=$m; break; fi
  done
  pipe=$(dumpsys gfxinfo com.android.systemui 2>/dev/null | grep -m1 '^Pipeline=' | cut -d= -f2)
  echo "id=$id"
  echo "hwui=$hw"
  echo "backend=$be"
  echo "angle=$an"
  echo "pipeline=$pipe"
}

case "$ACTION" in
  get)
    get_state ;;
  boot)
    [ -n "$ID" ] || ID=$(grep '^RENDER=' "$CFG" 2>/dev/null | tail -n 1 | cut -d= -f2)
    apply_spec "$ID" ;;
  set)
    apply_spec "$ID" || { echo "ERR unknown id: $ID"; exit 1; }
    if [ "$ANGLE" = "1" ]; then
      settings put global angle_gl_driver_all_angle 1 >/dev/null 2>&1
    else
      settings delete global angle_gl_driver_all_angle >/dev/null 2>&1
    fi
    mkdir -p "$DATA"
    { grep -v '^RENDER=' "$CFG" 2>/dev/null; echo "RENDER=$ID"; } > "$CFG.tmp" && mv "$CFG.tmp" "$CFG"
    rm -f "$DATA/.render_boot"
    echo "OK" ;;
  *)
    echo "Usage: $0 get | set <id> | boot [id]"; exit 1 ;;
esac
exit 0
