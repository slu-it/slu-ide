#!/usr/bin/env bash
# PreToolUse hook (Bash): refuses a command with an unbounded polling loop, a `while`/`until` loop that sleeps or
# spins (`do :`, `do sleep`, `; sleep N; done`) without a `timeout <seconds>` in front of it. Such loops wait for a
# marker in an output file or for a pid; when the marker never comes (the run failed or wrote elsewhere, the pid file is
# missing and `ps -p 1` always succeeds), the loop runs forever. After 180 s the harness moves the command to the
# background, the agent reports, and the shell keeps running: the "hanging shells" of the rounds of Nov/Dec 2026
# (11 of 378 background tasks, every one such a loop; docs/process-lessons.md).
# Loops that read input (`while read ...`) are not polling and pass, as does `timeout 900 bash -c 'until ...; done'`;
# heredoc bodies are skipped (text for a file, such as docs quoting a loop).
# Exit code 2 feeds the reason back to Claude; unreadable input is ignored (exit 0).
input="$(cat)" || exit 0
case "$input" in
  *while*|*until*) ;;
  *) exit 0 ;;
esac

command="$(printf '%s' "$input" | python3 -I -c '
import json, sys
print((json.load(sys.stdin).get("tool_input") or {}).get("command") or "")
' 2>/dev/null)" || exit 0
[ -n "$command" ] || exit 0

reason="$(printf '%s' "$command" | python3 -I -c '
import re, sys
command = sys.stdin.read()
# Heredoc bodies are text written to a file or a program (docs quoting a loop), not shell code that runs.
command = re.sub(r"<<-?\s*([\x27\"]?)(\w+)\1[^\n]*\n.*?\n\s*\2\s*(\n|$)", "\n", command, flags=re.S)
loop =re.compile(r"\b(while|until)\b(?P<cond>.*?)\bdo\b(?P<body>.*?)\bdone\b", re.S)
for match in loop.finditer(command):
    cond, body = match.group("cond"), match.group("body")
    polls = re.search(r"\bsleep\b", body) or re.fullmatch(r"\s*:?\s*;?\s*", body) or re.search(r"\bsleep\b", cond)
    if not polls or re.match(r"\s*(IFS=\S*\s+)?read\b", cond):
        continue
    # bounded: `timeout <n> bash -c "<the loop...>"` right in front of it
    bound = None
    for bound in re.finditer(r"\btimeout\s+(-\S+\s+)*\d+[smh]?\s+", command[: match.start()]):
        pass
    if bound and re.fullmatch(r"(bash|sh|zsh)\s+(-\w+\s+)*-c\s+[\x27\"]?\s*", command[bound.end() : match.start()]):
        continue
    print(match.group(0)[:160].replace("\n", " "))
    break
' 2>/dev/null)" || exit 0
[ -n "$reason" ] || exit 0

cat >&2 <<EOF
Refused: an unbounded polling loop ($reason). When what it waits for never comes, it runs forever and keeps a shell
hanging after you report. Instead:
- for a mutation run: call \`.claude/scripts/mutation-check.sh --wait\` as its own command, again while it exits 5;
- for a long command: run it with run_in_background and wait for its notification, or run it in the foreground;
- if you must poll: put a bound in front, e.g. \`timeout 1800 bash -c 'until <condition>; do sleep 10; done'\`.
EOF
exit 2
