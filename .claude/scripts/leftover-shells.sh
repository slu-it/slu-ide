#!/usr/bin/env bash
# Lists shells left running by agents: polling loops (`while`/`until` with `sleep` or `do :`, not those a `timeout`
# bounds), and Gradle clients, verify.sh or mutation-check.sh runs in a worktree under .claude/worktrees, with their
# age. Runs a merge-package.sh started are listed apart, as the main session's own. Run it when an agent reports and
# when a round closes (delegate skill, "Order of a round"); poll-loop-hook.sh refuses new unbounded loops, this finds
# what still runs. Reads `ps`, so Linux and macOS.
# Usage: .claude/scripts/leftover-shells.sh [--kill]   (--kill: SIGTERM to the listed polling loops only; Gradle and
#        test runs are listed, never killed: they may belong to an agent that still works)
# Exit codes: 0 nothing found, 1 something listed (and with --kill: the loops were signalled).
set -euo pipefail

kill=0
[ "${1:-}" = "--kill" ] && kill=1

self=$$
loops=()
runs=()
merges=()
# pid -> parent pid, to tell a loop that `timeout <n>` bounds (its parent, or its own command line) from one that runs
# forever; the hook lets bounded loops through, so they are not leftovers.
declare -A parent
while read -r p pp; do parent[$p]="$pp"; done < <(ps -eo pid=,ppid=)
# Bounded as poll-loop-hook.sh sees it: `timeout <n> bash -c '<loop>'` right in front of the loop (a `timeout` anywhere
# else on the line bounds another command), or a loop whose parent is `timeout`. Any run of quotes may stand between
# `-c` and the loop: the Bash tool runs a command as `eval '<command>'`, so its own single quotes show as '"'"'.
bounded() { # pid args
  grep -qE "\\btimeout\\s+(-\\S+\\s+)*[0-9]+[smh]?\\s+(ba|z)?sh\\s+-c\\s+['\"]*\\s*(while|until)\\b" <<<"$2" && return 0
  local pp="${parent[$1]:-}"
  [ -n "$pp" ] && ps -o args= -p "$pp" 2>/dev/null | grep -qE '^timeout\s'
}
# A run that a merge-package.sh above it started: the main session's own merge test stage, never an agent's leftover.
under_merge() { # pid
  local p="${parent[$1]:-}" depth=0
  while [ -n "$p" ] && [ "$p" != 1 ] && [ "$depth" -lt 20 ]; do
    ps -o args= -p "$p" 2>/dev/null | grep -q 'merge-package\.sh' && return 0
    p="${parent[$p]:-}"; depth=$((depth + 1))
  done
  return 1
}
while IFS= read -r line; do
  pid="${line%% *}"
  [ "$pid" = "$self" ] && continue
  args="$(cut -d' ' -f3- <<<"$line")"
  case "$args" in
    *leftover-shells.sh*|*"ps -eo"*) continue ;;
  esac
  if grep -qE '\b(while|until)\b.*\bdo\b' <<<"$args" && grep -qE '\bsleep\b|\bdo :' <<<"$args" \
    && ! grep -qE '\bwhile\s+(IFS=\S*\s+)?read\b' <<<"$args" && ! bounded "$pid" "$args"; then
    loops+=("$line")
  elif grep -qE '\.claude/worktrees/' <<<"$args" && grep -qE 'gradlew|GradleWrapperMain|verify\.sh|mutation-check' <<<"$args"; then
    if under_merge "$pid"; then merges+=("$line"); else runs+=("$line"); fi
  fi
done < <(ps -eo pid=,etime=,args= | sed 's/^ *//; s/  */ /' )

status=0
if [ ${#loops[@]} -gt 0 ]; then
  status=1
  echo "Polling loops (pid, age, command):"
  printf '  %s\n' "${loops[@]}" | cut -c1-220
  if [ "$kill" -eq 1 ]; then
    for l in "${loops[@]}"; do kill "${l%% *}" 2>/dev/null && echo "  killed ${l%% *}" || true; done
  fi
fi
if [ ${#runs[@]} -gt 0 ]; then
  status=1
  echo "Builds and test runs in worktrees (check that their agent still works before stopping them):"
  printf '  %s\n' "${runs[@]}" | cut -c1-220
fi
if [ ${#merges[@]} -gt 0 ]; then
  echo "Merge test stages (merge-package.sh, the main session's own; not leftovers, never stop them):"
  printf '  %s\n' "${merges[@]}" | cut -c1-220
fi
[ "$status" -eq 0 ] && echo "No leftover shells."
exit "$status"
