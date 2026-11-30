# 0202. Resource Monitor

- Status: accepted; amends [0086](0086-embedded-command-terminals.md) (an embedded terminal's shell is labelled with
  its run's title)
- Date: 2026-11-30

## Context
Thoreau's load over time, and which processes it keeps alive (terminals, Docker Sandbox sessions, Gradle builds,
language servers), was visible only through a diagnostics capture ([ADR 0127](0127-in-process-diagnostics.md)): ten
seconds of samples, written to disk, read as text. A user who wonders why the machine is busy, or whether a closed
terminal left a process behind, needs a live view of the last hours and of the running children, without a capture.

## Decision
**A separate window for the whole app, opened from the Help menu.** Help → Resource Monitor (the first item, no key
binding, like the tools) opens one window for the app: an own `Stage` without owner, not always on top, centred at
1100×800 (at most 90 % of the screen), remembering nothing; choosing the item again brings it to the front. Shortcut+W
closes it. It does not keep the app alive and stays open while the project picker shows; `ResourceMonitor.stop()` closes
it when the app stops. The `ResourceMonitor` bean in `modules/resource-monitor` owns the recorder and the window;
`ide`'s `WindowHelp` gets `ResourceMonitor::show` as a callback.

**An in-memory history of 3 hours at 2 s, from the app's start.** `ResourceRecorder` takes a `JvmSample` every 2 s on a
`NamedThreads` thread into `SampleHistory`, which drops what is older than 3 hours; nothing is persisted. The window
shows four line charts over a span of 10 m, 30 m, 1 h or 3 h (toggles, 10 m on open, not remembered); a span longer than
the history shows from the first sample, but at least the last 5 minutes (time labels are `HH:mm`). Each line is
downsampled to at most 600 points by the largest value per bucket, so a spike survives a 3 h span. The charts and their
sources:
1. **CPU, % of all cores (0–100):** Thoreau (process CPU time delta per interval and core count), child processes and
   the machine (`OperatingSystemMXBean.cpuLoad`).
2. **Memory, MiB:** heap used and committed, non-heap used (`MemoryMXBean`), and the resident set: Linux reads `VmRSS`
   from `/proc/self/status` every sample, macOS runs `ps -o rss= -p <pid>` every third sample (6 s, the value is held
   in between), with an argument list and a timeout, never interactive. The heap's maximum is in the chart's title
   ("Memory (MiB, heap max 4,608)", from the latest sample), not a line: at several GB it squashed the other lines
   into the bottom tenth of the chart.
3. **Threads:** the live thread count (`ThreadMXBean`).
4. **GC time, % of interval:** the summed `GarbageCollectorMXBean.collectionTime` deltas per interval.

**The children's CPU rule.** The child processes' CPU is the summed `ProcessHandle.Info.totalCpuDuration` deltas of
the current descendants, keyed by pid and start instant: a process new since the last sample counts with its whole
CPU time, and a process that ended between two samples loses its last interval (an accepted undercount).

**Processes from the OS tree, labelled by a registry.** The process table lists `ProcessHandle.current().descendants()`
as a tree: direct children at the top level, their descendants nested, all expanded, refreshed every 2 s while the
window shows (on its own thread; one snapshotter per window, as its CPU % compare with its previous snapshot). Only
current descendants are listed: a process that left the tree (a detached Gradle daemon, re-parented to init or
launchd) is not. The monitor's own `ps` runs are left out by their pids. Names come from the app-wide registry
`ChildProcessLabels` (`modules/child-processes`), keyed by pid and start instant, in which the starters register:
terminal tabs by their tab name (with the folder's name), embedded runs by `RunJob.processLabel` (the background
row's title, never arguments: "Gradle", "Script: deploy.sh", "Build: Dockerfile"), language servers as "<name>
language server", the JShell agent as "JShell", the Docker CLI streams as "Docker <verb>". An unregistered process
shows its executable's basename. Arguments, command lines and environments are never read for display or logging,
since they can hold secrets. Rows are reconciled by pid and start instant (`ProcessTreeModel`), so the selection and
expansion survive a refresh.

**Stop Process…** (the row's context menu) asks first, naming the process, its pid and its number of descendants,
with Cancel as the default button with the focus ([safety](../safety.md), destructive actions). `ProcessStopper`
then sends SIGTERM (`destroy()`) to the descendants, deepest first, and to the process; whatever still runs after
5 s, checked by pid and start instant, gets `destroyForcibly()`, logged at INFO with executable and pid only. It runs
off the FX thread; the row vanishes with the next refresh.

**Rejected:**
- *A tab per project window:* the monitor is about the whole app, and one tab per window would show the same data
  several times and take room in the editor area.
- *Discovery from the registry only:* misses every process nobody registered (git, short-lived helpers, the children
  of a terminal's shell), which are exactly the ones a user wonders about.
- *Showing command lines:* they can carry tokens and passwords; the executable's name and the app's label say enough.
- *Keeping detached processes listed once seen:* needs a list of pids to watch outside the tree and a rule for when to
  drop them; left for later (`docs/ideas/resource-monitor-later.md`).
- *Persisting the history across restarts:* a file of samples the user never asked for; a capture covers the
  "what happened" case.

## Consequences
- The recorder runs from start to stop (one sample every 2 s, a few thousand samples in memory); the process
  snapshots and the window's listener cost only while the window shows.
- Every module that starts a long-lived process should register a label; an unregistered one still shows, with its
  executable only.
- Gradle daemons, which detach, are not listed; neither is anything else that leaves the tree.
- Stopping a process is seen by its owner as the process ending on its own: a terminal shows "(exited N)" (ADR 0180);
  a language server counts it as a crash (`ServerLifecycle`: a WARNING, a restart after the backoff with a new PID
  under the same label, and repeated stops count towards the crash limit, after which the server stays failed);
  stopping "Docker events" turns the Docker tab's engine state to unavailable and it retries (`DockerSession`).
- Linux and macOS only (`/proc`, `ps`). CI runs the unit tests on macOS too, but not the UI tests (only
  `.github/workflows/macos-ui-tests.yml` does, when started by hand); the macOS `ps` paths for memory,
  `ProcessHandle.Info`'s values for children (CPU time, command) and the window itself were not checked by hand on
  macOS.
- Add the ADR to [../index.md](../index.md). Feature page: [resource-monitor.md](../features/resource-monitor.md).
