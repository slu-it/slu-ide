---
name: delegate
description: Use before handing implementation work in Thoreau to subagents, especially several packages in parallel worktrees. Covers package size, model choice and escalation, briefs, the triaged review loop, merging, real-app checks and the final gate.
---

# Delegating work to subagents

Who does what is in the project `CLAUDE.md` ("Delegation"). This skill is the process around it; what an agent does
inside its role is in `.claude/agents/`, the rules for code and tests in `.claude/rules/`. Briefs point there instead
of repeating them.

One file, a few lines: do it yourself, no subagent.

## Order of a round
1. Plan the packages (below); for a feature, the `feature` skill writes the plan.
2. Per package: brief → `implementer` in a worktree → `reviewer` → fixes by the same implementer → the full
   mutation run → merge.
3. After each merged package that changes what the user sees: real-app check, before the next wave builds on it.
4. After the last wave: one cross-package review, the final gate, a last real-app check, then remove the worktrees.
5. When an agent reports, and once more when the round closes: `.claude/scripts/leftover-shells.sh`. Polling loops it
   lists are stopped with `--kill`; a build or test run in a worktree whose agent has reported is stopped by its pid.
   Runs a `merge-package.sh` started are listed apart: the main session's own merge, never stopped.
   `poll-loop-hook.sh` refuses new unbounded `while`/`until` loops; this catches the rest (the user saw hanging
   shells after six rounds, `docs/process-lessons.md`).

## Packages and model
Split first, escalate second. A package is about one module and a handful of files, with the signatures other
packages rely on frozen in the plan. "A whole feature" and "many files" are reasons to split, not to escalate; a new
view is the one kind of UI work that starts on Opus (below).

Pass `model: "opus"` to an `implementer` only when one of these applies, and put it in the Agent description as
`[opus: <reason>]` (e.g. `[opus: concurrency] P2 pull backend`):
- the foundation package of a round: a cross-module API or the core of a new ADR that later packages build on;
- threading or concurrency, terminal, file-watcher or git process internals;
- a new JavaFX view, pane or control whose layout, scrolling, focus or event timing its UI tests pin down (not a
  dialog, a menu entry or wiring into an existing view): Sonnet failed review twice on both view packages of the
  JShell round (ADR 0189, amendment 2026-11-21);
- a Sonnet implementer stopped on a design gap that a better brief cannot close;
- a Sonnet attempt failed review twice; for UI work (a view, or key, caret, focus or event handling inside one) once:
  its first re-review still finding a Blocker moves the package to Opus (the AsciiDoc word count failed three
  times on Sonnet).

A `spiker` gets Opus only for the spike a round's foundation ADR rests on, with the same `[opus: <reason>]` label.

Prefer fixing the brief over escalating: a stop-and-report usually means the plan was incomplete. The round's final
report to the user gives the number of Sonnet and Opus implementer and spiker runs, and the timings by package and
step (`feature` skill, "Build").

## Displays
One place for the numbers; briefs hand them out.

| Display | Used by |
|---|---|
| `:99` to `:106` | the final gate's pool (`full-build.sh`) and the test stage of `merge-package.sh`; `:99` is also `verify.sh`'s default in the main session |
| `:107` | `run-app.sh` (real-app check) |
| `:111` upwards | four per running implementer (`:111`-`:114`, `:115`-`:118`, `:119`-`:122`): the first for `verify.sh`, all four for the mutation run's UI stage (a package without a UI stage, as in the gap backfill, needs only one); at most three implementers run at a time, so reviewers get one each from `:123` |

## Explorer brief
Numbered questions, what the answer feeds into (the plan, a brief, a bug hunt) and how thorough to be.

## Spiker brief
For how a foreign tool behaves (`spiker`):
- Numbered questions, the plan section the answers feed, and a time box (a build-tool server's cold import takes
  minutes).
- The tool with its version and where it is, or how to get it (the hosts the user allowed).
- The scratch folder (`<scratchpad>/<spike>`), and what is already set up there (a client, scratch projects).
- For a server: the `initialize` Thoreau will send (capabilities, `initializationOptions`, settings; the plan's frozen
  one), and the cases to record for the fakes (`docs/testing.md`, "Fakes of external servers").
- The main session then checks the fake contracts against the recordings' cited lines, and notes the recordings'
  scratch path in the round note until the owner package (the plan names it) has committed them.

## Implementer brief
Sonnet does well with a precise brief and guesses without one. Every implementer brief states:
1. Goal and acceptance criteria (observable behavior). Designed content (levels, puzzles) gets measurable targets
   and a required look at a render, not "make it hard".
2. Files and classes to touch; anything outside them needs a stop-and-report. A new module dependency the brief names is
   checked against "Module rules" in `docs/architecture.md` first (same family or a foundation module, else `ide` wires
   it).
3. Signatures and behavior of new or changed API, including threading (FX thread or not). A design that rests on how an
   external tool behaves (a lock file it holds, the order of its messages, what it cancels) states that behavior as
   measured against the real tool before the brief (a `spiker` run), not as read from its code or assumed.
4. Tests, with the level per behavior (`docs/testing.md`, "Choosing the test level"): unit, naming the function or
   class to extract when the logic sits in a control, or `@Tag("ui")` with the reason it needs a scene, plus the one
   wiring test an extraction keeps. Name the existing test classes that cover neighbouring behavior, to extend
   rather than duplicate. Agents skip what a brief does not name, so name: for every new guard, wiring line and
   race, the input on which only it decides the outcome; for a fix, the test that fails on master; the paint check
   of what the user sees; the hostile inputs for untrusted content; fixtures built with the real builder of the
   output they fake, and for fakes of external tools the real behavior they must copy (exit codes, driver modes); for
   a fake of an external server, the recordings it replays and their fake contracts (the owner package the plan
   names copies them from the spike's scratch folder into `src/test/resources/<tool>/` with their README lines; later
   briefs cite the committed paths; `docs/testing.md`, "Fakes of external servers");
   `docs/testing.md`, "Portability" for tests that depend on the OS.
5. Test classes to run. `verify.sh --changed` already runs the touched modules' unit tests and every class
   `.claude/scripts/related-tests.sh` finds for the changed files, so name only what that search cannot see: a
   behavior tested through another class, consumers in other modules, `:ide`'s `SpringWiringTest` when an API
   changes, and the test classes of the names it reports as skipped. Run `related-tests.sh <files the package
   will change>` while planning; `verify.sh --changed` refuses above 12 UI test classes, so give the class list
   instead when there are more.
   A change to shared CSS or layout in a foundation module (a user-agent stylesheet, a toolbar's height) reaches
   views `related-tests.sh` cannot see: name the UI tests of the modules that embed those views when you can (the
   merge runs the tests of all dependent modules, but a named class fails fast in the package, not at the merge).
6. Docs to update: feature page, ADR, `docs/index.md`; `docs/features/keyboard-shortcuts.md` when key bindings change.
7. Docs to read (so the agent skips the index), with sections where useful; for UI work the matching sections of
   `docs/ui-conventions.md`. For large files, the classes or line ranges that matter. Not the rule files: they load
   with the files they govern.
8. Base, displays and scratch folder: the master commit for `worktree-check.sh start`, the agent's four displays, and a
   scratchpad subfolder that the brief names (`<scratchpad>/<package>`), so that parallel agents never share one.
9. The interactions the plan decided (`feature` skill, "Plan file"), repeated in the brief of every package that
   provides or consumes a hook, with the parts that hold only in one mode.

Take the base commit from `git rev-parse master` right before sending the brief, pasting its output (never a hash
typed or lengthened by hand): the user squashes and the main
session amends, and `worktree-check.sh start` refuses a commit that is no longer on master. An agent whose worktree
stayed unchanged may find it removed when it resumes; send a new agent with a new brief instead.

## Reviewer brief
- What to review: `git diff master...<branch>` in the package's worktree (path and branch from the implementer's
  report), or a commit range on master.
- The implementer's brief or the plan section, and the implementer's report (test commands, red lines, mutation-check
  summary, the mutants accepted and the ones left for the UI stage).
- A display of its own, if it may confirm a suspected failure with a test.
- Not the main session's conclusions: give it the code and docs to judge.

## Review loop
The reviewer labels each finding Blocker, Should or Nit (definitions in `.claude/agents/reviewer.md`).
- Blockers and Shoulds go back to the same implementer with SendMessage (it keeps its context). The message asks
  for the fix's test red first: failing on the unfixed code for a bug, failing with the guard removed for a vacuous
  test; then the `mutation-check.sh --unit-only` run again, naming the production files the round changed or whose
  mutants it kills (a complete run of a big package takes 40 min, a named one half that). Never ask for the UI stage
  in a fix round.
- A re-review only when a Blocker was fixed; for fixed Shoulds the main session reads the fix diff itself.
- Nits: the main session fixes the ones worth a line itself, or drops them; the final report names what was dropped.
  Nits never start another implementer round.
- Squash review fixes non-interactively: `GIT_SEQUENCE_EDITOR=: git rebase -i --autosquash <base>` (implementers'
  sandbox may refuse `-i`; `git rebase --autosquash <base>` works there). After a squash or a rebuilt history, compile
  each commit (`git rev-list --reverse master..HEAD`, `./gradlew --no-daemon -q compileTestKotlin spotlessCheck`):
  agents often verify only the tip.
- Once no Blocker or Should is left, ask the implementer for the full mutation run (`--displays` with its four displays,
  `--ui-tests` with the UI test classes of its verify list; ADR 0189), one package at a time: two UI stages at once
  share the cores and make UI tests time out. A package without UI test classes skips it: its fix rounds' unit runs
  are final. What the full run leaves, the implementer handles in one pass (tests for every gap, acceptances) and
  reruns once, naming only the files that had leftovers and the UI test classes meant to kill them. No further
  reruns: what that leaves comes back as a list (line, why no test reaches it). Read the fix diff yourself; send the
  reviewer a short follow-up when production code changed, a new mutant is accepted or the list is not empty. A
  leftover the reviewer names a test for is one more fix with one more named rerun; the rest goes into the round's
  final report as known gaps. Then the package is merged.
- The main session invents no rule of its own in a review message (a parsing heuristic, a new guard): name the
  reviewer's finding and the behavior wanted, and let the implementer design it; a rule added this way in the Rust
  round caused the next Blocker.
- A requirement that changes while an implementer works goes into the next review message, unless the package
  cannot be reviewed without it: every extra round costs a verify and a mutation run.

Before the main session decides a behavior change (a "bug" an agent or audit found) or suggests a fix in a review
message, it checks the declared `@Throws`, the interface contract, every caller and the call order: what looks like
a missing catch is often handled one level up. When a review names a heuristic fix, say which exact rule to build.
A test an audit or brief suggests can be vacuous; ask for it to be shown failing with the code broken.

After the last wave, before the final gate, one reviewer reads the round's whole diff for what no package review
could see: problems across packages (one package undoing another's effect, fixtures of two packages that disagree).
Its brief includes the plan's "Interactions" section, each line to be found in the code: the Rust tests round planned
a re-ask of rust-analyzer at quiescent status, no package built it, and only the last real-app check found it.

## Merge (per package, after its review)
`.claude/scripts/merge-package.sh <worktree, branch or agent id> --expect <the package's paths>`, one call per
package. Its header describes the checks and exit codes. In short: it refuses while the worktree has uncommitted or
untracked files or a Gradle build runs in the worktree or the main tree, stops on files outside `--expect`, rebases
when master moved and then compiles the touched modules, runs `test` and `uiTest` of the touched modules and of every
module that depends on them (`dependent-modules.sh`; minutes for a leaf, much longer for `editor-core` or
`test-support`), and fast-forwards master. The worktree stays. `--check-only` stops before the fast-forward (exit 0 =
would merge); `--no-dependents` skips the test stage. Run it with `run_in_background` and wait for its notification:
the stage takes about 4 minutes for a leaf, and `editor-core` has 59 dependents, `test-support` 73, so the Bash tool's
10-minute limit can pass. The stage counts like a UI stage: do not start it while another package's full mutation run
(with UI stage) runs, and never run two merges at once (same displays): the merge and `full-build.sh` take the pool
with `display-pool.sh --holder`, so the second one is refused while the first runs. Before the fast-forward the merge
checks the main tree for a Gradle build once more; don't start `run-app.sh` (it builds the jar there) or `verify.sh` on
`:99` while a merge runs in the background. An agent hunting flakes with load generators
(`yes`, `stress-ng`) makes it time out too: 2 of 4 merges on 2026-12-11 hit a load flake that passed alone, so merge
between its load runs or expect to rerun a failing class alone.
- Exit 1, a check failed: unexpected files, or a compile error after the rebase (the branch is back at its
  pre-rebase head). The fix goes to the implementer, who runs `worktree-check.sh start` again first.
- Exit 4, the tests of the changed modules or their dependents failed (nothing merged, the branch stays rebased): the
  output lists compile errors, failed non-test tasks and each failing class and method with its first exception line.
  Compile, task and test-run failures are never flakes. For test failures rerun those classes alone with `verify.sh`:
  one that does not repeat is a load flake, so run the merge again with `--no-dependents`; one that repeats is a break
  the package causes in another module, which goes to the implementer like exit 1.
- Exit 3, a rebase conflict, already aborted: run `git -C <worktree> rebase master` yourself, resolve (keep both
  sides of lists and imports, drop exact duplicates), `--continue`, compile there (`./gradlew --no-daemon
  <:module>:testClasses -q`), then run the script again. After resolving conflicts in shared code or fixtures,
  compile every commit of the branch, not only the tip, since each commit must compile on its own: check out each
  commit of `git rev-list --reverse master..HEAD`, compile, and read `$?` right after Gradle. Files no compiler checks
  (CSS, Markdown) get `git diff master` read after the resolution: a conflict region that ends inside a block loses
  its closing brace when both sides are kept. Keeping both sides of `docs/architecture.md` also duplicates a module
  row that both branches edited (e.g. the source module of two parallel moves): grep its rows afterwards. Then run
  the script again: its test stage covers a merged stylesheet or fixture that breaks another package's test.

## Real-app check (done criteria for UI work)
A round that changes what the user sees is done only after the main session ran the real app, after each merged
package that changes what the user sees and once more at the end:
- `.claude/scripts/run-app.sh <folder>` in the dark theme (the default), and `--theme light` as well when theme CSS
  or colours changed; screenshots with `import -window root`, looked at with Read; `--stop <pid>` afterwards.
- It builds the jar in the main tree: never run it while the gate or another Gradle build runs there.
- Drive the feature end to end with real data where the sandbox allows it (a real model linked into the throwaway
  home, the null ALSA device: `docs/testing.md`, "Portability", Media playback, and "Running and screenshotting the
  real app"), plus one real-world input beyond the generated fixtures when the feature reads files from outside.
- Drive the cold start too: open the feature's first file right after the app starts, while its servers still load
  (the Rust tests round's ▶ marks were missing only then, and every check that opened a file later passed).
- Keep long outputs (logs, xdotool searches) in scratchpad files and read only what matters.
- The report says what was checked and what was not (macOS-only behavior, Podman, ...).

## Final gate
Once the cross-package review has no Blockers and no agent runs Gradle in the main tree, the main session runs
`.claude/scripts/full-build.sh` in the background (what it runs and checks: its header). Never start it while an
implementer still edits or builds in the main tree: both share `build/`. Nor while an agent's
`mutation-check.sh` runs: a pitest run uses Gradle plus up to 4 worker JVMs, and `full-build.sh` cannot see runs in
other worktrees.

The main session fixes gate failures itself instead of starting another implementer round: rerun the failing class
with `.claude/scripts/verify.sh <Class>`, fix the cause (never by weakening the test), fold the fix into the matching
commit (`fixup!` + autosquash). A fix that touches production code gets a short reviewer pass on that diff; then run
the gate again. Hand back to the implementer only when the failure turns out to be a design problem.
- "Unable to open DISPLAY": a display broke during the run; rerun the script once, which repairs it. If it fails the
  same way again, investigate (`pgrep -a Xvfb`, `xdpyinfo -display :99`).
- A uiTest that dies within a second with a `Build_gradle$DisplayService` cast error: `./gradlew --stop` once no
  other Gradle build runs, then rerun.
- To measure build or test times, delete the `build/test-results` folders and pass `--no-build-cache` (the build
  cache reuses results of worktree runs; `--rerun-tasks` recompiles every module at once and ran the Kotlin daemon
  out of memory);
  `.claude/scripts/test-times.sh` reads the times afterwards.

When the main session fixes something itself:
- Red before green holds for the main session's fixes too. Once a fix is committed, `mutation-check.sh <base> <file>` on
  the touched files replaces the hand break check (it refuses uncommitted files), except for what pitest cannot mutate
  (`.claude/rules/testing.md` lists it, with the time limit for such a check's test).
- Read a hand break check's result as a pass or fail of its own. Spotless reformats code after an edit, so a marker or a
  `sed` restore can stop matching: check the restored line with `grep` before committing.
- Restore a hand break check (the remaining ones) from a copy of the file (`cp` before breaking), never with `git
  checkout -- <file>`: while the fix is uncommitted that throws the fix away too.
- Never pipe `verify.sh` into `tail` in a command chain that commits: the pipe hides the failing exit code.
- Remove debug output in the same edit that added it, and check with `git diff` that none is left.

Only after the gate is green: `merge-package.sh --remove <worktree>` for each package (it refuses unmerged
branches). An agent whose worktree is gone cannot be resumed with SendMessage, so removing it early turns a small
fix into a new agent with a new brief.
A gate fix autosquashed into an already merged package commit rewrites master, so `--remove` then refuses every
branch: check with `git cherry master <branch>` that the only `+` is that amended commit, then `git worktree remove`
and `git branch -D`.

## Parallel packages
- At most three worktree agents at a time. Count every implementer still running, including one applying review
  fixes, before starting the next package.
- Packages are pairwise disjoint on files, except that each package adds its own rows to `docs/index.md` (its ADR,
  its feature page) and its own module and dependency rows to `docs/architecture.md`: deferring them leaves master's
  docs check red between merges. README and cross-cutting rewrites go into a final package.
- New declarations that two parallel packages both need (callback properties, interface members) are declared by one
  owner only; the other uses them as frozen names. Declared in both, they merge without a textual conflict into a
  redeclaration the compile catches.
- Freeze shared constructor signatures up front, and name one owner for shared test fixtures (fakes, harnesses):
  two packages that each extend the same fake can merge without a textual conflict into duplicate members.
- When several packages add entries to the same registry or list (file types, menus, a doc table), the brief names
  each package's anchor ("right after the Bicep rows"), so the inserts don't touch.
- Several packages wiring into one bean (a window contribution) conflict at every merge, constructor and test
  included: freeze the bean's shape up front (a testable `contribute(...)` taking each registration function, one
  parts function per package), so each package adds a line instead of reshaping it (ADR 0206's round: three merges).
- A claim in a plan about how another module behaves (what the preview decodes, which keys a library binds) is
  checked in the code before briefs rest on it; ADR 0206's "the preview does not decode `%`" was wrong and cost a
  check, a docs pass and a cross-package fix.
- Recording an `--accept` for a file the last run did not cover needs a run on it, which is a UI stage when the file
  has UI-only lines: it counts as one for "one UI stage at a time" (an overlapping one crashed another package's JVMs).
- A file that several packages grow and that is near the 600-line limit (`MainWindow`) gets its split planned before
  the wave: each package alone stays under it, and the merge of the last one does not.
- Worktrees (`isolation: "worktree"`) start at the session's first commit, not current master; `worktree-check.sh
  start` brings them onto master.
- Each agent gets its own display and its own scratchpad subfolder, and kills only processes it started.
