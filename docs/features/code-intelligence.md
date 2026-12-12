# Code intelligence in the editors

**Module:** `modules/editors/editor-intelligence` (package `dev.sluide.editors.intelligence`: `CodeIntelligence`, `InstallPrompts`;
the binding in `binding`, the banners and the restart item in `server`, the popups in `ui`, navigation in
`navigation`, completion and signature help in `completion` and `signature`, diagnostics, quick fixes and semantic
colours in `diagnostics`, `quickfix` and `semantic`, edits of other files in `edits`, rename in `rename`, file
structure and go to symbol in `symbols`, the key path at the caret in `keypath`, Reformat, Minify and Sort Keys in
`format`, the navigation and rename of symbol sources in `sourcesymbols`); wired per window by
`ide/.../codeintelligence/CodeIntelligenceWiring`, the Navigate menu by `ide/.../codeintelligence/NavigateMenu`;
decisions in [ADR 0145](../adr/0145-code-intelligence-module.md), [ADR 0146](../adr/0146-navigation.md),
[ADR 0147](../adr/0147-completion-signature-help-and-docs.md),
[ADR 0148](../adr/0148-diagnostics-quick-fixes-semantic-highlighting.md),
[ADR 0149](../adr/0149-rename-file-structure-go-to-symbol.md),
[ADR 0196](../adr/0196-in-process-diagnostics-sources.md), [ADR 0197](../adr/0197-key-paths-at-the-caret.md),
[ADR 0198](../adr/0198-format-sources.md) and [ADR 0201](../adr/0201-in-process-symbol-sources.md)

Code editors of files a language server serves get code intelligence from it: Python (`.py`, `.pyi`, `.pyw`)
through ty ([python.md](python.md)), and TypeScript and JavaScript (`.ts`, `.tsx`, `.mts`, `.cts`, `.js`, `.jsx`,
`.mjs`, `.cjs`) of TypeScript 6 or later projects through the TypeScript 7 server ([typescript.md](typescript.md)), and Java (`.java`) through jdtls ([java.md](java.md)),
and Rust (`.rs`) of Cargo projects through rust-analyzer ([rust.md](rust.md)).
The sections below use Python's texts as examples. Only files inside the window's project folder are served; a window without a
folder, scratch files and files outside the project get none. Highlighting and editing work as before in every state
below, with or without a server.

## With ty installed
- Opening a Python file opens it on the window's Python server, which starts with the first such editor (one server
  per window, ended when the window closes). Every edit (typing, undo, Replace All, reloads) and every save reaches the
  server as it happens, so what it answers is about the text in the editor, saved or not.
- Renaming a file to or from `.py` in the explorer connects or disconnects its editor; moving it within the project
  keeps it connected under the new name. Moving it out of the project disconnects it.
- The server hears about the project's files on disk as they change (ADR 0142); after a `pip install` or other changes
  outside the project, **Restart Python Language Server** makes it read them again.

## Banners
One at a time, above the text of a Python editor:
- **"Code intelligence for Python needs ty (14 MB download)."** with **Install**, **Not Now** and **Don't Ask Again**
  while ty is not installed. Install downloads it as a background task of the window (Settings → Languages → Python
  shows the same install). **Not Now** hides the question in this window until Thoreau restarts; **Don't Ask Again**
  hides it in every window for good (stored as `codeIntelligence.installDeclined` in `~/.sluide/shared.json`); Settings
  still installs.
- **While it installs:** a progress bar and **Cancel**.
- **"ty could not be installed: …"** with **Retry** and **Not Now** after a failed download.
- **"… is not an executable file. Change it in Settings → Languages → Python."** with **Not Now** only when the custom
  ty path does not work, and likewise "No ty build for this platform. Change it in …": installing again cannot help.
- **"The Python language server stopped: …"** with **Restart** when ty crashed after three restarts or could not start.
- **"The Python language server waits for this project to be trusted."** for a server that runs project code and
  waits for the trust question (ty does not; jdtls and rust-analyzer do).

Once ty is installed (from the banner, Settings, an update or a custom path), the servers of open Python editors start;
a server that ran restarts with the new ty.

## Project status line
An item in the status line's source zone of a bound editor says which project the file belongs to, when the language
server's spec has something to say (`workspaceStatus`) and only while the server runs: for Python `Python project:
deployables/backend_one · .venv · Python 3.12`, or `No Python project · default Python` (the texts:
[python.md](python.md)), for Java `Java project: services/billing · Gradle · Java 17` or `No Java build · JDK 25`
([java.md](java.md)), for Rust `Cargo billing · loading…` ([rust.md](rust.md)). It follows the file's project when `pyproject.toml`, `uv.lock` or the venv changes, and goes away
when the server stops or fails. A line with a project folder is a link: a click selects the folder in the explorer and
expands the column. The tooltip repeats the text (a narrow line cuts it), then shows the absolute paths.
`WorkspaceStatusFeature`; ADR 0151.

## Missing virtual environment
A banner above the text of a bound editor when the spec reports an environment problem (`environmentProblem`), only
while the server runs; for Python "No virtual environment for backend_one, so its packages cannot be resolved."
(when: [python.md](python.md)); for Java "Importing services/billing (Gradle)… 0:42" and "Import of services/billing
failed: …", and the offer to ignore jdtls's compiled output ([java.md](java.md)); for Rust "Rust toolchain not
found" with Install Rust… and Retry ([rust.md](rust.md)). Buttons: one per action of the problem (`EnvironmentProblem.actions`, in the spec's
order, after the message), then Not Now and Don't Ask Again, unless the problem is not `dismissible` (Java's
"Importing …", which only reports progress: Don't Ask Again would hide the spec's later problems too); such a banner
updates its message in place. A problem that is not `dismissible` is shown whether or not its folder is in Not Now
and whether or not the spec is declined, so a Not Now or Don't Ask Again on Java's failure hides neither the later
Importing banner nor Java's gitignore offer (both in [java.md](java.md)). An action is one of three kinds (`ProblemAction`): a
**terminal command**, as **Run uv sync**, which runs the spec's constant command in a new terminal tab named
`uv sync (backend_one)` in the project folder and adds it to the editor area (a shell that cannot start shows the
terminal error); a **file to open** in an editor tab; a **callback** the spec gives, run on the FX thread (one that
throws is logged and the banner stays). **Not Now**, which hides the notice of that folder in this window until the app
restarts; **Don't Ask Again**, which hides it in every window for good (id `python.environment` in the
declined prompts, see Banners). There is no trust question: the command runs on an explicit click (ADR 0089). The
banner stays while the terminal runs and disappears by itself once the venv appears (the project is re-resolved).
`EnvironmentBannerModel`, `EnvironmentBanner`; ADR 0151.

## Projects the server does not serve
A language whose server cannot handle every project of its language (for TypeScript: a project on an older
TypeScript than the server supports) answers a gate per document (`gatesDocuments`, ADR 0160). A document that is not
served is never sent to the server, and a server whose open documents are all not served does not start. The editor
shows a banner above the text with the gate's reason (an environment problem, usually without a button), whatever the
server's state; **Not Now** (per project folder, this window) and **Don't Ask Again** (per language, id
`<language>.environment`) work as on the environment banner. No install, installing, stopped or trust banner shows for
such a document, nor while the gate has not answered yet (no flash of the install prompt). The request features
(navigation, rename, file structure, diagnostics, semantic colours, completion, signature help, hovers, the restart
item) are attached only while the document is served (`ServedFeatures`): when the answer flips they close with their
menu items and hover sections and attach again on the way back. The status line shows nothing for such a document;
the banner says why. In such an editor the Navigate entries are disabled with the reason ("not served by the TypeScript
language server"), and Go to Symbol asks the server through a served editor instead. Languages that do not gate (Python) serve every document from the start.

## Configuration problems
A banner above the text, after the environment banner, when the server reported problems for the configuration files
that concern the document (`configFiles`; for TypeScript the nearest `tsconfig.json` or `jsconfig.json`, whose
problems the server reports on the file itself even when a base config it extends sets the option): `tsconfig.json
has 3 problems for TypeScript:` (the file named relative to the project folder when it is not directly in it, e.g.
`apps/b/tsconfig.json`), then a link per problem, `3:5  Option 'x' has been removed.` (1-based line and column,
first line of the message), at most ten and "… and N more". A click opens the file with the caret there. **Not Now**
hides the banner of that file in this window until its set of problems changes; there is no Don't Ask Again. It
follows the server live: fixing the file makes the server publish an empty list and the banner goes. It shows only
while the document is served. `ConfigProblemsModel`, `ConfigProblemsBanner`; ADR 0160.

## Navigation
- **Go to definition:** **Shortcut+B** at the caret, **Navigate → Go to Definition**, **Go to Definition** in the
  context menu (at the right-click), or **Shortcut+click** on a name. Holding **Shortcut** over a name underlines it
  and shows the hand cursor, while the server runs. One declaration is jumped to: in the same file the caret moves
  there, another file opens at it, also outside the project (site-packages, ty's own copies of the standard library).
  The declaration's line is shown at the top of the editor unless it is already fully in view (also in a tab just
  opened, once it is laid out, and for Back and Forward); near the end of the file the scroll stops short.
  Several (overloads, `posixpath.py` and `ntpath.py`) are offered in a list at the name: `file.py:LINE`, the path
  (relative to the project, absolute outside it) and the line's text; **Enter** or a double-click jumps, and under the
  list a read-only, highlighted preview of the selected place's file shows (see Popups at the caret). None says
  "No declaration found" at the name until the next key or click. On macOS Ctrl+click still opens the context menu.
  A declaration the server names by a URI that is no file (the JDK or a library, `jdt://…`) is followed when the
  language's spec says how to fetch such a document (`libraryDocument`): the editor sends the spec's request, writes
  the text it answers (a JSON string, at most 16 MiB, exactly as received) to the cache file the spec names, and goes
  there; the file is outside the project, opens read-only as library code, and no server serves it. A target whose
  fetch fails is left out (logged); when none is left it says "No declaration found". Several targets are fetched
  together and listed as usual. A new Go to Definition, Find Usages, an edit of the text, hiding the list or closing
  the editor drops everything of the request still on its way, a write already started included: nothing is opened,
  noted or listed for it, and a text not yet written is not written.
- **Find usages:** **Alt+F7** at the caret, **Navigate → Find Usages** or **Find Usages** in the context menu lists the
  usages of the name (without its declaration) at it: "Finding usages…" while the server answers, then those in the
  file first, then by path and line, with each line's text, and the preview of the selected usage under the list (as for
  several declarations). One usage is jumped to; none says "No usages found".
- **Occurrences:** the caret resting on a name for 0.3 s highlights its occurrences in the file, a warmer background
  where it is assigned; moving off the name clears them.
- **Back and Forward:** **Navigate → Back** (Shortcut+Alt+Left) returns to where the last jump started, also in
  another file, and **Forward** (Shortcut+Alt+Right) goes the way back again. The window remembers 50 places each way;
  places in deleted files are skipped. A new jump forgets the way forward.
- When the server cannot answer, the keys show why at the caret ("Go to Definition is not available (server
  starting)"), the context menu items say it in their label, and the Navigate menu shows them disabled, as it does
  when no Python editor has the focus.
- **Key paths in JSON and YAML:** the context menu of such an editor has **Copy JSON / YAML Path** and
  **Go to JSON / YAML Path…**. Shortcut+Alt+Shift+C copies the jq / yq path, and Shortcut+Alt+Shift+G or
  **Navigate → Go to JSON/YAML Path…** opens the field that jumps to a typed path
  ([json-yaml-paths.md](json-yaml-paths.md), [ADR 0197](../adr/0197-key-paths-at-the-caret.md)).

## Completion and documentation
Decision in [ADR 0147](../adr/0147-completion-signature-help-and-docs.md).
- **Completion** opens by itself after a typed `.` (and the other characters the server names; ty also `"` and `'`)
  and, 0.1 s after the last key, while typing a name (from its first letter, not in numbers); **Ctrl+Space** (Ctrl on
  macOS too) opens it at the caret, showing "Searching…" until the server answers. Undo, redo, paste and a selection
  never open it. While it shows, typing narrows the list at once, best matches first: names starting with what you
  typed, then those whose parts start with it (`gcw` finds `get_cwd`), then those containing its letters in order; at
  most 200. The server is asked again as you type, so the list fills in.
- Each row shows an icon for the kind (function, class, variable, module…; ty's attributes count as attributes), the
  name and, at the right, its type or signature, shortened. Beside the list: the selected item's signature and
  documentation. While you type, the best match is selected; only an item you moved to with the arrow, Page or
  Home/End keys or clicked stays selected as the list changes.
- **Enter** inserts the selected name, **Tab** replaces the whole word under the caret with it. An import the server
  adds with it (ty's auto-import) comes in the same step: one **Shortcut+Z** undoes both. If you typed on after the
  list was asked for, the import is still added when it lies above the place you typed (it usually does).
- It closes on **Escape**, when the caret leaves the word (a space, another `.`), when nothing matches the server's
  latest answer, and when the editor loses the focus.
- **Signature help** shows above the line when you type `(` or `,` in a call, and on **Shortcut+P**: the parameters
  with the current one in bold, "2 of 3" for overloads, and the docs below. It follows as you type in the call and
  closes when the caret leaves it (the server knows no call there any more), on **Escape** and on focus loss. With
  the completion list shown too, the first Escape closes the signature, the next the completion; a completion still
  waiting for its first answer ends with the first Escape, so the answer opens no list.
- **Completion sources:** editors no language server serves can get completion from a `CompletionSource` instead
  (`CodeIntelligence.addCompletionSource`, [ADR 0145](../adr/0145-code-intelligence-module.md), amendment): the same
  popup, keys and matching, asked on Ctrl+Space, a typed trigger character of the source (`.` unless it names others)
  and while typing a name; its answer is complete, so typing on only filters it, in the source's order among equally
  good matches. Items the source anchors before the word at the caret (`$uuid` at the `$`) are matched by the rest of
  their label (`uuid`). No answer within 2 s, or a failed one, shows nothing. `.jsh` files complete this way from
  JShell ([jshell.md](jshell.md), "Completion"), `.http` and `.rest` files from http-client
  ([http-client.md](http-client.md), "Completion").

## Diagnostics, quick fixes and semantic highlighting
Decision in [ADR 0148](../adr/0148-diagnostics-quick-fixes-semantic-highlighting.md).
- **Diagnostics** of the server show as you type (ty checks about 0.3 s after the last keystroke, and again after
  changes to other files): errors with a red wavy underline, warnings amber wavy, information blue dotted; unused or
  unreachable code faded, deprecated names struck through. An underline next to an edit disappears until the server's
  next answer. Each line with an error, warning or information has an icon in a narrow gutter column (the worst one;
  hovering it lists the messages). When the server stops (a crash, Restart), its diagnostics and semantic colours go
  until the new server answers.
- **Diagnostics sources** ([ADR 0196](../adr/0196-in-process-diagnostics-sources.md)): editors no server serves can
  get diagnostics from a checker inside the app (JSON and YAML editors, [json-yaml-checks.md](json-yaml-checks.md);
  Markdown sources, broken local links and anchors, [markdown-editing.md](markdown-editing.md#checks)), shown the same
  way (underline, gutter icon, hover section such as "JSON · duplicate-key"). It checks once when the file opens and
  again after each change, after 0.3 s, and 0.2 s per MiB on files larger than 1.5 MiB; underlines next to an edit
  disappear until the next check.
- **Next / Previous Problem:** **F2** / **Shift+F2** (also Navigate → Next Problem / Previous Problem) move the caret
  to the start of the next / previous error or warning of the file, wrapping around, and open the hover there; several
  problems at one offset are one stop, information and hints are skipped. Without any, "No problems shown in this file"
  shows at the caret (it says what is shown, not that the file is clean: a language server that does not run shows
  nothing). They work in every editor that shows diagnostics, a server's or a source's, and are not taken in the
  others.
- **Quick fixes:** **Alt+Enter**, or **Show Quick Fixes** in the context menu, lists the server's fixes for the caret
  or the selection at the caret (ty: add an import, ignore the rule for this line); preferred ones first, ones that
  cannot be applied now greyed with the reason. **Enter** applies the selected one as one undo step. A fix taken after
  the text changed is refused ("Ask for the quick fixes again"). An action that carries a command the server does not
  offer (not in its `executeCommandProvider`, nor registered dynamically for `workspace/executeCommand`; a command
  meant for the client) is not listed; actions with only an edit, or resolved later, are. A command that appears only
  when the action is resolved is checked then: the action is not applied and the popup says the server does not offer
  its command. The menu item is disabled "(server not running)" while the server does not run. Editors with the
  diagnostics of an in-process source (ADR 0196) get them too, from the source's fixes at the caret (the same fix
  offered by two findings once): one undo step, "The text changed" refuses a fix when the text moved since the
  findings or the popup, and the menu item is never disabled.
- **Edits in other files** (from a fix or a rename): an open editor gets them unsaved, as one undo step; a
  closed file in the project is changed on disk in one step, keeping its line breaks, its permissions and a BOM.
  Nothing changes when one of the files cannot be edited: it changed since the server made the edit or while the
  files were read, it is open with unsaved changes the server never saw (save it first), it is outside the project,
  read-only (also an open library tab that is locked, refused up front), library code while "Open library code
  read-only" is on ([ADR 0150](../adr/0150-library-code-read-only.md); a closed file of a virtual environment,
  `site-packages`, `__pypackages__`, the standard library or typeshed), not UTF-8 or larger than 10 MiB, or the edit
  does not fit its text. If a closed file cannot be written
  after the open editors were changed, the message names the files that changed. Creating, renaming or deleting files
  is not supported yet.
- **Semantic highlighting:** parameters, `self` and `cls` (in Rust `self` and `Self`), and builtin constants (`__name__`, `NotImplemented`) get
  subtle colours of their own over the usual highlighting, in the dark and the light theme; they follow about 0.5 s
  after typing. It cannot be turned off yet.

## Key paths at the caret
Decision in [ADR 0197](../adr/0197-key-paths-at-the-caret.md). Editors no server serves can get the path of the value
at the caret from a key path source inside the app (JSON and YAML, with their notations and labels in
[json-yaml-paths.md](json-yaml-paths.md)): the status line below the text
([status-line.md](status-line.md)) shows it as crumbs on the left after the caret position, e.g. `doc 2 › spec › containers › [1] › image`, following the caret. More than eight crumbs show the
first, `…` and the last six; the `…` and the whole item have the full path as a tooltip. A click on a crumb moves the
caret to that ancestor (Back returns), and the focus stays in the text. The path is indexed like a diagnostics source's
checks (at once, then 0.3 s after the last change, longer on big files); while a newer text waits for its index the
last path stays, dimmed, and its crumbs do not jump. Where the caret is on no value (blank text, after a syntax error)
the line stays and shows nothing, so the text does not move.

## Hover, status and completion sources
For editors no server serves ([ADR 0145](../adr/0145-code-intelligence-module.md), amendment 2026-11-29; the JSON
Schema support of JSON and YAML editors registers them, [json-yaml-schemas.md](json-yaml-schemas.md)):
- **Hover sources** (`CodeIntelligence.addHoverSource`; the first registered that applies): Markdown about the place
  under the mouse or at the caret (F1), rendered like a server's hover docs, as a section after the diagnostics'
  section of a diagnostics source. It is asked in the background on a snapshot; an answer for a text that changed
  since, or after the mouse moved on, is dropped. An editor with a hover source and no diagnostics source gets the
  hover popup too.
- **Status sources** (`CodeIntelligence.addStatusSource`): a label in the status line below the text, on the
  right, before the metrics ([ADR 0213](../adr/0213-status-line-of-text-editors.md)), with a tooltip; a click on it opens a menu of the source's
  actions. The source runs as the key paths do (at once, then 0.3 s after the last change, longer on big files, one run
  at a time; what showed stays meanwhile); no status takes the label out of the line. A status may bring a banner above
  the text with a button per action, gone when the next status has none. A menu entry can open a search popup at the
  editor through `showSourceChooser(editor, choices, selected, placeholder, onChoose)` (root package, a list of
  `SourceChoice(label, detail)` filtered by a case-insensitive part of the label; the schema chooser uses it).
- **Completion items of a source** ([ADR 0147](../adr/0147-completion-signature-help-and-docs.md), amendment
  2026-11-29) may carry Markdown documentation for the pane beside the list, and an end behind the caret that Enter and
  Tab replace up to (an auto-closed `"`), which moves with what is typed before it while the list filters.
- `CodeIntelligence.refreshSources(file)` runs the diagnostics, status and hover sources of the file's editors again
  at once, for a change the text does not show (another schema chosen, a download finished).

## Reformat, Minify and Sort Keys
The JSON and YAML sources: [json-yaml-format.md](json-yaml-format.md); Markdown's Reformat aligns its tables
([markdown-editing.md](markdown-editing.md#tables)).
- **Format sources** ([ADR 0198](../adr/0198-format-sources.md)): editors no server serves can get Reformat, Minify and
  Sort Keys from a `FormatSource` inside the app (`CodeIntelligence.addFormatSource`; the first registered that
  applies). The context menu has one item per action the source offers, after the other features' items: **Reformat
  File**, **Minify File**, **Sort Keys**, or **Reformat Selection**, **Minify Selection**, **Sort Keys in Selection**
  with a selection; in a read-only editor they are disabled with "(read-only)". **Shortcut+Alt+L** runs Reformat where
  the source offers it (in a read-only editor it only says so). The source works in the background on a snapshot (text, selection, caret, the indent style Tab
  uses), one run at a time per editor (another request meanwhile is ignored). Its change applies as one edit of only the
  part that differs, one undo step that marks the file dirty, and the caret goes where the source puts it, scrolled
  into view only as far as needed; the focus stays in the text. A note at the caret says what did not apply: "Already
  formatted" / "Already minified" / "Keys already sorted", the source's refusal ("Line 3 has a syntax error."), "The
  text changed. Try again." (an edit or a rename while it worked), "The file is read-only." or "<Action> failed."
  ("Reformat failed.").

## Symbol sources
Decision in [ADR 0201](../adr/0201-in-process-symbol-sources.md). Editors no server serves can get Go to Definition,
Find Usages, the occurrences at the caret and Rename from a `SymbolSource` inside the app
(`CodeIntelligence.addSymbolSource`; the first registered that applies), with the same keys, items and popups as a
server's, within the editor's file:
- **Go to Definition** (Shortcut+B, Shortcut+click on a name, Navigate → Go to Definition, the context menu) jumps to
  the definition of the name at the caret (Back returns); on the definition itself it shows the usages as Find Usages
  does; without one it notes "No declaration found". Shortcut+hover underlines a name once the source has said it has
  a definition.
- **Find Usages** (Alt+F7, the Navigate menu, the context menu) lists the usages in the list with the file preview,
  which shows the editor's unsaved text; one is jumped to, none notes "No usages found".
- **Occurrences:** the caret resting 0.3 s on a name highlights its definition and its usages, as in server editors;
  moving within a highlighted name (also across a `-`) keeps them.
- **Rename** (Shift+F6, the context menu's **Rename…**) opens the rename field at the name; a name the source refuses
  shows its reason below the field, which stays; Enter renames every place in one undo step, without a preview. A note
  says what did not apply: "Cannot rename this", the source's refusal, "The text changed. Rename again.", "The file is
  read-only." (also at once in a read-only editor, whose item reads "Rename… (read-only)") or "Rename failed.".
- The source answers in the background on a snapshot of the text; an answer for a text that changed since is dropped.
  The Navigate menu's Go to Definition and Find Usages are enabled in a focused editor with a symbol source, and Back
  and Forward step from its caret.

## Rename
Decision in [ADR 0149](../adr/0149-rename-file-structure-go-to-symbol.md).
- **Shift+F6** at the caret, or **Rename…** in the context menu (at the right-click), opens a small field below the
  name with the name selected; it has the focus, so typing replaces the name there, not in the text. **Enter**
  renames everywhere the server finds the name; **Escape**, a click elsewhere or switching windows cancels. The
  editor gets the focus back either way. An empty or unchanged name does nothing. A name Python does not allow
  (`foo bar`, `1abc`, a keyword such as `class`) shows "Not a valid name: …" below the field, which stays open. While
  the field shows, the window's shortcuts (Shortcut+S, Shortcut+W…) do not act.
- Where the server says nothing can be renamed (a keyword, a builtin), "Cannot rename this" shows at the caret. The
  menu item says why it is disabled ("(server starting)", "(not supported)"), and Shift+F6 shows the same at the
  caret.
- A rename only in this file is applied at once: one **Shortcut+Z** undoes it. The caret stays in the renamed name.
- A rename that changes other files asks first: **"Rename “old” to “new”?"** with "N changes in M files" and the files
  with their number of changes, marking open files with unsaved changes and closed files that are written to disk
  (no undo takes those back). **Rename** applies it (open files are changed in their editors and left unsaved, closed
  ones are written, see "Edits in other files" above), **Cancel** changes
  nothing. When a file would refuse the rename (open without code intelligence with unsaved changes, closed and
  outside the project, closed library code, open but read-only, or missing on disk), the dialog says so and offers
  Cancel only.
- If the text of this or another open Python file changed while the server answered or the dialog showed, nothing
  changes ("The text changed. Rename again."). A rename that could not be applied, or only to some files, says so in a message naming the files.

## File structure and symbols
Decision in [ADR 0149](../adr/0149-rename-file-structure-go-to-symbol.md). Both open a search popup: a field with the
focus over a list. Typing filters or searches, **Up**/**Down** (wrapping) and **Page Up**/**Page Down** choose,
**Enter** or a double-click jumps there, **Escape**, a click elsewhere or switching windows closes it and gives the
focus back. While it shows, the window's shortcuts (Shortcut+S, Shortcut+W…) do not act. Jumps are remembered for
**Navigate → Back**.
- **File structure:** **Shortcut+F12** in a Python editor, or **Navigate → File Structure**, lists the file's classes,
  functions and variables at the top of the editor, nested ones indented, the one the caret is in selected. Typing
  filters by name as completion does (names starting with the text first, then parts, then letters in order).
- **Go to symbol:** **Shortcut+Alt+Shift+O** (Cmd+Option+Shift+O on macOS), or **Navigate → Go to Symbol…**, searches the
  symbols of the whole project at the top of the window: type a name, and 0.2 s later the list shows the server's
  matches (at most 200), exact names first, then names starting with it (the same case first, classes and functions
  before variables); each row shows the kind icon, the name, its
  class or module and its file. It works from anywhere in a window with a running Python server, also with the focus
  in the explorer; without one it says "Go to Symbol is not available (no language server running)". A symbol the
  server sends twice (ty does when a project folder lies inside the window folder) shows once.

## Hover
Resting the mouse on a character of a Python editor for half a second, or **F1** at the caret, shows a popup below it
(above when there is no room) with what the features know about that place, stacked; nothing shows while none of them
knows anything. The hover, the quick-fix list and the notes at the caret (such as "No problems shown in this file", "No quick fixes",
the rename and File Structure notes) replace each other: showing one closes the others of that editor, and a hover
opened by resting the mouse does not open while one of the others shows. The sections, top to bottom:
- **Diagnostics** at the place, each with its message, its source and code (e.g. "ty · unresolved-reference") and its
  documentation link as text.
- **The server's hover:** type and docs of the name as formatted text: code blocks in monospace, bold, italics, lists;
  links show as plain text.

Moving to another character, typing, scrolling, a click and **Escape** hide it; the mouse may move onto the popup.

## Popups at the caret
Lists that open at the caret (completion, choosers, usages, quick fixes) share one popup: the focus stays in the editor, **Up** and
**Down** choose (wrapping around), **Page Up**/**Page Down** and **Home**/**End** jump, **Enter** (and **Tab** where the
feature allows it) takes the item, **Escape** closes; a click selects, a double-click takes. It shows "Searching…" or
"No results" while it has no items, and hides on a click outside, when the editor scrolls or loses the focus, and when
the window moves or is minimized.

The list of usages and of several declarations shows a **preview** under it, in the same popup (232 px high, the list's
600 px wide) while it has items: the selected place's file, read-only and highlighted in the editor font (the unsaved
text of an editor of that file in this window, else the file; up to 10 MiB), the place's line revealed with up to five
lines around it and the name there marked. Up/Down, Page Up/Page Down, Home/End and a click in the list move it along;
a click in the preview does nothing and the focus stays in the editor; the mouse wheel scrolls it. It is hidden while
the popup shows only "Finding usages…" or a note, and the popup moves above the caret when it does not fit below.
Completion and the other popups have none.

## Context menu
The editor's own items come first, then the features' in this order: **Go to Definition**, **Find Usages**,
**Rename…** (all three also from a symbol source), **Show Quick Fixes**, and last **Restart Python Language Server**,
which stops the window's Python server and starts it again. An item that cannot act now says why in its label or is
disabled with the reason: "(server starting)", "(server not running)", "(not supported)", "(read-only)" for a symbol
source's Rename…; Restart: "(not started)", "(not installed)", "(project not trusted)".

## Keys
All keys are listed in [keyboard-shortcuts.md](keyboard-shortcuts.md), "Code intelligence": **F1** and Shortcut+hover
(hover, go to definition link), **Shortcut+click** and **Shortcut+B** (go to definition), **Alt+F7** (find usages),
**Shortcut+Alt+Left**/**Right** (Back, Forward), **Ctrl+Space** (completion), **Shortcut+P** (signature help),
**Alt+Enter** (quick fixes), **F2** / **Shift+F2** (next / previous problem), **Shift+F6** (rename), **Shortcut+F12**
(file structure), **Shortcut+Alt+Shift+O** (go to symbol), and the keys of the popups and fields (Up, Down, Page Up,
Page Down, Home, End, Enter, Tab, Escape).

## Contributions
Decision in [ADR 0145](../adr/0145-code-intelligence-module.md) (amendment 2026-11-30). A module adds its sources to a
window's code intelligence with a window-scoped bean implementing `IntelligenceContribution`; the window's wiring calls
`contribute` once with an `IntelligenceWindow` (the intelligence, the project folder, the open paths, `open`, `viewOf`
and `addEditorExtension`), keeps the returned handle and closes the handles in reverse order before the intelligence.
Extensions a contribution adds go into the window's code editor extensions after the intelligence's own, in
contribution order (`@Order`). Contributions today: `.http` completion (`http-client`), `.jsh` completion (`jshell`),
JSON and YAML (`json-yaml-editor`, with the schema copies' extension; `ide`'s Code menu calls its Update Downloaded
Schemas action) and the jdtls log (`ide`).
