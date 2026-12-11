# 0054. Keep source files small: split by responsibility

- Status: accepted; amended 2026-12-11 (files near the limit)
- Date: 2026-10-18

## Context
Two classes had grown to about 2000 lines each: `GitLogView` (2248) and `GitCli` (1980). Large classes mix
responsibilities, and they cost every agent session context: agents read them again and again, mostly in ranges, yet
whole. Measured over 194 session transcripts, these two files made up a third of all Kotlin lines read (18 % and
15 %). The next ones were far smaller (`PreviewFileViewer` 5 %, `EditorArea` 3 %).
The "Grep, then read a range" rule in `CLAUDE.md` eases the cost but does not remove it: almost every git task goes
through both files.

## Decision
- **Soft limit.** Production files aim for under about 500 lines. A file over 600 lines is split by responsibility the
  next time it is changed substantially. `.claude/scripts/check-file-sizes.sh` lists the candidates. It only reports:
  it is not a build failure, because a forced split can read worse than a long, cohesive file. Long test classes
  with many cases of one subject are fine.
- **Split a class into files of one responsibility each, without changing behaviour or callers.** One commit per
  extracted part, verbatim where possible.
- **`GitCli`: a process core plus read files by area.**
  - **The core stays in `GitCli.kt`:** the environment ([ADR 0052](0052-hardening-how-git-is-started.md)),
    `available` ([ADR 0013](0013-git-status.md)), the fsmonitor guard, `run`/`runBytes`/`execute`, and the writes
    ([ADR 0041](0041-git-write-operations.md)).
  - **The typed reads become `internal` extension functions of `GitCli`:** `GitCliStatus.kt`, `GitCliLog.kt`,
    `GitCliObjects.kt`, `GitCliRefs.kt`, `GitCliConfig.kt` and `GitCliIndex.kt`.
  - **Package-level helpers:** `GitEnvironment.kt`, `GitProcess.kt`, `GitArguments.kt` and `GitWriteOutput.kt`.
  - **Callers and tests keep calling `git.xxx(...)`.**
  - Rejected: separate reader classes (`GitLogReads(cli)`, …), which would change every wrapper's constructor, the
    Spring wiring and the tests for no gain in behaviour.
- **`GitLogView`: a coordinator plus components.**
  - **The view keeps construction, layout, wiring and the lifecycle,** and stays the only window-scoped bean with an
    unchanged API.
  - **Its parts become `internal` classes in `dev.sluide.gitlog`:**
    `HeaderStatus`, `AreaTabs`, `CommitTable`, `CommitNavigation`, `RefActions`, `CompareBar`, `PendingBar`,
    `CommitDiffs` and `FilterSources`.
  - **They follow the package idiom:**
    - each class is the JavaFX node, or owns it;
    - dependencies, queries and fixed collaborators (e.g. `HeaderStatus`'s `tell`) come in through the constructor;
    - actions that go out to the view's own callbacks, which `MainWindow` may set later, are `var` callbacks that
      the view sets and forwards (`{ onShowDiff(it) }`);
    - nodes the tests need are `internal val`.
  - **Tests reach them through the view's member** (`view.compareBar.headOnlyToggle`), not through forwarding
    properties.

## Consequences
- An agent working on, say, the log query reads `GitCliLog.kt` (about 200 lines) instead of ranges of a 2000-line
  file. `GitCli`'s ADRs keep their names (`GitCli.environment`, `GitCli.write`, `GitCli.configEntries`).
- `run`, `runBytes`, `execute` and `Execution` are `internal` instead of `private`, so the read files can use them.
- Open: the result types `GitCli` returns still live in its wrappers' files (`GitResult` in `GitBranches.kt`,
  `GitInProgress` in `GitCommits.kt`, …); moving them next to the core would make the layering clean.
- Next candidates, by size and read volume: `GitCommits.kt`, `PreviewFileView.kt`, `RefOperations.kt`.
- The split files have since moved into sub-packages of their modules (`git.cli`, the packages of `dev.sluide.gitlog`),
  [ADR 0055](0055-sub-packages-within-modules.md).
- Added to [../index.md](../index.md).

## Amendment 2026-12-11: files near the limit
### Context
"Split the next time it is changed substantially" let files settle just under the limit: by 2026-12-11 ten production
files had 582-600 lines (`EpubFileView` 600, `GitLogView` and `EditorArea` 599, `CodeView` 598, …). Rounds squeezed
their changes in or deferred the split ("split before adding"), and each next change paid for it.
### Decision
- `check-file-sizes.sh` also lists the files over 550 lines as near the limit (`check-file-sizes.sh [limit [near]]`).
- A package that adds to a near file splits it first, as its own commits, or the plan gives the split its own package
  before the wave (delegate skill, "Parallel packages").
- The ten files at 582-600 lines were split in one round right after this amendment. `GitStatusService` gave
  `GitStatusLog`, `GitStatusTypes`, `GitStatusQueries` and `GitFolderWatches`; `GitCommits` its `GitCommitOverwrites`;
  `GitLogPages` its value types (`GitLogState`, `LogComparison`, `GitLogRow`) and `GitLogPageReads`; `GitLogView` its
  `GitLogPanes` (tests reach the panes through `view.panes`). The public methods stayed on the first class and forward.
### Consequences
- About 20 files were listed as near when this amendment was written, 12 after the ten splits; most are cohesive and
  stay until a change reaches them.
- `EditorArea`, `CodeView` and `PreviewFileView` were split with the `GitCli` idiom: what the extracted part needs
  went from `private` to `internal`, its functions became `internal` extension functions in `EditorArea{Diffs,Opening,
  Watching,Saving}.kt`, `CodeView{DiskChanges,Banners,TextReplacement}.kt` and `PreviewFileView{Page,Stop,Wiring}.kt`.
  Public members stayed where callers find them.
- `MainWindow` and `FileExplorerView` followed (same day). `MainWindow` gave `WindowExplorerActions` (the explorer's
  context-menu actions, with the Run, Read Aloud, Compare and Convert parts), `WindowLifecycle` (the subscriptions to
  git status, trust and folder, and the close confirmation, wired from `show`) and the extension function
  `registerCodeEditors` (`WindowCodeEditors.kt`); `show` still calls them in the order that matters. `FileExplorerView`
  gave its key and context menu hosts to `ExplorerHosts.kt`. What is left of both is the API hooks with their KDoc, the
  test seams, construction and wiring.
- `EpubFileView` followed: its loading and page building (`startLoad`, `showChapter`, `restyle`, …) became `internal`
  extension functions in `EpubFileViewLoading.kt`; the state they work on went from `private` to `internal` (about 35
  members, 15 of them `var`s). That shape stayed because the loading state is shared with navigation, the hooks and
  `dispose`, so a class owning it would be a rewrite of the stale-result guards (`loadGeneration`, `pageGeneration`).
