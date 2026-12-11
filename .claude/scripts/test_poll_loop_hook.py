"""Cases for poll-loop-hook.sh: real loops that hung after agents reported (refused), and look-alikes that must pass.
Usage: python3 -I .claude/scripts/test_poll_loop_hook.py (exit 1 on a wrong verdict)."""
import json, subprocess, sys

import os
hook = os.path.join(os.path.dirname(os.path.abspath(__file__)), "poll-loop-hook.sh")
cases = [
    (2, 'until grep -q "mutants," out.txt 2>/dev/null; do sleep 15; done; echo done'),
    (2, "bash -c 'until [ -f s ] && ! ps -p $(cat run.pid 2>/dev/null || echo 1) >/dev/null; do sleep 20; done'; x --wait"),
    (2, "until .claude/scripts/mutation-check.sh --wait 100 > w2.txt; [ $? -ne 5 ]; do :; done; tail w2.txt"),
    (2, "while ! grep -q verify: x.output; do sleep 3; done"),
    (2, "timeout 590 verify.sh A; until grep -q x f; do sleep 5; done"),
    (0, "timeout 1800 bash -c 'until grep -q done x; do sleep 10; done'"),
    (0, 'git ls-files | while IFS= read -r f; do wc -l "$f"; done'),
    (0, "while read line; do echo $line; sleep 1; done < f"),
    (0, "for i in 1 2 3; do sleep 1; done"),
    (0, 'echo "while we wait, do nothing until done"'),
    (0, "cat >> docs/x.md <<'EOF'\n| a `until …; do sleep N; done` loop |\nEOF\ngit diff --stat"),
    (0, "python3 - <<'EOF'\nwhile True:\n    pass\nEOF"),
    (2, "cat > f <<EOF\nx\nEOF\nuntil test -f f; do sleep 1; done"),
]
bad = 0
for want, command in cases:
    data = json.dumps({"tool_name": "Bash", "tool_input": {"command": command}})
    got = subprocess.run([hook], input=data, text=True, capture_output=True).returncode
    mark = "ok " if got == want else "BAD"
    bad += got != want
    print(mark, got, command.replace("\n", "\\n")[:110])
sys.exit(1 if bad else 0)
