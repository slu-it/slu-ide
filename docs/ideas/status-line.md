# Status line: ideas left for later

ADR 0213 gave every text editor a status line ([status-line.md](../features/status-line.md)). Left out when the round
was planned:
- **Reading time:** the old Markdown "N min" was a silent reading time at 200 words per minute and was removed by
  decision; it could come back as a status line item.
- **Under the whole run view:** the source side of the run views (shell, JShell, Gradle, Compose, Dockerfile) has its
  line under the source. Placed under the whole `SourceSplit` view, it would also show in Output-only.
- **Indentation:** an item for tabs or spaces and the width.
- **Language:** an item naming the file's language, with a way to change it.
- **One byte-size helper:** the copies differ in base and unit label: `ImageFileViewer.humanSize` (image-editor),
  `ResponseFormatter.size` (http-client), `JavaSettingsPageModel.humanSize` (java-editor), `StatusText` (find-in-files),
  `MediaInfo.humanSize` (media, 1024, `KB`), `Formatting.humanSize` (docker, 1000, `kB`) and `GitCommandLog.size` (git,
  1024, `KB`). They could share the status line's decimal size formatter in editor-core, with the base and label
  chosen once.
- **Not planned:** a listening time for Read Aloud in the status line. The user dropped time estimates, and Kokoro's
  speaking rate is unmeasured (it would be that rate times the remembered speed).
