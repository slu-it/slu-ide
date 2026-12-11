#!/usr/bin/env bash
# Prints the Gradle paths of the given modules and of every module that depends on one of them, directly or
# transitively, one per line, sorted. The dependencies are read from the `project(":...")` references in the
# build.gradle.kts files (implementation, api, testImplementation, testFixtures(project(...)), ... all alike), so no
# Gradle run is needed. The root build file (pitest tool) is not a module and is ignored.
# A module is a folder path (`modules/editors/editor-core`, `ide`) or a Gradle path (`:modules:editors:editor-core`);
# one without a build file (moved or deleted) is skipped.
# Usage: .claude/scripts/dependent-modules.sh [--root <tree>] <module>...
# <tree> defaults to the tree this script lives in. Exit codes: 0 ok, 2 usage error.
set -euo pipefail

root="$(cd "$(dirname "$0")/../.." && pwd -P)"
if [ "${1:-}" = "--root" ]; then
  [ $# -ge 2 ] || { echo "--root needs a folder" >&2; exit 2; }
  root="$(cd "$2" && pwd -P)"
  shift 2
fi
[ $# -ge 1 ] || { echo "Usage: dependent-modules.sh [--root <tree>] <module>..." >&2; exit 2; }

python3 -I - "$root" "$@" <<'PY'
import os
import re
import sys

root, wanted = sys.argv[1], sys.argv[2:]
depends_on = {}  # module path -> modules it depends on
for base, dirs, files in os.walk(root):
    dirs[:] = [d for d in dirs if d not in ("build", "node_modules", ".git", ".gradle", ".claude")]
    if "build.gradle.kts" not in files or base == root:
        continue
    rel = os.path.relpath(base, root)
    path = ":" + rel.replace(os.sep, ":")
    with open(os.path.join(base, "build.gradle.kts"), errors="replace") as handle:
        text = handle.read()
    depends_on[path] = set(re.findall(r'project\(\s*"(:[^"]+)"\s*\)', text))

start = set()
for module in wanted:
    path = module if module.startswith(":") else ":" + module.strip("/").replace("/", ":")
    if path in depends_on:
        start.add(path)
result = set(start)
queue = list(start)
while queue:
    current = queue.pop()
    for module, deps in depends_on.items():
        if current in deps and module not in result:
            result.add(module)
            queue.append(module)
if result:
    print("\n".join(sorted(result)))
PY
