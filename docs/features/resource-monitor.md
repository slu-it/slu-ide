# Resource Monitor

**Modules:** `modules/resource-monitor` (package `dev.sluide.resourcemonitor`: the `ResourceMonitor` bean; `sampling`:
the recorder and its history; `processes`: snapshots and stopping; `ui`: the window), `modules/child-processes` (the
label registry `ChildProcessLabels`); the Help menu item is in `ide`'s `WindowHelp`; decision in
[ADR 0202](../adr/0202-resource-monitor.md)

Shows Thoreau's CPU, memory, threads and GC time over the last hours, and the processes it runs right now.

## Opening it
Help → **Resource Monitor** (the first item of the Help menu, no key binding) opens one window for the whole app,
centred at 1100×800 (at most 90 % of the screen); choosing the item again brings it to the front. **Shortcut+W** closes
it. It is a normal window (not always on top), stays open while the project picker shows, and closes when Thoreau quits.
It remembers nothing: it always opens with the 10 m span and its default size.

## Charts
Recorded from the app's start every 2 seconds, in memory only; the last 3 hours are kept. The toggles at the top choose
the span: **10 m**, **30 m**, **1 h** or **3 h**; a span longer than the app has run shows from its start, but at least
the last 5 minutes. The charts follow new samples while the window shows.
- **CPU (% of all cores):** Thoreau, its child processes, and the whole machine, from 0 to 100.
- **Memory (MiB):** heap used, heap committed, non-heap used and resident memory (RSS); the title names the heap's
  maximum, e.g. "Memory (MiB, heap max 4,608)".
- **Threads:** Thoreau's live threads.
- **GC time (% of interval):** the share of each interval the garbage collector took.

A child process counts with its whole CPU time in the sample it first appears in; one that ends between two samples
loses its last 2 seconds.

## Processes
The tree below the charts lists Thoreau's running child processes: direct children at the top, their children nested
under them, all expanded. It refreshes every 2 seconds while the window shows; the selection and the expansion stay.
A process that ended disappears; "No child processes running" shows when there are none.

| Column | Shows |
|---|---|
| Process | The name Thoreau gave it (see below), else the executable |
| Executable | The executable's file name, "?" when the system does not report it |
| Folder | The folder of the terminal, run or language server (the project root's name), empty when none: a terminal opened on a subfolder shows that folder's name, an SBX tab the home folder's |
| PID | The process id |
| Uptime | `h:mm:ss`, `d h:mm:ss` from one day on |
| CPU % | Of one core (like `top`) since the last refresh, empty on the first |
| CPU time | `h:mm:ss`, `d h:mm:ss` from one day on |
| Memory | Resident memory in MiB |

The numeric columns sort as numbers.

**Names:**
- terminal tabs: the tab's name, e.g. "Terminal 1", "Docker Sandbox 1", "SBX";
- runs in an embedded terminal: the background row's title, e.g. "Gradle", "Script: deploy.sh", "Build: Dockerfile";
- language servers: "<name> language server";
- the JShell agent: "JShell";
- the Docker CLI streams: "Docker events", "Docker logs", "Docker stats".

Short-lived helpers (git, ssh-add, espeak-ng for Read Aloud, the file manager) and the children of a terminal's shell
show their executable.

## Stop Process…
The context menu of a row has **Stop Process…** (disabled without a selection). It asks "Stop <name> (PID n) and its
k child processes? Unsaved work in them is lost." (for a process without children: "Stop <name> (PID n)? Unsaved
work in it is lost."), with Stop and Cancel; Cancel is the default. Stop ends the children first, then the process
(SIGTERM); whatever still runs after 5 seconds is killed. The row disappears with the next refresh. What the owner
then does:
- a terminal whose shell was stopped shows "(exited N)" in its tab as usual;
- a stopped language server counts as a crash: a WARNING, a restart after the backoff (a new row with the same label
  and a new PID), and repeated stops count towards the crash limit, after which the server stays failed;
- a stopped "Docker events" makes the Docker tab show the engine as unavailable and retry.

## Privacy
Nothing is written to disk. Command arguments, command lines and environments are never read: they can hold secrets.
Stopping a process logs its executable and pid only.

## Limits
- Only current descendants are listed: a process that detached from Thoreau (a Gradle daemon) is not, even though a
  build started it.
- Linux and macOS only. On macOS the memory values come from `ps` (the chart's resident memory every 6 seconds).
