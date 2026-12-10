# 0210. AsciiDoc engine: AsciidoctorJ in-process

- Status: accepted
- Date: 2026-12-10

## Context
Thoreau gets AsciiDoc support on a par with Markdown (editor, live preview, problems, export). Rendering AsciiDoc
faithfully means Asciidoctor; anything else differs from what readers of the published documents see. The preview
needs more than HTML from a conversion: the source line of each block (scroll sync, jumps), the diagram blocks
(drawn by the existing PlantUML and Mermaid fence renderers), Asciidoctor's warnings with their lines (editor
problems), the anchors (completion, link checks) and the files the includes read (the preview renders again when one
changes). An AsciiDoc document is untrusted input: its includes can name any path or URL. This ADR covers the engine
in the new type module `asciidoc-editor` (package `dev.sluide.editors.asciidoc.engine`); the viewer, editing helpers
and export build on it.

## Decision
- **AsciidoctorJ 3.0.1 in-process**, Asciidoctor 2.0.26 on the JRuby it pulls (9.4.14.0; 9.4.15 measured the same, so
  no override). Rejected:
  - Yupiik's pure-Java AsciiDoc parser: small and fast, but a reimplementation whose output and warnings differ from
    Asciidoctor's; kept as the fallback had the spike failed.
  - Asciidoctor.js in the WebView or in GraalJS: the preview would render in the page, off our line mapping and
    include confinement, and the diagnostics and the export would need a second runtime.
  - The pure-Java AsciidoctorJ 4.0 port: not released. The code uses only `asciidoctorj-api` types, so it can replace
    3.0.1 once it is (`docs/ideas/asciidoc-later.md`).
- **Measured in the spike (P0, 2026-12-09, JDK 25, linux arm64):**
  - The fat jar grows by about 34 MiB (35.9 MB measured: 181.5 → 217.3 MB).
  - `Asciidoctor.Factory.create()` takes 1.0–1.4 s (1.7–1.9 s from the fat jar, unpacking included); the first
    conversion 0.1–0.8 s.
  - Warm: 5 ms for 2 KB, 135 ms for 190 KB, 1.2 s for 2 MB (`LiveCost(10.0, 0.57)` for the live preview).
  - The heap stays flat at 36 MB over 1,000 conversions.
  - One instance converts on 3 threads × 200 conversions with output identical to one thread; a second instance
    would cost about 200 ms more.
- **One engine per app, started on demand.** `AsciidocEngine` (internal, a Spring singleton, closed with the context)
  implements `AsciidocConversions`: `start()` creates the instance once on the daemon thread `asciidoctor-start` (with
  the class loader of the module as context class loader, so JRuby finds its gems in the fat jar), whoever needs it
  first calls it (the first AsciiDoc preview, diagnostics run, link completion for anchors or an image's `imagesdir`, or export), not the app start. `whenReady` starts the engine
  too and runs callbacks on the FX thread once the start ended (a caller that met `EngineNotReady` only registers its
  rerender); `awaitReady(cancelled)` starts it and waits, off the FX thread, and gives false when its thread is
  interrupted. After `close()`, `start` and `whenReady` do nothing (no runtime is built, no callback runs).
  `convert(text, file, root)`
  refuses the FX thread, throws `EngineNotReady` while starting and `IllegalStateException` with the cause after a
  failed start or `close()`. It never fails on the text: any `Throwable` from Asciidoctor (a list nested a few hundred
  levels deep overflows the stack) gives a result whose page says the document could not be rendered and one error
  problem, and the engine converts on.
- **Options:** safe mode SECURE, `sourcemap` on, embedded (not standalone) with `showtitle`, `relfilesuffix=.adoc`
  (cross references open the `.adoc` file), `sectanchors` and `attribute-missing=warn`; the base folder is the file's.
  SECURE means the document cannot read files, set `icons` or a source highlighter, and nothing enables URI reads.
- **Our include processor** (`RootIncludes`) handles every `include::`, so includes work under SECURE: it reads only
  regular files whose real path (links resolved) lies inside the root's real path, resolved against the including
  file's folder. It refuses URLs (any scheme), paths outside the root, links out of it, missing or unreadable files,
  loops (the chain of open includes, starting at the main file), chains deeper than 64 and more than 1,000 includes
  per conversion (fan-out would otherwise grow exponentially within the depth limit), a file over 5 MiB (the
  `$schema` limit of ADR 0200) and what would read more than 16 MiB over all includes of one conversion; a file is
  read with `readNBytes` up to the smaller of the two limits plus one byte, never whole, since the live preview
  converts on every keystroke. A refused include leaves Asciidoctor's own "Unresolved directive in … - include::…[]"
  line in the page and an error on the directive's line ("Include outside the project: …", "Include not found: …",
  "Include loop: …", "URL includes are not read: …", "Include too large: …", "Includes too large in total: …").
  `lines=` and `tag=`/`tags=` (`*`, `**`, `!name`) are applied by the processor as Asciidoctor 2.0.26 applies them
  (`IncludeSelection`, including its quirks); `leveloffset` and `indent` by Asciidoctor. Included files are read at
  every conversion; `included` lists their real paths, and the missing files the includes named inside the root
  (when the real path of the nearest existing folder lies inside the root, never behind a link out of it), so that
  the preview renders again when one is created.
- **Source lines.** The processor pushes an included text with the path `<relative path>@<occurrence id>`, which the
  cursors of its blocks carry; a block from an include, nested or not, maps to the outermost `include::` line, so
  lines never decrease in page order. A tree processor (`LineMarker`) gives every block the role `sluide-line-<line>`
  (0-based in the main file; a prefix an author's own role like `sl-1` does not collide with), and a jsoup post-pass
  on the converting thread turns it into `data-line`. The `<h1>` gets the
  line of `= Title`, found by skipping what Asciidoctor's header parser skips (the API has no line for the title).
  Asciidoctor writes no role on table cells, `dt` and `dd`, so they carry none. The post-pass also moves
  `<col style="width: X%">` to `width="X%"`, which the preview's sanitiser keeps.
- **Diagrams.** A second tree processor (`DiagramMarker`) replaces each listing or literal block with the style
  `plantuml`, `puml` or `mermaid`, or `source` with one of them as language, by a passthrough
  `<pre data-asciidoc-diagram="<language>" data-line="<line>">` with the escaped code, and records a `DiagramBlock`
  (language, code, line, first content line). The line is the opening delimiter's, the first content line the one
  after it; a paragraph form (`[source,mermaid]` above the code, an indented literal) starts on its own line, so both
  are that line, and an included diagram has the `include::` line as both (a diagram tool's error line is shifted by
  the first content line). Whether a block opened with a delimiter is read from its cursor's line with Asciidoctor's
  delimiter rule for listings and literals (`--`, four or more `-` or `.`, a three-backtick fence): the API keeps no
  flag for it. The preview and the export draw them with the `FenceRenderer`s.
- **Problems.** A `LogHandler` on the instance hands each record to the conversion of the logging thread (a
  `ThreadLocal` context; extensions and handlers run on the converting thread). Warnings and errors become problems,
  and the INFO "possible invalid reference" a warning. A record's line comes from its cursor (an included file's
  cursor maps to the include line); records without a cursor are found by their text: a missing attribute at the
  first `{name}`, an invalid reference at the first `xref:target[` or `<<target>>`/`<<target,`, in the main file or
  else an included text (then the include line); else no line. The same
  message on the same line is reported once.
- **Anchors** come from the same conversion's catalog: a block or section id gets its node's line (its first line,
  below a `[[id]]` line), an inline anchor (`[[id]]`, `anchor:id[]`, `[#id]`) the line its text is found on, in the
  main file or an included text (then the include line).
- **Logging OFF.** AsciidoctorJ logs every record to the JUL logger `asciidoctor`, which would put each warning of
  each live conversion in the app's log. `logback-spring.xml` sets it to OFF; the `LogHandler` still gets every
  record.
- **Fat jar and JVM flags.** JRuby loads the gem from the asciidoctorj jar as a file, which a jar nested in the fat
  jar is not: `bootJar` has `requiresUnpack("**/asciidoctorj-*.jar")` (the JRuby jars may stay nested). The fat jar's
  manifest has `Enable-Native-Access: ALL-UNNAMED` (jffi loads its native stub); the jpackage launcher gets
  `--enable-native-access=ALL-UNNAMED` and `--sun-misc-unsafe-memory-access=allow` (JRuby calls `sun.misc.Unsafe`;
  that warning has no manifest form). jdeps' module list covers JRuby: a runtime of only those modules plus the fixed
  extras converted from the fat jar.
- **Stylesheet.** Asciidoctor's default stylesheet (MIT) is read from the gem inside the asciidoctorj jar
  (`asciidoctorStylesheet()`, the one place that names the gem's version), not vendored.

## The preview (amendment 2026-12-10)
How `AsciidocPreview` uses the engine ([asciidoc-preview.md](../features/asciidoc-preview.md)):
- `attach` calls `start()`; the viewer's own preview, which never shows, does not. `build` (on `preview-build`)
  never waits: `EngineNotReady` gives a "Starting Asciidoctor…" page (another frame, so the document's page loads
  whole) and, once per preview, `whenReady { rerender() }`; an `IllegalStateException` gives "Asciidoctor could not
  start: <the cause's message>" and registers nothing. `detach` drops `rerender`, so a late callback does nothing.
- After each build, the folders of `included` are looked up on the build thread (`IncludeFolders`, against the root's
  real path) and handed to the FX thread (`runLater`), where `IncludeWatch` watches each once through the app's
  `FileWatcher`, renders again when one of the files (or the folder itself: lost events or gone) is reported, and
  releases the folders the latest build no longer needs. A folder reported itself is subscribed again while it
  exists, the new watch before the old handle closes: the `FileWatcher` drops a gone folder's key, also when the
  folder was created again within its quiet period (a branch switch), and a new `watch` registers it anew. One that is
  gone is released, so that the next build watches it again. A missing folder is watched through the nearest one above
  it that exists, never above the root (for a missing file, `included` names a path below an existing folder inside
  the root); the creation of the first missing folder is a change. `detach` and `wipe` release all; the set of a build
  that began before the latest `wipe` or the `detach` is dropped.
- Each `pre[data-asciidoc-diagram]` takes the next `DiagramBlock` in page order (a look-alike written by hand in a
  passthrough after the last one stays code), as `FenceBlock(language, code, line, firstContentLine + 1, "Line")`.
- The page loads nothing remote: images that the sanitiser did not embed lose their `src`, and the stylesheet loses
  its `@import`s and remote `url()`s (the gem's one import of Google's fonts is commented out in 2.0.26 already).

## The export (amendment 2026-12-10)
`AsciidocHtmlExport` ([asciidoc-export.md](../features/asciidoc-export.md)) writes the page `name.html`:
- It converts on the export thread (`awaitReady { false }` first; an engine that did not start is an `IOException`),
  in the root of the preview's last build, so that includes resolve as in the page the user sees.
- Remote images are downloaded at export time through `editor-preview`'s `embedRemoteImages` and `HttpImageFetcher`
  (10 MiB, 30 s), as the Markdown export does (ADR 0058). Clicking Export is the explicit action that `docs/safety.md`
  asks for, so this is no exception to "nothing is fetched in the background". The preview still loads nothing remote.
- `AsciidocResult` gains `stylesheet` and `stylesdir`, read from the document's attributes after the conversion (so
  also when set in an include). SECURE keeps both (measured with the real engine: `:stylesheet: x.css` gives `x.css`,
  `stylesdir` is `.` when unset, an unset stylesheet is null, `:stylesheet!:` too). The export inlines the file only
  when its real path, resolved like Asciidoctor (`stylesdir` against the document's folder), lies inside the root's
  real path, after the lexical check that comes first (as in `RootIncludes`) and for regular files only; the inlined
  styles lose their remote parts. The document is untrusted and must not copy files of the machine into a page.
- `AsciidocResult` also has `imagesdir`, the document's `:imagesdir:` as written (null when unset); the link completion
  and checks resolve `image:` targets against it (ADR 0212).

## Consequences
- AsciiDoc looks as Asciidoctor renders it, includes and all, with lines, diagrams, problems and anchors from one
  conversion; the views stay free of JRuby (`AsciidocConversions`, `FakeAsciidocConversions` in the tests).
- Known limits:
  - The fat jar unpacks the asciidoctorj jar into a `*-spring-boot-libs-*` folder in the temp folder at each launch;
    an empty one stays per launch, more after `kill -9`.
  - A diagram block's title and id are dropped; diagram blocks inside table cells stay listings.
  - Table cells, `dt` and `dd` carry no `data-line`; an anchor id written through an attribute (`anchor:{name}[]`)
    is not in Asciidoctor's catalog, so not in `anchors`; a title that comes from an include has no line.
  - A confidential text converted by JRuby stays in its heap until garbage collection; its string pools cannot be
    scrubbed as jsoup's can.
  - SECURE: no font icons (admonitions show text labels) and no highlighter of the document's choice; the preview
    highlights `[source,x]` blocks itself.
  - A 2 MB document takes about 1.2 s per conversion.
- After an asciidoctorj bump, run the module's tests: they pin the include selection, the lines, the warning texts
  the problem lines are searched by, and the gem path of the stylesheet.
- Add the ADR to [../index.md](../index.md).
