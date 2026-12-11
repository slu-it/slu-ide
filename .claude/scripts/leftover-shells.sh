#!/usr/bin/env bash
# Lists shells left running by agents: polling loops (`while`/`until` with `sleep` or `do :`), and Gradle clients,
# verify.sh or mutation-check.sh runs in a worktree under .claude/worktrees, with their age. Run it when an agent
# reports and when a round closes (delegate skill, "Order of a round"); poll-loop-hook.sh refuses new unbounded
# loops, this finds what still runs. Reads `ps`, so Linux and macOS.
# Usage: .claude/scripts/leftover-shells.sh [--kill]   (--kill: SIGTERM to the listed polling loops only; Gradle and
#        test runs are listed, never killed: they may belong to an agent that still works)
# Exit codes: 0 nothing found, 1 something listed (and with --kill: the loops were signalled).
set -euo pipefail

kill=0
[ "${1:-}" = "--kill" ] && kill=1

self=$$
loops=()
runs=()
while IFS= read -r line; do
  pid="${line%% *}"
  [ "$pid" = "$self" ] && continue
  args="$(cut -d' ' -f3- <<<"$line")"
  case "$args" in
    *leftover-shells.sh*|*"ps -eo"*) continue ;;
  esac
  if grep -qE '\b(while|until)\b.*\bdo\b' <<<"$args" && grep -qE '\bsleep\b|\bdo :' <<<"$args" \
    && ! grep -qE '\bwhile\s+(IFS=\S*\s+)?read\b' <<<"$args"; then
    loops+=("$line")
  elif grep -qE '\.claude/worktrees/' <<<"$args" && grep -qE 'gradlew|GradleWrapperMain|verify\.sh|mutation-check' <<<"$args"; then
    runs+=("$line")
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
[ "$status" -eq 0 ] && echo "No leftover shells."
exit "$status"
