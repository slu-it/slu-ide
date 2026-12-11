#!/usr/bin/env bash
# Sets up the pool of virtual displays for UI tests (Linux only) and prints the Gradle argument that hands them out,
# `-Psluide.uiDisplays=:99,:100,...` (ADR 0081); on other systems it prints nothing. The pool is :99 upwards,
# SLUIDE_UI_DISPLAYS of them (default 8). setup-display.sh repairs left-over or hung displays, so UI tests never fail
# with "Unable to open DISPLAY" because of a stale one; what it installed or repaired goes to stderr.
# Used by full-build.sh and merge-package.sh; the caller also exports DISPLAY=:99 when it got an argument.
# Usage: arg="$(.claude/scripts/display-pool.sh)"
# Exit codes: 0 ok, 1 bad SLUIDE_UI_DISPLAYS or a display that cannot be started.
set -euo pipefail

root="$(cd "$(dirname "$0")/../.." && pwd -P)"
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
