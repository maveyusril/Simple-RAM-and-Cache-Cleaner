#!/system/bin/sh
# GameSpace performance engine (runs as root, POSIX sh / mksh compatible).
#
#   gs_perf.sh apply <eco|balance|perf>   apply a performance mode
#   gs_perf.sh restore                    put every value back to what the ROM had
#   gs_perf.sh verify                     re-apply the active mode if the ROM changed values behind our back
#   gs_perf.sh caps                       print what this device supports
#
# Universal by design: nothing is hard-coded per chipset. CPU clusters are found under
# cpufreq/policy*, GPUs under devfreq (Adreno / kgsl, Mali, MediaTek, Exynos, Tensor, ...).
# A node that does not exist or cannot be written is skipped, so nothing can break a boot.
# Limits are percentages of the hardware range, never fixed frequencies.
#
# Every original value is saved once per boot in $DIR/perf.snap before the first change, and
# `restore` writes it back. A snapshot from an older boot is discarded (the kernel already reset).
#
# Tune without rebuilding: create $DIR/perf.conf with any of these (shell syntax, one per line):
#   ECO_BIG_PCT=60      ECO_LITTLE_PCT=80    ECO_GPU_PCT=65
#   BAL_GOV=            (force a governor for Balance, empty = automatic)
#   PERF_GOV=performance  PERF_MIN_PCT=70    PERF_GPU_MIN_PCT=50
#   LITTLE_BELOW_PCT=70 (a cluster whose max is below this % of the fastest one counts as "little")

CPUF="${GS_CPUFREQ:-/sys/devices/system/cpu/cpufreq}"
CPUS="${GS_CPUS:-/sys/devices/system/cpu}"
DEVF="${GS_DEVFREQ:-/sys/class/devfreq}"
KGSL="${GS_KGSL:-/sys/class/kgsl/kgsl-3d0/devfreq}"
DIR="${GS_DIR:-/data/adb/gamespace}"
BOOTID="${GS_BOOTID:-/proc/sys/kernel/random/boot_id}"

SNAP="$DIR/perf.snap"
STATE="$DIR/perf.state"
CONF="$DIR/perf.conf"
LOG="$DIR/perf.log"

ECO_BIG_PCT=60
ECO_LITTLE_PCT=80
ECO_GPU_PCT=65
BAL_GOV=""
PERF_GOV="performance"
PERF_MIN_PCT=70
PERF_GPU_MIN_PCT=50
LITTLE_BELOW_PCT=70

log() {
  [ -d "$DIR" ] || return 0
  if [ -f "$LOG" ] && [ "$(wc -c < "$LOG" 2>/dev/null)" -gt 65536 ] 2>/dev/null; then : > "$LOG"; fi
  echo "$(date '+%m-%d %H:%M:%S') $*" >> "$LOG" 2>/dev/null
}

# value of a node (empty when missing / unreadable)
rd() { [ -r "$1" ] && cat "$1" 2>/dev/null; }

# write a node, unlocking it first when a vendor left it read-only
wr() {
  [ -e "$1" ] || return 1
  [ -w "$1" ] || chmod 644 "$1" 2>/dev/null
  echo "$2" > "$1" 2>/dev/null
}

is_num() {
  case "$1" in
    ''|*[!0-9]*) return 1 ;;
  esac
  return 0
}

# --------------------------------------------------------------- discovery

# cpufreq directories, one per cluster (policy*), or one per core on old kernels
cpu_dirs() {
  found=0
  for d in "$CPUF"/policy*; do
    [ -f "$d/scaling_max_freq" ] || continue
    echo "$d"
    found=1
  done
  [ "$found" = 1 ] && return 0
  for d in "$CPUS"/cpu[0-9]*/cpufreq; do
    [ -f "$d/scaling_max_freq" ] && echo "$d"
  done
}

# GPU devfreq directories (kgsl once, then every devfreq node that looks like a GPU)
gpu_dirs() {
  kg=0
  if [ -f "$KGSL/max_freq" ] && [ -f "$KGSL/available_frequencies" ]; then
    echo "$KGSL"
    kg=1
  fi
  for d in "$DEVF"/*; do
    [ -f "$d/max_freq" ] || continue
    n="${d##*/}"
    case "$n" in
      *kgsl*) [ "$kg" = 1 ] && continue ;;
    esac
    case "$n" in
      *gpu*|*mali*|*kgsl*|*g3d*|*bifrost*|*valhall*|*adreno*|*img*|*sgx*|*pvr*) echo "$d" ;;
    esac
  done
}

# smallest / largest number in a whitespace separated list
list_min() {
  m=""
  for v in $1; do
    is_num "$v" || continue
    if [ -z "$m" ] || [ "$v" -lt "$m" ]; then m="$v"; fi
  done
  echo "$m"
}
list_max() {
  m=""
  for v in $1; do
    is_num "$v" || continue
    if [ -z "$m" ] || [ "$v" -gt "$m" ]; then m="$v"; fi
  done
  echo "$m"
}

# percentage of a value without overflowing 32-bit shells: (v / 100) * pct
pct() { echo $(( $1 / 100 * $2 )); }

# --------------------------------------------------------------- snapshot

boot_id() { rd "$BOOTID"; }

# Save the original values once per boot (and drop a snapshot made by an older boot).
snapshot_once() {
  mkdir -p "$DIR" 2>/dev/null
  if [ -f "$SNAP" ] && [ "$(head -n 1 "$SNAP")" = "boot=$(boot_id)" ]; then return 0; fi
  {
    echo "boot=$(boot_id)"
    for d in $(cpu_dirs); do
      hmin=$(rd "$d/cpuinfo_min_freq")
      is_num "$hmin" || hmin=$(rd "$d/scaling_min_freq")
      echo "CPU|$d|$hmin|$(rd "$d/scaling_min_freq")|$(rd "$d/scaling_max_freq")|$(rd "$d/scaling_governor")"
    done
    for d in $(gpu_dirs); do
      hmin=$(list_min "$(rd "$d/available_frequencies")")
      echo "GPU|$d|$hmin|$(rd "$d/min_freq")|$(rd "$d/max_freq")"
    done
  } > "$SNAP" 2>/dev/null
}

# set a min/max pair in an order every kernel accepts: floor, new max, new min
set_range() { # $1 min node, $2 max node, $3 hardware min, $4 new min, $5 new max
  is_num "$3" && wr "$1" "$3"
  wr "$2" "$5"
  wr "$1" "$4"
}

restore_all() {
  [ -f "$SNAP" ] || { rm -f "$STATE"; return 0; }
  if [ "$(head -n 1 "$SNAP")" != "boot=$(boot_id)" ]; then
    # the kernel already went back to its own values when the device rebooted
    rm -f "$SNAP" "$STATE"
    return 0
  fi
  n=0
  while IFS='|' read -r kind d hmin omin omax gov; do
    case "$kind" in
      CPU)
        is_num "$omin" && is_num "$omax" && set_range "$d/scaling_min_freq" "$d/scaling_max_freq" "$hmin" "$omin" "$omax"
        [ -n "$gov" ] && wr "$d/scaling_governor" "$gov"
        n=$((n + 1))
        ;;
      GPU)
        is_num "$omin" && is_num "$omax" && set_range "$d/min_freq" "$d/max_freq" "$hmin" "$omin" "$omax"
        n=$((n + 1))
        ;;
    esac
  done < "$SNAP"
  rm -f "$SNAP" "$STATE"
  log "restored $n nodes"
}

# ------------------------------------------------------------------ modes

has_word() { # $1 word, $2 list
  case " $2 " in
    *" $1 "*) return 0 ;;
  esac
  return 1
}

# first governor of the preference list that this cluster offers
pick_gov() { # $1 available governors, rest = preference list
  av="$1"
  shift
  for g in "$@"; do
    if has_word "$g" "$av"; then echo "$g"; return 0; fi
  done
  return 1
}

# keep what apply writes, so `verify` can notice when the ROM changes it
note() { echo "$1|$2|$3" >> "$STATE.new"; } # node | expected | rule (eq, cap, floor)

apply_mode() {
  mode="$1"
  case "$mode" in
    eco|balance|perf) ;;
    *) echo "ERR:mode"; return 1 ;;
  esac
  [ -f "$CONF" ] && . "$CONF"
  snapshot_once
  : > "$STATE.new"

  # fastest cluster, so "little" clusters can be told apart without knowing the chip
  gmax=0
  for d in $(cpu_dirs); do
    h=$(rd "$d/cpuinfo_max_freq")
    is_num "$h" || h=$(rd "$d/scaling_max_freq")
    is_num "$h" && [ "$h" -gt "$gmax" ] && gmax="$h"
  done

  cpu_n=0
  for d in $(cpu_dirs); do
    hmax=$(rd "$d/cpuinfo_max_freq")
    is_num "$hmax" || hmax=$(rd "$d/scaling_max_freq")
    hmin=$(rd "$d/cpuinfo_min_freq")
    is_num "$hmin" || hmin=$(rd "$d/scaling_min_freq")
    is_num "$hmax" && is_num "$hmin" || continue
    avail=$(rd "$d/scaling_available_governors")
    curgov=$(rd "$d/scaling_governor")

    little=0
    if [ "$gmax" -gt 0 ] && [ "$hmax" -lt "$(pct "$gmax" "$LITTLE_BELOW_PCT")" ]; then little=1; fi

    newgov=""
    newmin="$hmin"
    newmax="$hmax"
    case "$mode" in
      eco)
        if [ "$little" = 1 ]; then newmax=$(pct "$hmax" "$ECO_LITTLE_PCT"); else newmax=$(pct "$hmax" "$ECO_BIG_PCT"); fi
        ;;
      balance)
        if [ -n "$BAL_GOV" ]; then
          has_word "$BAL_GOV" "$avail" && newgov="$BAL_GOV"
        else
          # leave a good dynamic governor alone, only undo a pinned one (performance / powersave)
          case "$curgov" in
            performance|powersave|userspace|"")
              newgov=$(pick_gov "$avail" walt schedutil sched_pixel interactive ondemand conservative)
              ;;
          esac
        fi
        ;;
      perf)
        if [ -n "$PERF_GOV" ] && has_word "$PERF_GOV" "$avail"; then
          newgov="$PERF_GOV"
        else
          newmin=$(pct "$hmax" "$PERF_MIN_PCT")
        fi
        ;;
    esac
    [ "$newmax" -lt "$hmin" ] && newmax="$hmin"
    [ "$newmin" -gt "$newmax" ] && newmin="$newmax"

    [ -n "$newgov" ] && [ "$newgov" != "$curgov" ] && wr "$d/scaling_governor" "$newgov"
    set_range "$d/scaling_min_freq" "$d/scaling_max_freq" "$hmin" "$newmin" "$newmax"
    [ -n "$newgov" ] && note "$d/scaling_governor" "$newgov" eq
    [ "$mode" = eco ] && note "$d/scaling_max_freq" "$newmax" cap
    [ "$mode" = perf ] && [ "$newmin" -gt "$hmin" ] && note "$d/scaling_min_freq" "$newmin" floor
    cpu_n=$((cpu_n + 1))
  done

  gpu_n=0
  for d in $(gpu_dirs); do
    fl=$(rd "$d/available_frequencies")
    ghmin=$(list_min "$fl")
    ghmax=$(list_max "$fl")
    is_num "$ghmin" && is_num "$ghmax" || continue
    gmin="$ghmin"
    gmx="$ghmax"
    case "$mode" in
      eco) gmx=$(pct "$ghmax" "$ECO_GPU_PCT") ;;
      perf) gmin=$(pct "$ghmax" "$PERF_GPU_MIN_PCT") ;;
    esac
    [ "$gmx" -lt "$ghmin" ] && gmx="$ghmin"
    [ "$gmin" -gt "$gmx" ] && gmin="$gmx"
    set_range "$d/min_freq" "$d/max_freq" "$ghmin" "$gmin" "$gmx"
    [ "$mode" = eco ] && note "$d/max_freq" "$gmx" cap
    [ "$mode" = perf ] && [ "$gmin" -gt "$ghmin" ] && note "$d/min_freq" "$gmin" floor
    gpu_n=$((gpu_n + 1))
  done

  { echo "mode=$mode"; cat "$STATE.new"; } > "$STATE" 2>/dev/null
  rm -f "$STATE.new"
  log "applied $mode cpu=$cpu_n gpu=$gpu_n"
  echo "OK:$mode:cpu=$cpu_n:gpu=$gpu_n"
}

# Re-apply the active mode when a node drifted. A kernel / thermal limit that LOWERS a maximum
# is never fought: caps are only enforced downwards and floors only upwards.
verify_mode() {
  [ -f "$STATE" ] || { echo "IDLE"; return 0; }
  mode=$(head -n 1 "$STATE" | sed 's/^mode=//')
  drift=0
  while IFS='|' read -r node exp rule; do
    case "$node" in mode=*|"") continue ;; esac
    cur=$(rd "$node")
    case "$rule" in
      eq) [ "$cur" != "$exp" ] && drift=1 ;;
      cap) is_num "$cur" && [ "$cur" -gt "$exp" ] && drift=1 ;;
      floor) is_num "$cur" && [ "$cur" -lt "$exp" ] && drift=1 ;;
    esac
  done < "$STATE"
  if [ "$drift" = 1 ]; then
    log "drift detected, re-applying $mode"
    apply_mode "$mode"
  else
    echo "OK:$mode:steady"
  fi
}

caps() {
  c=0; govs=""
  for d in $(cpu_dirs); do
    c=$((c + 1))
    for g in $(rd "$d/scaling_available_governors"); do
      has_word "$g" "$govs" || govs="$govs $g"
    done
  done
  g=0
  for d in $(gpu_dirs); do g=$((g + 1)); done
  echo "cpu_clusters=$c"
  echo "governors=$govs"
  echo "gpu_nodes=$g"
  [ -f "$STATE" ] && echo "active=$(head -n 1 "$STATE" | sed 's/^mode=//')"
}

case "$1" in
  apply) apply_mode "$2" ;;
  restore) restore_all; echo "OK:restored" ;;
  verify) verify_mode ;;
  caps) caps ;;
  *) echo "usage: gs_perf.sh apply <eco|balance|perf> | restore | verify | caps"; exit 2 ;;
esac
