#!/usr/bin/env bash
# Sets up the pool of virtual displays for UI tests (Linux only) and prints the Gradle argument that hands them out,
# `-Psluide.uiDisplays=:99,:100,...` (ADR 0081); on other systems it prints nothing. The pool is :99 upwards,
# SLUIDE_UI_DISPLAYS of them (default 8). setup-display.sh repairs left-over or hung displays, so UI tests never fail
# with "Unable to open DISPLAY" because of a stale one; what it installed or repaired goes to stderr.
# Used by full-build.sh and merge-package.sh; the caller also exports DISPLAY=:99 when it got an argument.
# --holder takes the pool for the caller: build/display-pool.lock in the main tree names its pid and label, and a second
# caller is refused while that pid lives (a merge's test stage runs in a worktree, so the gate's Gradle check cannot see
# it). The caller gives it back with --release in an EXIT trap; a lock whose pid has ended is taken over.
# Usage: arg="$(.claude/scripts/display-pool.sh [--holder <pid> <label>])"
#        .claude/scripts/display-pool.sh --release <pid>
# Exit codes: 0 ok, 1 bad SLUIDE_UI_DISPLAYS or a display that cannot be started, 2 the pool is held by another run.
set -euo pipefail

root="$(cd "$(dirname "$0")/../.." && pwd -P)"
lock="$root/build/display-pool.lock"
if [ "${1:-}" = "--release" ]; then
  [ -f "$lock" ] && [ "$(cut -d' ' -f1 "$lock" 2>/dev/null)" = "${2:-}" ] && rm -f "$lock"
  exit 0
fi
if [ "${1:-}" = "--holder" ]; then
  holder="${2:?--holder needs a pid}" label="${3:-a run}"
  mkdir -p "$root/build"
  if [ -f "$lock" ]; then
    held="$(cat "$lock" 2>/dev/null || true)"
    read -r held_pid held_label <<<"$held" || true
    if [ -n "${held_pid:-}" ] && [ "$held_pid" != "$holder" ] && kill -0 "$held_pid" 2>/dev/null; then
      echo "The display pool is held by ${held_label:-another run} (pid $held_pid); wait for it to finish." >&2
      exit 2
    fi
    # Only the stale lock just read: a caller that took it over meanwhile keeps its own.
    [ "$(cat "$lock" 2>/dev/null || true)" = "$held" ] && rm -f "$lock"
  fi
  (set -C; echo "$holder $label" >"$lock") 2>/dev/null \
    || { echo "The display pool was taken just now ($(cat "$lock" 2>/dev/null)); wait for it to finish." >&2; exit 2; }
fi
[ "$(uname -s)" = "Linux" ] || exit 0
count="${SLUIDE_UI_DISPLAYS:-8}"
[[ "$count" =~ ^[0-9]+$ ]] && [ "$count" -ge 1 ] || { echo "SLUIDE_UI_DISPLAYS must be at least 1, not $count" >&2; exit 1; }
displays=()
for number in $(seq 99 $((98 + count))); do
  # Only what was installed or repaired; set -e still ends the script when a display cannot be started.
  out="$("$root/.claude/scripts/setup-display.sh" "$number")"
  grep -vE '^(Xvfb already running|export DISPLAY)' <<<"$out" >&2 || true
  displays+=(":$number")
done
echo "-Psluide.uiDisplays=$(IFS=,; echo "${displays[*]}")"
