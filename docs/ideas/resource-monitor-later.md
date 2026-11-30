# Resource Monitor: ideas left for later

What the first version of the [Resource Monitor](../features/resource-monitor.md)
([ADR 0202](../adr/0202-resource-monitor.md)) does not do.

- **Copy table as text.** A context menu item that copies the process tree (indented, tab-separated) for a bug report.
- **Hover values on charts.** The time and the values of the lines under the pointer, in a tooltip or a marker line.
- **Keeping detached processes listed.** A Gradle daemon leaves Thoreau's process tree, so it is not listed. The
  monitor could remember the pids (with start instants) it saw and keep watching them while they run, marked as
  detached; it needs a rule for when to drop one and a way to tell the user's own daemons from Thoreau's.
- **Persisting the history across restarts.** Write the samples to `~/.sluide` and read them back on start; the open
  questions are the size, the retention and whether anyone needs more than the current run.
- **Per-child history charts.** CPU and memory over time for one selected process, from the table's refreshes.
- **Windows support.** No `/proc` and no `ps`: memory from the Windows API or `tasklist`, and stopping by
  `taskkill /T`.
