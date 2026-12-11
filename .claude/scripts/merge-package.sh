#!/usr/bin/env bash
# Merges a package worktree (an implementer's branch) onto master in the main tree in one step: checks, rebase onto
# master when it moved, compile of the touched modules, the tests of the touched modules and of every module that
# depends on them, fast-forward merge. Refuses (exit 2), before anything is
# changed, while a Gradle build runs in the worktree or in the main tree (builds in other worktrees do not count), and
# when the worktree has uncommitted tracked changes or untracked files that are not ignored (they would be left out).
# A fast-forward that git refuses (e.g. local changes in the main tree in the way) also exits 2; the branch may already
# be rebased by then. The worktree is kept on merge so the agent can still be resumed; --remove deletes it after the
# review and the final gate.
# The test stage (every run, after the rebase and compile, before the fast-forward): `<m>:test` and `<m>:uiTest` of
# every module the branch changes and of every module that depends on one of them (dependent-modules.sh), in the
# worktree, UI tests on the display pool of full-build.sh (display-pool.sh). It catches what a change breaks in
# another module (ADR 0207's toolbar height, a registry size compared with a literal) before the final gate. A branch
# that changes no module file skips it. On failures nothing is fast-forwarded (exit 4, the branch stays rebased); the
# failing test classes and methods are listed with the first line of their exception. Rerun the failing classes alone
# with verify.sh to tell a load flake from a break; for a confirmed flake run this script again with --no-dependents.
# <worktree> is a worktree path, its branch name, or a unique substring of either (e.g. the agent id).
# Usage: .claude/scripts/merge-package.sh <worktree> [--expect <pathspec>...] [--no-compile] [--no-dependents]
#                                         [--check-only]
#        .claude/scripts/merge-package.sh --remove <worktree>
# --no-dependents skips the test stage; --check-only runs everything up to and including it but never fast-forwards
# (exit 0 when it would have merged; a rebase it did stays). A refusal in the test stage (no module list, the display
# pool cannot be set up) exits 2 like the fast-forward refusal: the branch may already be rebased by then.
# Exit codes: 0 ok, 1 check failed (unexpected files, compile), 2 usage or refusal, 3 rebase conflict, 4 the tests of
# the changed modules or of their dependents failed.
set -euo pipefail

die() { echo "$*" >&2; exit 2; }

usage="Usage: merge-package.sh <worktree> [--expect <pathspec>...] [--no-compile] [--no-dependents] [--check-only] | --remove <worktree>"
[ $# -ge 1 ] || die "$usage"

remove=0
if [ "$1" = "--remove" ]; then
  remove=1
  shift
  [ $# -eq 1 ] || die "$usage"
fi
query="$1"
[ -n "$query" ] || die "Empty worktree name."
shift
expect=()
compile=1
dependents=1
check_only=0
while [ $# -gt 0 ]; do
  case "$1" in
    --no-compile) compile=0; shift ;;
    --no-dependents) dependents=0; shift ;;
    --check-only) check_only=1; shift ;;
    --expect)
      shift
      while [ $# -gt 0 ] && [[ "$1" != --* ]]; do expect+=("$1"); shift; done
      [ ${#expect[@]} -gt 0 ] || die "--expect needs at least one pathspec"
      ;;
    *) die "$usage" ;;
  esac
done

# Worktree list: parallel arrays of path and branch; the first entry is the main tree.
paths=()
branches=()
p=""
while IFS= read -r line; do
  case "$line" in
    "worktree "*) p="${line#worktree }"; paths+=("$p"); branches+=("") ;;
    "branch "*) branches[$((${#paths[@]} - 1))]="${line#branch refs/heads/}" ;;
  esac
done < <(git -C "$(cd "$(dirname "$0")/../.." && pwd -P)" worktree list --porcelain)
main="${paths[0]}"

matches=()
for i in "${!paths[@]}"; do
  [ "$i" -eq 0 ] && continue
  if [ "${paths[$i]}" = "$query" ] || [ "${branches[$i]}" = "$query" ]; then
    matches=("$i")
    break
  fi
  if [[ "${paths[$i]}" == *"$query"* ]] || [[ "${branches[$i]}" == *"$query"* ]]; then
    matches+=("$i")
  fi
done
if [ ${#matches[@]} -eq 0 ]; then
  echo "No worktree matches '$query'. Candidates:" >&2
  for i in "${!paths[@]}"; do [ "$i" -gt 0 ] && echo "  ${branches[$i]}  ${paths[$i]}" >&2; done
  exit 2
elif [ ${#matches[@]} -gt 1 ]; then
  echo "'$query' is ambiguous. Candidates:" >&2
  for i in "${matches[@]}"; do echo "  ${branches[$i]}  ${paths[$i]}" >&2; done
  exit 2
fi
wt="${paths[${matches[0]}]}"
branch="${branches[${matches[0]}]}"
[ -n "$branch" ] || die "Worktree $wt has a detached HEAD, no branch to merge."

if [ "$remove" -eq 1 ]; then
  if ! git -C "$main" merge-base --is-ancestor "$branch" master \
    && [ "$(git -C "$main" rev-list --count "master..$branch")" -gt 0 ]; then
    die "$branch is not merged into master; refusing to remove $wt."
  fi
  git -C "$main" worktree remove "$wt" || die "Could not remove $wt (modified or untracked files?); the branch was kept."
  git -C "$main" branch -D "$branch" >/dev/null
  echo "removed worktree $wt and branch $branch"
  exit 0
fi

[ "$(git -C "$main" rev-parse --abbrev-ref HEAD)" = "master" ] || die "The main tree $main is not on master."

# Gradle clients (not daemons) in the worktree (the agent may still work) or in the main tree (the fast-forward changes
# its files; builds in other worktrees below it do not count), found by gradle-running.sh (reads /proc, so Linux only).
# Before anything is changed.
if found="$("$(dirname "$0")/gradle-running.sh" "$wt")"; then
  die "A Gradle build runs in $wt (pid ${found%% *}); the agent may still be working. Wait for it to finish."
fi
if found="$("$(dirname "$0")/gradle-running.sh" "$main")"; then
  die "A Gradle build runs in the main tree $main (pid ${found%% *}); wait for it to finish first."
fi

changes="$(git -C "$wt" status --porcelain --untracked-files=no)"
if [ -n "$changes" ]; then
  echo "Uncommitted tracked changes in $wt:" >&2
  echo "$changes" >&2
  exit 2
fi
untracked="$(git -C "$wt" ls-files --others --exclude-standard --directory --no-empty-directory)"
if [ -n "$untracked" ]; then
  echo "Untracked files in $wt (they would be left out of the merge); commit or delete them:" >&2
  sed 's/^/  /' <<<"$untracked" >&2
  exit 2
fi
[ "$(git -C "$main" rev-list --count "master..$branch")" -gt 0 ] || die "nothing to merge: $branch has no commits beyond master."

git -C "$main" log --oneline "master..$branch"
git -C "$main" diff "master...$branch" --stat

if [ ${#expect[@]} -gt 0 ]; then
  allowed="$(git -C "$main" diff --name-only --no-renames "master...$branch" -- "${expect[@]}")"
  unexpected="$(git -C "$main" diff --name-only --no-renames "master...$branch" | grep -vxF -f <(printf '%s\n' "$allowed" "") || true)"
  if [ -n "$unexpected" ]; then
    sed 's/^/UNEXPECTED: /' <<<"$unexpected"
    exit 1
  fi
fi

changed_modules() {
  modules=()
  while IFS= read -r file; do
    case "$file" in
      # `modules/editors/<leaf>/...` is the nested project `:modules:editors:<leaf>` (ADR 0203)
      modules/editors/*/*) m=":modules:editors:$(cut -d/ -f3 <<<"$file")" ;;
      # `modules/games/<leaf>/...` is the nested project `:modules:games:<leaf>` (ADR 0208)
      modules/games/*/*) m=":modules:games:$(cut -d/ -f3 <<<"$file")" ;;
      modules/*/*) m=":modules:$(cut -d/ -f2 <<<"$file")" ;;
      ide/*) m=":ide" ;;
      *) continue ;;
    esac
    # a module that no longer exists (moved or deleted, or the bare `modules/editors` parent) has no build file
    [ "$m" = ":ide" ] || [ -f "$wt/$(tr : / <<<"${m#:}")/build.gradle.kts" ] || continue
    [[ " ${modules[*]:-} " == *" $m "* ]] || modules+=("$m")
  done < <(git -C "$wt" diff --name-only --no-renames "master...$branch")
}

if ! git -C "$main" merge-base --is-ancestor master "$branch"; then
  before="$(git -C "$wt" rev-parse HEAD)"
  if ! git -C "$wt" rebase -q master >/dev/null 2>&1; then
    echo "Rebase of $branch onto master conflicts in:" >&2
    git -C "$wt" diff --name-only --diff-filter=U >&2
    git -C "$wt" rebase --abort
    exit 3
  fi
  echo "rebased $branch onto master"
  if [ "$compile" -eq 1 ] && [ "$before" != "$(git -C "$wt" rev-parse HEAD)" ]; then
    changed_modules
    if [ ${#modules[@]} -gt 0 ]; then
      tasks=()
      for m in "${modules[@]}"; do tasks+=("$m:testClasses"); done
      echo "compiling: ${tasks[*]}"
      log="$(mktemp)"
      if ! (cd "$wt" && ./gradlew --no-daemon "${tasks[@]}" -q >"$log" 2>&1); then
        grep '^e: ' "$log" | head -30 || true
        awk '/^\* What went wrong:/ { on = 1 } /^\* Try:/ { on = 0 } on' "$log" | head -20 || true
        rm -f "$log"
        git -C "$wt" reset --hard -q "$before"
        echo "compile failed; $branch was reset to its pre-rebase head, a retry rebases and compiles again" >&2
        exit 1
      fi
      rm -f "$log"
    fi
  fi
fi

# The test stage: the changed modules and everything that depends on them.
if [ "$dependents" -eq 0 ]; then
  echo "test stage skipped (--no-dependents)"
else
  changed_modules
  if [ ${#modules[@]} -eq 0 ]; then
    echo "test stage skipped: the branch changes no module file"
  else
    mapfile -t tested < <("$(dirname "$0")/dependent-modules.sh" --root "$wt" "${modules[@]}" || true)
    [ ${#tested[@]} -gt 0 ] || die "dependent-modules.sh found no modules for ${modules[*]}; $branch may already be rebased onto master."
    tasks=()
    for m in "${tested[@]}"; do tasks+=("$m:test" "$m:uiTest"); done
    echo "test stage: ${#tested[@]} modules (${modules[*]} and their dependents): ${tested[*]}"
    pool_script="$(cd "$(dirname "$0")" && pwd -P)/display-pool.sh"
    pool="$("$pool_script" --holder $$ "merge-package.sh $branch")" \
      || die "The display pool is held by another run or could not be set up (see above); $branch may already be rebased onto master."
    trap '"$pool_script" --release $$' EXIT
    [ -z "$pool" ] || { export DISPLAY=:99; tasks+=("$pool"); }
    marker="$(mktemp)"
    log="$(mktemp)"
    started=$SECONDS
    tstatus=0
    (cd "$wt" && ./gradlew --no-daemon --continue -q "${tasks[@]}" >"$log" 2>&1) || tstatus=$?
    echo "test stage: $((SECONDS - started)) s, $([ "$tstatus" -eq 0 ] && echo green || echo "Gradle status $tstatus")"
    if [ "$tstatus" -ne 0 ]; then
      kindfile="$(mktemp)"
      # The report never decides the exit code: whatever it cannot read is skipped, and the kind defaults to "other".
      python3 -I - "$wt" "$marker" "$log" "$kindfile" <<'PY' || true
import glob
import os
import re
import sys
import xml.etree.ElementTree as ET

wt, marker, log, kindfile = sys.argv[1:5]
other = False  # a failure that is not a failing test, so never a load flake
try:
    since = os.path.getmtime(marker)
    text = open(log, errors="replace").read()
except OSError:
    since, text, other = 0, "", True
errors = []
for line in text.splitlines():
    if line.startswith("e: "):
        line = line.replace("file://", "").replace(wt + "/", "")
        if line not in errors:
            errors.append(line)
for line in errors[:30]:
    print(line)
if len(errors) > 30:
    print("... %d more compile errors (see Gradle's output)" % (len(errors) - 30))
tasks = []
for task in re.findall(r"Execution failed for task '([^']+)'", text):
    if not re.search(r":(test|uiTest\w*)$", task) and task not in tasks:
        tasks.append(task)
for task in tasks:
    print("TASK FAILED: " + task)
crashes = [
    line.strip()
    for line in text.splitlines()
    if re.search(r"Gradle Test Executor|Unable to open DISPLAY|Could not execute test class|OutOfMemoryError", line)
]
for line in dict.fromkeys(crashes):
    print("TEST RUN BROKE: " + line[:200])
other = other or bool(errors or tasks or crashes)

found = 0
limit = 40
for path in sorted(glob.glob(os.path.join(wt, "**", "build", "test-results", "*", "TEST-*.xml"), recursive=True)):
    try:
        if os.path.getmtime(path) < since:
            continue  # left over from an earlier run
        cases = list(ET.parse(path).getroot().iter("testcase"))
    except (OSError, ET.ParseError):
        print("UNREADABLE RESULT: " + os.path.relpath(path, wt))
        other = True
        continue
    for case in cases:
        problem = case.find("failure")
        if problem is None:
            problem = case.find("error")
        if problem is None:
            continue
        message = (problem.get("message") or problem.text or problem.get("type") or "").strip()
        first = " ".join(message.splitlines()[0].split())[:200] if message else ""
        module = os.path.relpath(path, wt).split("/build/")[0]
        found += 1
        if found <= limit:
            print("FAIL %s: %s.%s: %s" % (module, case.get("classname"), case.get("name"), first))
if found > limit:
    print("... %d more failures (the XML results are in each module's build/test-results)" % (found - limit))
if not found and not other:
    other = True
    block = []
    capture = False
    for line in text.splitlines():
        if line.startswith("* What went wrong:"):
            capture = True
            continue
        if capture and re.match(r"\* (Try|Exception is|Get more help)", line):
            break
        if capture:
            block.append(line)
    print("No failing test in the results; Gradle says:")
    print("\n".join(block[:25] or text.strip().splitlines()[-10:]))
with open(kindfile, "w") as handle:
    handle.write("other" if other else "tests")
PY
      kind="$(cat "$kindfile" 2>/dev/null || true)"
      rm -f "$marker" "$log" "$kindfile"
      echo "dependents' tests failed; nothing was merged, $branch stays as it is (rebased)." >&2
      if [ "$kind" = "tests" ]; then
        echo "Rerun the failing classes alone with verify.sh to tell a load flake from a break; for a confirmed flake run this again with --no-dependents." >&2
      else
        echo "Compile, task or test-run failures are never flakes: fix them (the implementer, or a dependent module that needs the change); --no-dependents would merge a broken module." >&2
      fi
      exit 4
    fi
    rm -f "$marker" "$log"
  fi
fi

if [ "$check_only" -eq 1 ]; then
  echo "check only: $branch would merge ($(git -C "$main" rev-list --count "master..$branch") commits), master untouched"
  exit 0
fi

# Again right before the fast-forward: the test stage can take more than 10 minutes, and a build started meanwhile in
# the main tree (run-app.sh builds the jar there) would have master's files change under it.
if found="$("$(dirname "$0")/gradle-running.sh" "$main")"; then
  die "A Gradle build started in the main tree $main during the test stage (pid ${found%% *}); wait for it to finish, then run this again with --no-dependents (the tests passed)."
fi
count="$(git -C "$main" rev-list --count "master..$branch")"
git -C "$main" merge --ff-only -q "$branch" \
  || die "Fast-forward of master to $branch failed (see git's message above; local changes in the main tree in the way?). $branch may already be rebased onto master; fix the cause and run this again."
echo "merged $count commits onto master: $(git -C "$main" rev-parse --short HEAD)"
echo "worktree kept: remove after the review and the final gate with merge-package.sh --remove $branch"
