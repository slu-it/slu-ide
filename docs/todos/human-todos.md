# Human todos

Checks only you can do, collected from the finished feature rounds: the sandbox the agents work in is Linux without a
sound card, a second screen, a real `sbx`, D-Bus or access to some hosts, so most of this needs your Mac (some your
Windows machine). Tick each box (`- [x]`) once you verified it. When something is wrong, write a note under the item
(what you did, what you saw) and tell Claude: it turns the notes into bug fixes. Ask Claude to tidy up and it removes
the ticked items (and sections that are empty). Items starting with "Decide:" wait for your decision, not for a check.
Sections are newest first; Linux checks of every round already passed and are left out.

## Thoreau's own OS notifications (macOS and Linux)

2026-12-30, [ADR 0221](../adr/0221-native-os-notifications.md). Thoreau MCP's `notify` now posts the macOS
notification from Thoreau itself (`UNUserNotificationCenter`), no longer through Script Editor, and a click brings the
window forward and selects the session's tab ([thoreau-mcp](../features/thoreau-mcp.md)). Nothing of the macOS path
could run here: its native library is built and tested in CI's macOS job, the rest needs `Thoreau.app` (a release, or a local
`./gradlew :ide:jpackageDmg`). For each check, put Thoreau in the background and ask the agent of a sandbox session to
notify you. Log lines are in `~/.sluide/logs`.

- [ ] The first notification brings up macOS's permission prompt, naming Thoreau; after Allow it shows with Thoreau's
  name and icon, and without a sound.
- [ ] After Allow at that first prompt Thoreau keeps running (it crashed right there before the native library, ADR
  0221 amendment of 2026-12-30), and the notification shows.
- [ ] Clicking it brings Thoreau's window to the front with the focus, de-iconified if it was minimized, and selects
  the session's tab. With two project windows, the window that got the notify comes forward. A click after closing
  the session's tab only brings the window.
- [ ] Ask two sessions to notify before answering the first prompt, then Allow: both notifications show, and no "not
  allowed" line is logged.
- [ ] With another Thoreau window focused (Thoreau active), the notification still shows as a banner and stays in
  Notification Center.
- [ ] macOS accepts the ad-hoc signed app: no "macOS refused them" line in the log. If there is one, note its domain
  and code here.
- [ ] After Don't Allow (System Settings → Notifications → Thoreau), nothing shows and "No OS notifications: they are
  not allowed for Thoreau" is logged once; allowing it again there makes the next one show.
- [ ] Started from the plain jar, nothing shows and "Thoreau does not run from its app bundle" is logged once.
- [ ] CI's macOS job builds `libsluidenotifications.dylib` and passes `UserNotificationsTest` (the native library's
  tests, which no Linux run can execute).

## Thoreau MCP: agents in Docker Sandbox sessions use the IDE

2026-12-29, [ADR 0220](../adr/0220-thoreau-mcp.md). The agent of a sandbox session can open files, hand over scratches
and notify you ([thoreau-mcp](../features/thoreau-mcp.md)). The UI tests ran on Linux aarch64 with a stand-in `sbx`
that only records its arguments. A real-app check there on 2026-12-29 ran real Claude Code 2.1.358 behind a stand-in
`sbx`: `/mcp` listed `thoreau` with 3 tools, `open_file` showed the range on the far side without moving the focus,
`create_scratch` wrote into `from-agents`, `notify` showed the row and the amber dot on a covered tab, and Show worked.
What remains is the real `sbx` (policy rule, proxy, `host.docker.internal`), the Environment session and macOS.
On 2026-12-30 you ran this repository's Environment session from a release on macOS: the agent's `open_file`,
`create_scratch` and `notify` all worked, and the notification came (from Script Editor, which ADR 0221 replaces).

- [ ] A real `sbx run claude .` session started from Thoreau lists `thoreau` in `/mcp`, and asking the agent to show a
  file opens it (`open_file`) beside the session's tab.
- [ ] The global policy rule gets added, and starting more sessions adds no duplicate rules (`sbx policy ls`).
- [x] The connection works although macOS prefers `::1` for `localhost`: the server listens on `127.0.0.1` only.
- [x] An Environment session with `sbxenv.yaml` (this repository's) gets the arguments and still starts its kits.
- [x] With Thoreau in the background, asking the agent to notify you shows a macOS notification (allow it if asked).
- [x] The Claude Code in the sandbox is 2.1.274 or later (`claude --version`).
- [ ] The amber dot on the session's tab and the notice row look right in light and dark.

## Maximized images and diagrams (Markdown and AsciiDoc previews)

2026-12-23, [ADR 0219](../adr/0219-maximized-figures.md). Pointing at an image or diagram in the preview shows a
Maximize icon; a click opens it over the preview with zoom, drag to pan, previous / next and Copy Image, and it follows
the document ([maximized-figures](../features/maximized-figures.md)). Checked on Linux aarch64 with a software-rendered
display; nothing on macOS.

- [ ] **Save your work first.** Open a Markdown file in Preview, click nothing, and press Cmd+C, then Ctrl+C: Thoreau
  keeps running, and the clipboard keeps what it had. On Linux Ctrl+C there used to end the whole app (a bug of JavaFX's
  WebView, fixed 2026-12-23). The same in an image file and an ebook.
- [ ] Select text in a Markdown preview, an ebook and a cell filter of a CSV preview: Cmd+C copies it. In an image file
  Cmd+A, then Cmd+C copies the image.
- [ ] The icon on hover feels right: it appears at once, does not flicker while you scroll with the trackpad, and is not
  in the way.
- [ ] In the maximized view pinch zooms at the pointer, and two fingers pan in all directions.
- [ ] Dragging a large diagram at 100% is smooth, diagonally too, and leaves no old pixels behind.
- [ ] Text and lines are sharp on the Retina display, fitted and at 100%, and after moving the window to another screen.
- [ ] Copy Image, pasted into Preview, Slack or Pages: a diagram comes at 200% on the preview's background, a PNG at its
  original size, a transparent PNG still transparent.
- [ ] Double-click the icon of an image at the very top right of the preview: it opens fitted and stays open.
- [ ] A link dragged from the browser onto a maximized figure opens and the figure stays; then a second, different one
  opens that one. A file dragged from Finder opens or does nothing.

## Python: running tests and scripts (gutter ▶, Run Tests)

2026-12-22, [ADR 0218](../adr/0218-python-tests-through-pytest.md). Python tests run through pytest in the project's
virtual environment, from the ▶ and the menu of a `.py` file and from the explorer's **Run Tests**; a script's ▶ runs it
in a reused terminal tab ([python](../features/python.md), [tests](../features/tests.md)). Checked on Linux aarch64 with
bash, uv 0.13.8, Python 3.8 and 3.13 and pytest 7.0 to 9.2; nothing on macOS.

- [ ] With zsh as your login shell and a `.zshrc` that prints something or changes `PYTHONPATH`: a run fills the results
  tree as usual; the greeting shows at the start of the log only.
- [ ] A uv project and one with a Homebrew or python.org python in its `.venv`: Run Tests uses the environment's python
  (the log's `platform darwin -- Python …` line).
- [ ] **Use python3** in a project without an environment takes the `python3` your terminal takes (Homebrew's, not
  `/usr/bin/python3`).
- [ ] A project under `/tmp` or behind another link: ▶ and Run Tests work, a failure's `tests/test_a.py:12` link and a
  double-click on a test open the file in the tab that is already open, Rerun Failed runs only the failed tests.
- [ ] Rerun Failed after you removed one of the failed parameter cases: the run starts again without the cases, in the
  same Tests tab (the runner replaces its own process, checked on Linux only).
- [ ] Stop during a long test ends it: Activity Monitor shows no python of the run left.
- [ ] Decide: the results tree lists classes and parametrized tests above the plain tests of a file (as Rust's modules);
  should Python follow the order of the source instead?

## Rust: running tests (Tests tab, gutter ▶, Run Tests)

2026-12-20, [ADR 0217](../adr/0217-test-runs-and-rust-tests.md). Tests run from the gutter ▶ and the editor menu of a
`.rs` file (from rust-analyzer's runnables) and from the explorer's **Run Tests** on a Rust file or a folder of a Cargo
package or workspace; results show in a Tests tab on the other side, and a binary's ▶ runs `cargo run` in a reused
terminal tab ([tests](../features/tests.md), [rust](../features/rust.md)). Checked on Linux aarch64 with bash and zsh,
rustup's stable cargo and rust-analyzer 0.3.3146; nothing on macOS.

- [ ] With zsh as your login shell and a `.zshrc` that prints something (a greeting, `nvm` output): Run Tests on a
  package shows only cargo's output in the Tests tab's log, and the results tree is filled as usual (runs go through
  the login shell in a pty).
- [ ] With cargo from Homebrew instead of rustup: Run Tests and the ▶ use the same cargo as the Cargo view (if not,
  set Settings → Languages → Rust → cargo path).
- [ ] A project under `/tmp` or another folder behind a link (on macOS `/tmp` is `/private/tmp`): the ▶ marks
  show, a failed test's `src/lib.rs:12:5` link opens the file, double-click on a test opens it at its `fn`, and
  Save and Test saves the editor's file (cargo prints real paths, Thoreau maps them back to the window's).
- [ ] Open a `.rs` file right after starting Thoreau: its ▶ marks appear once rust-analyzer has loaded, without
  typing anything.
- [ ] A test that reads stdin (`std::io::stdin().read_line(&mut s)`) does not hang the run: Thoreau types one Ctrl+D
  into the run's terminal. macOS may echo it as `^D` at the start of the run's log (ADR 0217, read from the BSD tty
  code, not measured): note whether it shows.
- [ ] ▶ on a `fn main` runs it in a "Run <name>" terminal tab; a second ▶ while it runs asks "Run <name> is still
  running. Stop it and run again?", and Stop and Run restarts it in the same tab.
- [ ] Stop in the Tests tab during a long test ends it: Activity Monitor shows no test binary left.

## Rust: rust-analyzer, Cargo view, crate version hints

2026-12-12, [ADR 0215](../adr/0215-rust-via-rust-analyzer.md), [ADR 0216](../adr/0216-cargo-view-and-crate-version-hints.md).
`.rs` files get code intelligence from rust-analyzer (downloaded on click), `Cargo.toml` opens in a Cargo view with
packages, targets and runs, and Check Crate Versions marks outdated dependencies
([rust](../features/rust.md), [cargo](../features/cargo.md)). Checked on Linux aarch64 with rustup's stable cargo and
the real crates.io index; nothing on macOS.

- [ ] Install Rust with rustup (`curl … | sh`, or the Cargo view's **Install Rust…**), then start Thoreau from the
  Dock, not a terminal: a Rust project still finds cargo (the GUI's `PATH` lacks `~/.cargo/bin`; Thoreau asks the
  login shell, then looks in `~/.cargo/bin`). The status line shows `Cargo <name>`, not the "Rust toolchain not
  found" notice.
- [ ] With Homebrew instead (`brew install rustup` and `rustup-init`, or `brew install rust`): the same, and the
  Cargo view's runs start the same cargo the tree loaded with (if not, set Settings → Languages → Rust → cargo path).
- [ ] Settings → Languages → Rust → Install downloads rust-analyzer (`mac-aarch64` asset): it starts without a
  Gatekeeper prompt or "cannot be opened" message; hover, go to definition into std and into a crate (read-only
  banner), and a type error underlined while typing all work.
- [ ] Rename a function used in two files (Shift+F6): both files change.
- [ ] Settings → Languages → Rust → check command **clippy**: after a save, clippy's warnings show in the editor;
  **off** removes the save-time check's marks.
- [ ] In the Cargo view, double-click a bin target: it runs in the run pane; Stop asks with Cancel focused, and
  Return keeps the run going.
- [ ] Without network (Wi-Fi off), **Check Crate Versions** shows "Could not reach index.crates.io." once, owned by
  the window; with network, `itoa = "0.4"` gets a blue mark and Option+Return offers "Update to …".
- [ ] Recreate a sandbox from the changed `.sbx-kit/thoreau-dev` kit: `cargo --version` and `rustup component list
  --installed` (rust-src, clippy, rustfmt) work for `agent` without a manual install.

## Clickable task boxes in previews

2026-12-11, [ADR 0214](../adr/0214-clickable-task-boxes.md). A click on a task box in the Markdown or AsciiDoc preview
flips it in the source ([previews](../features/previews.md#task-boxes-previewtaskbox)). Checked on Linux with the
mouse; the pointer cursor only as computed style, and macOS input not at all.

- [ ] Open a Markdown file with `- [ ] a` items in Split: hovering a box in the preview shows the hand cursor; a click
  flips `[ ]`/`[x]` in the source, and Cmd+Z right after it undoes the flip (the focus stayed in the source).
- [ ] Ctrl+click on a box (the Mac's right-click) opens the preview's context menu and flips nothing; so does a
  two-finger trackpad click.
- [ ] A one-finger trackpad tap on a box (tap to click on) flips it like a click; a quick double-tap flips it twice.
- [ ] The same in an AsciiDoc file with `* [ ] a` items: the boxes look like checkboxes on the light page, a click
  flips the box, `[*]` counts as checked.

## Reflection round: splits and race fixes

2026-12-11, no new feature. Ten large files split ([ADR 0054](../adr/0054-keep-source-files-small.md)) and four races
found by hunting flaky tests fixed. The macOS JDK polls for file changes (every 2 s) instead of using the
Linux events the fixes were tested with, so these are worth one look on the Mac.

- [ ] Rename a folder in the explorer, then create a file inside it from Finder or a terminal right away: the file
  shows in the tree within a few seconds.
- [ ] Delete a folder from the project in Finder and create it again with a file in it, then press Refresh in the
  explorer: the folder and the file show.
- [ ] Open a text file, then change it twice in quick succession from a terminal (`echo a > f; echo b > f`): the editor
  ends up showing `b`.
- [ ] Open a PDF with a long outline (a book), type a late page number into the page field: the outline scrolls to its
  entry once and stays where you scroll it afterwards.
- [ ] Open an EPUB, go to a later chapter, rename the book in the explorer, close it and open it again: it reopens at
  the same chapter.
- [ ] Decide: an HTML page that uses synchronous `XMLHttpRequest` with Scripts on can freeze the HTML preview and stop
  timers in every web view (a JavaFX 27 bug, recorded as a known limitation in
  [previews](../features/previews.md)). Leave it as a documented limit, or ask for a workaround (for example a notice
  when a page's script makes a synchronous request)?

## Status line of text editors

ADR [0213](../adr/0213-status-line-of-text-editors.md), 2026-12-11. Feature page [status-line](../features/status-line.md).

- [ ] Open a `.kt`, a `.md` and a `.txt` file: the status line's text, fonts and spacing look right on Retina (not
  cut, no overlap).
- [ ] Open the status line's convert menus (encoding, line ending): they open next to their item, fully on the Retina
  screen.
- [ ] Switch to the light theme and look at the status line: colours read well (only looked-up colours were used so
  far, never seen).

## AsciiDoc

ADR [0210](../adr/0210-asciidoc-engine.md), [0211](../adr/0211-shared-markup-editing-library.md),
[0212](../adr/0212-asciidoc-editing-helpers.md), 2026-12-10. Feature pages [asciidoc-preview](../features/asciidoc-preview.md),
[asciidoc-editing](../features/asciidoc-editing.md), [asciidoc-export](../features/asciidoc-export.md).

- [ ] Open an `.adoc` file: the preview renders (JRuby/Asciidoctor starts on arm64 without a native access error).
- [ ] After a few launches look in the temp folder for `*-spring-boot-libs-*` folders: only one empty folder per
  launch stays, nothing grows beyond that (`requiresUnpack` temp folder).
- [ ] Start the packaged app: the `--sun-misc-unsafe-memory-access=allow` launcher option is accepted and
  Asciidoctor still starts.
- [ ] In an `.adoc` file Cmd+B and Cmd+I bold and italicise, Cmd+Shift+X strikes through (`[.line-through]#…#`) and
  Cmd+E makes monospace.
- [ ] In an `.adoc` file Cmd+Option+K makes a link (`url[selection]` with a URL from the clipboard, else
  `link:[selection]`), Cmd+Option+1 to 5 set the section level (`==` to `======`), Cmd+Option+0 a paragraph and
  Cmd+Option+T toggles the checklist box.
- [ ] A link or include to a path under `/net/...` (the automounter) is flagged by the link checks instead of
  hanging the editor.
- [ ] Completion in an `.adoc` file opens and inserts.
- [ ] Export an `.adoc` to HTML: the file is written and opens right.
- [ ] On Windows: a link or include to `//host/share/x.adoc` is refused by the link checks (the `//host/share` refusals
  were never tested there).
- [ ] A preview with an image WebKit cannot decode (a fake 1-byte `.png`): the app stays responsive and does not
  fail with an AWT error (ImageIO fallback of JavaFX; see ADR [0193](../adr/0193-plantuml-engine.md)).
- [ ] Translate a document with a real model in an `.adoc` (needs huggingface.co, blocked in the sandbox).

## Markdown editing helpers

ADR [0206](../adr/0206-markdown-editing-helpers.md), 2026-12-08. Feature page
[markdown-editing](../features/markdown-editing.md).

- [ ] Cmd+B bolds and Cmd+I italicises the selection (or the word at the caret) in a `.md` file.
- [ ] Cmd+Shift+X strikes the selection through, Cmd+E makes it inline code.
- [ ] Cmd+Option+K makes the selection a link `[selection](url)`, taking the URL from the clipboard when it holds one.
- [ ] Cmd+Option+1 to 6 set the heading level of the selected lines, Cmd+Option+0 makes them a paragraph.
- [ ] Cmd+Option+T toggles the task checkbox of the selected lines.
- [ ] The Markdown toolbar looks right on Retina (icons sharp, nothing cut).
- [ ] Insert Table popup opens at the right place next to the caret and closes cleanly.
- [ ] Browse… in the image/link dialogs opens the macOS file chooser and the chosen file lands in the field; the
  paste dialog's Choose… opens the directory chooser.
- [ ] Copy a screenshot (Cmd+Ctrl+Shift+4) and paste it with Cmd+V into the Markdown source: the paste dialog
  appears and writes the image.
- [ ] Drag a file from the explorer into the Markdown source: a link is inserted and the drop caret shows where.

## Ask Claude, Explain Selection

ADR [0204](../adr/0204-ask-claude.md), 2026-12-02. Feature page [ask-claude](../features/ask-claude.md) and
[docker-sandbox](../features/docker-sandbox.md). Needs `sbx` installed; the sandbox checks used a stand-in that execs
`claude`.

- [ ] With real `sbx`: run Ask Claude ▸ Explain Selection on a selection: `sbx run claude .` prints something that
  reads as starting or a dialog before Claude Code starts (never "ready"), then the prompt is pasted and answered.
- [ ] The window title and bracketed paste (`?2004h`) pass through sbx's terminal: the prompt arrives as one paste.
- [ ] An Environment session (`sbx env run`) reaches "ready" and takes the prompt.
- [ ] The chooser dialog looks right on the Mac.
- [ ] After a Claude Code update, run Explain Selection again: if prompts wait forever (cancellable), the layout
  heuristic broke; tell Claude (the recordings in `src/test/resources/claude-code` need updating then).

## Editor modules refactoring

ADR [0203](../adr/0203-editor-modules-per-file-type.md), 2026-12-01.

- [ ] Every editor and preview type opens with the right styling (all CSS and JS resources moved to
  `/dev/sluide/editors/<short>/`).
- [ ] Markdown math, Mermaid and PlantUML draw and the HTML export carries what it needs.
- [ ] A notebook opens and draws its outputs.
- [ ] Bicep graph and workflow graph draw.
- [ ] The `.env` toolbar shows the window toolbar items with "Show values" on the right.
- [ ] `.gitignore` shows its dots.
- [ ] Both themes: nothing looks unstyled in any of the above.

## Resource Monitor

ADR [0202](../adr/0202-resource-monitor.md), 2026-11-30. Feature page [resource-monitor](../features/resource-monitor.md).

- [ ] Help ▸ Resource Monitor in the native menu bar opens the window; Cmd+W closes it.
- [ ] Memory per child process shows (RSS from `ps`) and the app's own memory; the tree lists terminal and command
  children with command name, CPU time and start time (an empty value would show "?" or blank: report which).
- [ ] Charts and legends look right on Retina.
- [ ] Run the macOS UI tests workflow (`macos-ui-tests.yml`) once: the resource monitor tests pass (never run for
  this round).

## YAML anchors as symbols

ADR [0201](../adr/0201-in-process-symbol-sources.md), 2026-11-30. Feature page [yaml-anchors](../features/yaml-anchors.md).

- [ ] In a YAML file with anchors: Cmd+B goes to the anchor's definition, Cmd+click on an alias follows it,
  Option+F7 lists usages.
- [ ] Decide: the keys for renaming an anchor on a Mac keyboard, where Shift+F6 may need Fn: keep Shift+F6 or choose
  another combination.

## JSON Schema

ADR [0200](../adr/0200-json-schema-bundle-download-matching.md), 2026-11-29. Feature page
[json-yaml-schemas](../features/json-yaml-schemas.md).

- [ ] Download a schema from json.schemastore.org / www.schemastore.org (blocked in the sandbox): the download works
  and the schema applies.
- [ ] Update Downloaded Schemas with real cached files updates them.
- [ ] A local `$schema` path with different letter case than the real folder is found (`toRealPath` case folding on
  macOS).
- [ ] The schema dialogs look right on the Mac.

## JSON/YAML format and long lines

ADR [0198](../adr/0198-format-sources.md), [0199](../adr/0199-long-lines.md), 2026-11-29. Feature page
[json-yaml-format](../features/json-yaml-format.md).

- [ ] Cmd+Option+L reformats a JSON/YAML file.
- [ ] Open a JSON file with very long lines (a minified file of a few MB): typing and scrolling stay usable on the
  Mac (timings were measured on Linux software rendering only).

## JSON/YAML key paths

ADR [0197](../adr/0197-key-paths-at-the-caret.md), 2026-11-28. Feature page [json-yaml-paths](../features/json-yaml-paths.md).

- [ ] Cmd+Option+Shift+C copies the key path at the caret, Cmd+Option+Shift+G opens the Go to field.
- [ ] Ctrl+click in the JSON/YAML preview opens the preview's context menu (as right-click does, with the Copy
  submenu); check it does not also fold a `<summary>` element (if it does, tell Claude: Ctrl+primary presses must be
  filtered on macOS).
- [ ] The Go to field and status line crumbs look right on Retina.

## JSON/YAML in-process diagnostics

ADR [0196](../adr/0196-in-process-diagnostics-sources.md), 2026-11-28. Feature page
[json-yaml-checks](../features/json-yaml-checks.md).

- [ ] F2 and Shift+F2 jump to the next/previous problem on a Mac keyboard (does it need Fn?).
- [ ] Option+Enter opens the quick fixes on a problem.
- [ ] The hover and quick-fix popups look right on Retina.

## `.http` completion

ADR [0195](../adr/0195-http-file-completion.md), 2026-11-28. Feature page [http-client](../features/http-client.md).

- [ ] In a `.http` editor Ctrl+Space opens the completion popup; the triggers `{{`, `$`, `-` and `/` open it too; the detail column reads well in the dark theme.
- [ ] The popup selection rule (a selection is kept only when you chose it) feels right in Java and Python
  completion and in File Structure.

## SSH passphrase and unknown-host prompts

ADR [0194](../adr/0194-git-ssh-prompts.md), 2026-11-27. Feature page [git-log](../features/git-log.md).

- [ ] Start Thoreau from the Finder and fetch with a passphrase-protected key that is not in the agent: the passphrase
  dialog appears and the fetch succeeds.
- [ ] The prompt texts of macOS OpenSSH are recognised (host dialog and passphrase dialog both appear, not a hang).
- [ ] "Save passphrase" stores it in the real Keychain; after a restart a fetch needs no dialog; the entry shows in
  Settings ▸ Secrets and Remove works.
- [ ] "Add to ssh agent" adds the key to launchd's agent (`ssh-add -l` lists it).
- [ ] The key path in the dialog is shown with `~`.
- [ ] Saving a passphrase works on Linux with a secret store (D-Bus, `secret-tool`).
- [ ] Against a host that allows only password login, ssh shows no password prompt (password and keyboard-interactive
  logins are turned off; the fetch fails).
- [ ] Leave a dialog open past the server's `LoginGraceTime` (120 s by default): the dialog stays open, and once you
  answer, the operation fails with ssh's "Connection closed by …"; an unanswered dialog closes after 10 minutes.

## PlantUML

ADR [0193](../adr/0193-plantuml-engine.md), 2026-11-26. Feature page [plantuml](../features/plantuml.md).

- [ ] Start the app from the Finder with Homebrew's Graphviz installed: a `.puml` diagram needing `dot` finds it (the
  login shell's `command -v dot`).
- [ ] Rendering does not crash next to JavaFX (PlantUML starts AWT on the render thread).
- [ ] The replace question and the PNG Custom… dialogs look right and work.
- [ ] The Theme dropdown looks right; a `.puml` in dark and light.
- [ ] Stop a long render: the `dot` process ends (the watchdog kills it by path; Homebrew's `dot` is a link).

## PDF viewer

ADR [0192](../adr/0192-pdf-viewer.md), 2026-11-25/26. Feature page [pdf-viewer](../features/pdf-viewer.md).

- [ ] A PDF opens and renders (AWT and JavaFX in one process).
- [ ] Pages and thumbnails are sharp on Retina.
- [ ] Open in Default App from the toolbar and from the explorer opens the PDF in Preview.
- [ ] Cmd+F, Cmd+A, Cmd+C and Cmd+G work in the viewer (find, select all, copy, find next).
- [ ] Ctrl+click on a page opens the popup and keeps the selection.
- [ ] Trackpad pinch zoom works.

## JShell REPL

ADR [0191](../adr/0191-jshell-engine.md) (and the ADR 0011 amendment), 2026-11-20/21. Feature page
[jshell](../features/jshell.md).

- [ ] Build the packaged app (`jpackage` image/dmg), sign it and start it: the `bin/java` launcher and the `jdk.jshell`
  module are kept in the runtime and a `.jsh` view runs with `JAVA_HOME` unset (never launched on Linux either).
- [ ] The JDK menu lists the macOS JDK folders.
- [ ] Cmd+Enter and Cmd+Shift+Enter run as the shortcuts in the `.jsh` view say (Shortcut means Cmd there).
- [ ] Trackpad scrolling in the transcript: auto-follow keeps working with sub-pixel steps.
- [ ] Cmd+C and Cmd+A in the transcript.
- [ ] jdtls on the partial packaged runtime works (not installed in the sandbox).
- [ ] A JDK 9 to 20 as the project JDK (only 21 and 25 ran).

## Emoji in WebView pages

ADR [0190](../adr/0190-pages-reach-webkit-with-astral-chars-escaped.md), 2026-11-20.

- [ ] Open `tmp/emoji-matrix.md` in the Markdown preview: no layout break around emoji (the span fix is unconfirmed
  on macOS).
- [ ] Run the `macos-ui-tests.yml` workflow: the `WebPagesUiTest` paint test passes (never ran).

## Paste Text and New Scratch from Clipboard

ADR [0187](../adr/0187-text-type-detection.md), [0188](../adr/0188-paste-clipboard-text-in-the-explorer.md), 2026-11-19.
Feature page [scratch-files](../features/scratch-files.md).

- [ ] Copy a range in Excel or Numbers and paste it: it pastes as tab-separated text (TSV), not as the picture.
- [ ] Copy a file in the Finder and paste in the explorer: the file is pasted (files win).
- [ ] Copy text from Word and paste: the text is detected and pasted.

## Preview under the usage lists

ADR [0184](../adr/0184-preview-of-places-in-caret-lists.md), 2026-11-17. Feature page
[code-intelligence](../features/code-intelligence.md).

- [ ] The Find Usages popup with its preview looks right on Retina in the dark theme.
- [ ] Alt+F7 opens it and the wheel over the preview scrolls it with a trackpad.

## Manage remotes in the git log

ADR [0183](../adr/0183-remotes-from-the-branches-pane.md), 2026-11-17. Feature page [git-log](../features/git-log.md).

- [ ] The remote dialogs and menus look right on Retina in dark.
- [ ] F2 renames and Cmd+Backspace removes a selected remote.
- [ ] With your git version: the remote actions work (behaviour was measured with git 2.56.1).
- [ ] Add a remote with fetch against a real ssh or https remote.

## Fetch origin and create new branch

ADR [0181](../adr/0181-new-branch-from-origin-default.md), 2026-11-16. Feature page [git-log](../features/git-log.md).

- [ ] The git log header with the new button looks right on Retina.
- [ ] "Fetch origin and Create new Branch from its Default Branch" against a real ssh or https origin works.

## Terminal tabs close on exit 0

ADR [0180](../adr/0180-terminal-tabs-close-on-success.md), 2026-11-16. Feature page [terminal](../features/terminal.md).
Needs `sbx`.

- [ ] `/exit` in Claude Code closes the "Docker Sandbox N" tab.
- [ ] A failed start (Docker Desktop stopped) keeps the tab with "(exited N)". If `sbx` exits 0 on a failed start the
  rule needs revisiting: tell Claude.
- [ ] `q` in the sbx console closes its tab.

## Java via jdtls

ADR [0179](../adr/0179-java-via-jdtls.md), 2026-11-15/16. Feature page [java](../features/java.md).

- [ ] Start the app from the Dock: Java finds the login shell's `JAVA_HOME`.
- [ ] JDK detection finds JDKs in `/Library/Java/JavaVirtualMachines` and `~/Library/Java/JavaVirtualMachines`.
- [ ] Go to Definition into `String` shows the real JDK sources from `src.zip`.
- [ ] Memory use and import time on your machine are acceptable (Apple silicon only).
- [ ] On Windows: Project Settings ▸ Java ▸ Clean Java Workspace… asks with Windows button order, Cancel the default.

## Find in Files

ADR [0177](../adr/0177-find-in-files.md), 2026-11-15. Feature page [find-in-files](../features/find-in-files.md).

- [ ] Cmd+Shift+F with a folder selected in the explorer tree (through the macOS menu bar) scopes the search to it.
- [ ] Cmd+Shift+F with a focused terminal, and with the focus in the explorer's search field, opens Find in Files.
- [ ] The popup's fill, edge and hit colours on the selection bar look right on Retina.
- [ ] Back after opening a match from an editor with a running language server returns to the previous place.
- [ ] Cmd+Tab away from Thoreau: the popup hides.
- [ ] Tab between query and mask leaves the caret at the end of the selected text.

## Explorer search

ADR [0176](../adr/0176-explorer-search.md), 2026-11-15. Feature page [file-explorer](../features/file-explorer.md).

- [ ] Cmd+F from the focused tree focuses the search field with its text selected; Escape, Down and Enter work.
- [ ] The amber hit and its dark wash on the focused selection look right on Retina.
- [ ] Search speed on your large real projects is acceptable (cap 100 matches / 200 000 entries, 250 ms debounce).

## Image limits

ADR [0175](../adr/0175-image-size-caps.md), 2026-11-14.

- [ ] A TODO card with a real web image (not a local server) loads within the 10 s deadline and 20 MiB cap.

## Barcodes

ADR [0174](../adr/0174-barcodes-tool.md), 2026-11-14. Feature page [barcodes](../features/barcodes.md).

- [ ] Paste a macOS screenshot (Cmd+Ctrl+Shift+4) with Cmd+V in the tab: the code is read.
- [ ] Copy a generated code into Preview and Slack: it arrives as an image.
- [ ] Drop an image from the Finder onto the image side: the code is read.
- [ ] Generated codes are crisp on Retina.
- [ ] Scan the generated codes with a phone: QR, Data Matrix with non-Latin-1 text, and the Wi-Fi template on iOS
  and Android.

## Development sandbox kit

ADR [0169](../adr/0169-development-sandbox-kit.md), 2026-11-13 (trust-store amendment 2026-11-15). Feature page
[docker-sandbox](../features/docker-sandbox.md). Needs `sbx` on the host.

- [ ] `sbx env plan` and `sbx env run` on the host use `.sbx-kit/thoreau-dev` and `sbxenv.yaml` (descriptor discovery,
  restricted hook env, install-phase network policy, the `.zshrc` file entry); `./gradlew help` and a UI test run in
  the new sandbox.
- [ ] A recreated `slu-ide` sandbox sees the old memory and `--resume` sessions (`claude-sessions:1.1.0`).
- [ ] In a freshly created sandbox the install log says "Java trust store … holds N certificates", not a warning;
  the Ubuntu image is unchecked.

## Review window

ADR [0168](../adr/0168-review-window.md), 2026-11-12. Feature page [code-review](../features/code-review.md).

- [ ] Cmd+Shift+R, Cmd+F, Cmd+P, Cmd+W, Option+Up/Down (file jumps), Shift+F3 and the context-menu key work in the
  review window.
- [ ] A second review window opens cascaded 30 px from the first and stays fully on screen, on the Retina screen and
  with several screens.
- [ ] The selection tint and find colours look right on a real display.
- [ ] Scrolling with a trackpad feels right (wrapping, sticky header width with overlay scroll bars).
- [ ] Re-focusing the review window (Cmd+Tab back) checks staleness once.

## Paste a clipboard image in the explorer

ADR [0167](../adr/0167-paste-clipboard-image-in-the-explorer.md), 2026-11-12. Feature page
[file-explorer](../features/file-explorer.md).

- [ ] Paste a Cmd+Ctrl+Shift+4 screenshot with Cmd+V in the explorer: the PNG has the full Retina pixel size.
- [ ] Paste an image copied from Preview or a browser: it is pasted as an image.
- [ ] Copy a file in the Finder and paste: the file is pasted, not its icon image.

## UI stutter fix

Commit 87391aa8d, 2026-11-12.

- [ ] Help ▸ Capture Diagnostics while the app is idle shows pulses/s near 0 (was about 164) and FX thread CPU far
  below 31 %. If it still freezes hard, take a capture during a freeze and hand it to Claude.

## Ebook reader and Read Aloud in it

ADR [0164](../adr/0164-read-aloud-surfaces.md), [0165](../adr/0165-ebook-reader.md),
[0166](../adr/0166-read-aloud-highlight-in-markdown-preview.md), 2026-11-11. Feature page
[ebook-reader](../features/ebook-reader.md).

- [ ] Read Aloud in the reader is audible; word highlight follows the speech; Stop works.
- [ ] The reading style's serif font renders as Georgia on macOS.
- [ ] Cmd+F and Cmd+Enter work in the reader.
- [ ] The reader looks right on Retina.
- [ ] A real, large, illustrated EPUB (a store book or Gutenberg), including chapter mode above 50 M characters, opens
  and reads.

## Hidden `.DS_Store`

ADR [0163](../adr/0163-hide-generated-files.md), 2026-11-11.

- [ ] Browse a folder in the Finder while it is open in the explorer: new `.DS_Store` files do not flicker into the
  tree.
- [ ] Compacting folders with real Finder-made `.DS_Store` files works.

## Encrypted scratch files

ADR [0162](../adr/0162-encrypted-files.md), 2026-11-10/11. Feature page [encrypted-files](../features/encrypted-files.md).

- [ ] Cmd+Shift+L locks, Cmd+Option+Shift+L locks all; no character lands in the password field while the key is held.
- [ ] Unlocking (Argon2) takes an acceptable time (about 0.1 s in the sandbox).
- [ ] The idle lock fires after the lid was closed or the Mac slept past the idle time.
- [ ] Save an encrypted file after the macOS file watcher noticed outside changes: the save-time disk check behaves
  (polling delay of the macOS watcher).
- [ ] The unlock and lock dialogs look right.

## TypeScript and JavaScript via TypeScript 7

ADR [0159](../adr/0159-shared-server-tool-layer.md), [0160](../adr/0160-document-gate-and-kept-diagnostics.md),
[0161](../adr/0161-typescript-via-typescript-7.md), 2026-11-10. Feature page [typescript](../features/typescript.md).

- [ ] Download the TypeScript server from the banner (darwin-arm64 npm binary) and start it: no Gatekeeper or
  quarantine block.
- [ ] A real npm or pnpm workspace monorepo of yours: hoisted installs and a TS 5 package behave; after `npm install`
  the diagnostics refresh within a few seconds.
- [ ] While a TS file is open no `npm` child process starts (automatic type acquisition is off).

## Hide Generated Folders

ADR [0158](../adr/0158-hide-generated-folders.md), 2026-11-10. Feature page [generated-folders](../features/generated-folders.md).

- [ ] The toggle's pressed look and the grey cog and venv lock icons look right on macOS.

## Menu overhaul

ADR [0156](../adr/0156-menu-overhaul.md), 2026-11-10. Feature page [keyboard-shortcuts](../features/keyboard-shortcuts.md).

- [ ] Cmd+Shift+O opens Open Project…; Cmd+Shift+B starts a sandbox session, also from a focused terminal.
- [ ] With `sbx` installed the Docker Sandbox item reads "(Environment)" or "(Claude Code)" as it should.
- [ ] Close Project with unsaved files asks.
- [ ] The game logos in the menu look right on Retina.
- [ ] Choosing an item from Open Recent Project opens that project.

## Game zoom

ADR [0155](../adr/0155-zooming-games.md), 2026-11-10. Feature page [game-zoom](../features/game-zoom.md).

- [ ] Cmd+Plus, Cmd+Minus and Cmd+0 zoom in every game tab (Cmd+= on a US layout).
- [ ] Cmd+wheel and trackpad pinch zoom a game.
- [ ] Cmd+9 still opens Git Log from a game tab.
- [ ] The zoom dropdown's label width is right with macOS fonts and on Retina.

## Game drag capture

Commit 12ed5a240, 2026-11-10.

- [ ] Aim in Mini Golf and drag Solitaire cards across split dividers (editor split, git log) many times: the divider
  must not move. If it moves, tell Claude (the cause is elsewhere).

## Pipe Puzzle

ADR [0153](../adr/0153-pipe-puzzle.md), 2026-11-09. Feature page [pipe-puzzle](../features/pipe-puzzle.md).

- [ ] Right click and Ctrl+click on the trackpad turn a tile counter-clockwise.
- [ ] The three looks are sharp on Retina.
- [ ] Network puzzles with closed edges are not too easy; if they are, tell Claude (wrap-around is the lever).

## Mini Golf

ADR [0152](../adr/0152-mini-golf.md), 2026-11-09. Feature page [mini-golf](../features/mini-golf.md).

- [ ] Trackpad drag feels right for aiming.
- [ ] Cmd+Tab away and back pauses; the activation click resumes.
- [ ] The look on Retina; smooth at 120 Hz.
- [ ] F2 works (xdotool cannot send it in the sandbox).

## Python monorepos with a workspace folder per project

ADR [0151](../adr/0151-workspace-folders-per-project.md), 2026-11-09. Feature page [python](../features/python.md).

- [ ] In your real monorepo: imports resolve per backend (Django under `deployables/backend_*`).
- [ ] After `uv sync` or `uv add` the diagnostics refresh within a few seconds (macOS watches poll).
- [ ] "Run uv sync" from a Finder-started app finds `uv` through the login shell.
- [ ] Start Thoreau from a shell with an activated venv (`VIRTUAL_ENV`): each project still uses its own venv.

## Library code read-only

ADR [0150](../adr/0150-library-code-read-only.md), 2026-11-08. Feature page [library-code](../features/library-code.md).

- [ ] ty's stub cache path is `~/Library/Caches/ty/vendored/typeshed/...` and opens locked.
- [ ] Homebrew, framework, pyenv and uv standard libraries open locked with the right description.
- [ ] The lock icons (tab, explorer) and the banners look right on Retina.

## Python code intelligence via ty

ADR [0141](../adr/0141-editor-api-for-language-features.md) to [0149](../adr/0149-rename-file-structure-go-to-symbol.md),
2026-11-07/08. Feature page [python](../features/python.md).

- [ ] The mac-aarch64 ty download from the banner starts without a Gatekeeper/quarantine block.
- [ ] Cmd+click goes to the definition (Ctrl+click stays the context menu).
- [ ] Cmd+Option+Left/Right (Back/Forward), Cmd+F12, F1 (may need Fn) and Cmd+Option+Shift+O work.
- [ ] Ctrl+Space opens completion (the input-source switch may take it).
- [ ] The code intelligence popups look right on Retina.
- [ ] A big project (300 folders cap of the macOS project watch) stays responsive.

## Block Breaker

ADR [0140](../adr/0140-block-breaker.md), 2026-11-07. Feature page [block-breaker](../features/block-breaker.md).

- [ ] Cmd+Tab away and back, then the activating click: it resumes at once only when the game had the focus, and the
  hint reads "Click the game to resume" while the window is inactive.
- [ ] Mouse and trackpad paddle feel; the pointer is hidden while playing.
- [ ] Holding Space repeats the key right; 120 Hz smoothness; the look on Retina.
- [ ] F2 works (xdotool cannot send it in the sandbox).

## Orbit Guard

ADR [0139](../adr/0139-orbit-guard.md), 2026-11-07. Feature page [orbit-guard](../features/orbit-guard.md).

- [ ] Cmd+Tab to another app pauses the game.
- [ ] Key auto-repeat feels right; Cmd shortcuts work while playing.
- [ ] Smooth at 120 Hz ProMotion; the look on Retina.
- [ ] F2 works (xdotool cannot send it in the sandbox).

## Solitaire

ADR [0138](../adr/0138-solitaire.md), 2026-11-07. Feature page [solitaire](../features/solitaire.md).

- [ ] Cmd+Z and Cmd+Shift+Z undo and redo on the table.
- [ ] Dragging cards with the trackpad works; card images are sharp on Retina; the look on macOS.

## Sudoku

ADR [0137](../adr/0137-sudoku.md), 2026-11-06. Feature page [sudoku](../features/sudoku.md).

- [ ] Cmd+Z and Cmd+Shift+Z undo and redo on the board.
- [ ] Shift+numpad digits enter notes.
- [ ] The look on macOS.

## Doubles

ADR [0136](../adr/0136-doubles.md), 2026-11-06. Feature page [doubles](../features/doubles.md).

- [ ] A trackpad swipe moves the tiles.
- [ ] The look on macOS.

## Wrapping toolbars

ADR [0135](../adr/0135-wrapping-toolbars.md), 2026-11-06.

- [ ] Rows break at good places with macOS fonts (Markdown with Read Aloud in a split side).

## Split editor area

ADR [0134](../adr/0134-split-editor-area.md), 2026-11-06. Feature page [editor-tabs](../features/editor-tabs.md).

- [ ] Dragging tab headers between the sides with a trackpad: the threshold, insertion marker and the drop zone on
  the right half work.
- [ ] The muted header and the focus after moves with Cmd+W and Cmd+S are right.

## Word Guess and Minesweeper

ADR [0132](../adr/0132-word-guess.md). Feature pages [word-guess](../features/word-guess.md),
[minesweeper](../features/minesweeper.md).

- [ ] Word Guess: the look on macOS; umlauts via a German keyboard and Option/dead keys; F2 starts a new game.
- [ ] Minesweeper: the look on macOS, Cmd shortcuts while the board has focus, and middle-click chording on a
  trackpad.

## OSC 52 clipboard writes

ADR [0133](../adr/0133-terminal-osc-52-clipboard.md), 2026-11-06. Feature page [terminal](../features/terminal.md).

- [ ] In a Claude Code tab started with `sbx run claude`: copy-on-select and Claude Code's copy reach the Mac
  clipboard (paste into another app).

## Soft wrap

ADR [0130](../adr/0130-soft-wrap.md), 2026-11-05. Feature page [soft-wrap](../features/soft-wrap.md).

- [ ] Cmd+Option+Z toggles soft wrap in an editor (macOS may treat Option+Z as a typed character first).
- [ ] The toggle's look on the Mac.

## Read Aloud in the editors

ADR [0128](../adr/0128-read-aloud-in-editors.md), 2026-11-05. Feature page [read-aloud](../features/read-aloud.md).
Needs the Kokoro model (Read Aloud tab setup).

- [ ] Play in a `.txt` and a `.md` (in Split the preview follows by scroll sync); selection-only Play.
- [ ] Sentence and word highlight in the editor; typing is ignored while it is locked.
- [ ] Space, Escape, Cmd+Enter and double-click work in the editor; the context menu reads in place.
- [ ] A second editor pauses the first; voice and speed are shared between editors.
- [ ] A narrow window (about 780 px of editor width) crowds the Markdown toolbar: judge whether it is acceptable.

## Capture Diagnostics

ADR [0127](../adr/0127-in-process-diagnostics.md), 2026-11-05. Feature page [diagnostics](../features/diagnostics.md).

- [ ] Help in the native menu bar (macOS adds its own search field to a menu named Help) shows the entry;
  Cmd+Option+Shift+D captures.
- [ ] Reveal Diagnostics Folder opens the Finder.
- [ ] The JFR ring buffer works in the packaged app (`build/jpackage/modules.txt` lists `jdk.jfr` and
  `jdk.management`).
- [ ] At the next sluggish or idle-CPU episode (commit view with unversioned files), capture: the report explains it
  (pulses/s per window, hot JavaFX stacks, unattributed CPU).

## Translate tool

ADR [0126](../adr/0126-translate-tool.md), 2026-11-05. Feature page [translate](../features/translate.md).

- [ ] Download a model from the tab notice (Hugging Face, ~112 MB Medium / ~423 MB High per pair) with progress and
  Cancel.
- [ ] Translation speed on Apple Silicon is acceptable; the osx-aarch64 ONNX natives load.

## Read Aloud

ADR [0124](../adr/0124-read-aloud-speech.md), 2026-11-04. Feature page [read-aloud](../features/read-aloud.md).

- [ ] `brew install espeak-ng`, then the Read Aloud tab finds it from a Finder-started app.
- [ ] Download (354 MB) from the tab notice works with progress row and Cancel; the osx-aarch64 natives are in the
  bundle (no .dSYM).
- [ ] Speech is audible and sounds good (fp32, Heart); time to first audio and real-time factor on Apple Silicon are
  acceptable.
- [ ] The word highlight is in sync.
- [ ] Pause, Resume, Stop, Space, Escape, Cmd+Enter, double-click jump work; changing voice or speed restarts and
  stays paused.
- [ ] One playback at a time against the media player.
- [ ] Run the first macOS CI and check `JavaSoundSinkTest`'s real-line test passes.
- [ ] British voices sound good; the function-word stress and the "A" heuristic sound right by ear.

## Media player

ADR [0123](../adr/0123-media-playback.md), 2026-11-04. Feature page [media-player](../features/media-player.md).

- [ ] Audio is audible; MP3, M4A and MP4 play through AVFoundation.
- [ ] The video layout with a real MediaView (fitting, black area) looks right.
- [ ] The slider and time move smoothly while playing.
- [ ] Space, arrows and M work; background play shows the tab marker; one playback at a time across two tabs; a
  playing file is reloaded when it changes.
- [ ] A file opens silent without playing and with Play showing (fixed in e4ab766d after your report).
- [ ] Speed set while paused applies on play and survives pause and play; loop repeats at the chosen speed.
- [ ] The first macOS CI run: the media UI tests pass (a runner without an audio device could fail them).
- [ ] MP3, AAC and H.264 on Linux with system ffmpeg libraries play.

## Saved secrets

ADR [0122](../adr/0122-saved-secrets.md), 2026-11-03/04. Feature page [secrets](../features/secrets.md).

- [ ] The first "Save password" shows the Keychain prompt and creates an item "Thoreau Safe Storage" in Keychain
  Access.
- [ ] After a restart connecting needs no prompt; after an app update one prompt ("Always Allow").
- [ ] Deny shows "Save password (Keychain access denied)"; Settings ▸ Secrets ▸ Try Again works; Forget All works.
- [ ] Run `MacKeychainTest` on macOS CI (only compiled so far).
- [ ] The HTTP client's "Save passphrase" works in the real app.

## Databases tab

ADR [0121](../adr/0121-databases-tab.md), 2026-11-02/03. Feature page [databases](../features/databases.md).

- [ ] Cmd+7 opens the tab.
- [ ] Ctrl+Space completion (the input-source switch may take it).
- [ ] Card drag and cell editing with a real trackpad.
- [ ] The connection dialog's height is right.

## Explorer and older rounds

- [ ] Finder to explorer copy and paste, and reveal in Finder for files work (ADR
  [0092](../adr/0092-explorer-copy-cut-paste.md), [0093](../adr/0093-explorer-open-in-terminal-and-reveal.md)).
- [ ] Codecs: dropping a file from the Finder onto the text side loads it.
- [ ] Cmd+Shift+N opens File ▸ New Scratch File… and Cmd+Q quits Thoreau.
- [ ] `.http`, ADR [0025](../adr/0025-http-client.md): when an in-file variable and an environment variable share a
  name, the environment's value wins; compare with IntelliJ or `ijhttp`.
- [ ] `.http`, ADR 0025: `< file` (not only `<@ file`) gets its variables replaced; compare with IntelliJ or `ijhttp`.
- [ ] `.http`, ADR 0025: `Authorization: Basic user:password` is encoded like `Basic user password`; compare with
  IntelliJ or `ijhttp`.
- [ ] `.http`, ADR 0025: form values are sent as written, only the line breaks around `&` are removed; compare with
  IntelliJ or `ijhttp`.
- [ ] `.http`, ADR 0025: `Use ID Token` makes `$auth.token` give the ID token; compare with IntelliJ or `ijhttp`.
- [ ] Cmd+W inside a focused terminal closes a plain terminal (asks while programs run) and a sandbox or command tab
  only after "(exited)".
- [ ] TODO cards: italic text shows with real fonts (invisible with the sandbox fonts).
- [ ] Podman works as the container engine (docker parsing and compose were tested against hand-written fixtures
  only; ADR [0117](../adr/0117-docker-through-the-cli.md), [0119](../adr/0119-compose-files.md)).

## Decide

- [ ] Decide: git log "Compare with Current" draws graph lanes that end at excluded parents running to the end of the
  list (ADR [0044](../adr/0044-git-log-compare.md) accepts it). Options: no graph in comparisons, or `git log --boundary`.
- [ ] Decide: `GitEnvironment.kt` (asking git for the repository variables) does not destroy the git process when
  interrupted (a test with a slow fake left a `sleep 5` orphan). Harmless with real git (`rev-parse --local-env-vars`
  ends in ms): fix it or leave it.
- [ ] Decide: a refused watcher glob is logged on every file-change batch (WatcherFilter is rebuilt per call,
  `LanguageServerSession.kt:390`): keep it or fix it.
