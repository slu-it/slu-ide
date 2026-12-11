# Text Editing

**Modules:** `modules/text-editing` (logic without JavaFX), `modules/editors/editor-core` (`CodeView`), `modules/editors/editor-area`
(saving and prompts), wired in `MainWindow`; decisions in [ADR 0020](../adr/0020-editing-and-saving-files.md) (editing
and saving), [ADR 0022](../adr/0022-editor-key-bindings.md) (keys) and
[ADR 0023](../adr/0023-indentation-from-editorconfig.md) (indentation)

- Code, plain text and the sources of previews (Markdown, HTML, SVG, CSV, cookie jars, notebooks, Mermaid, PEM) are
  edited in their tab. Images and diffs stay read-only.
- A tab with unsaved changes shows a dot before its name (`● main.py`). Undoing back to the saved text removes it.
- **File → Save** (Ctrl+S, Cmd+S on macOS) saves the selected file, **File → Save All** (Ctrl+Alt+S, Cmd+Option+S)
  every file with unsaved changes. In a terminal, Ctrl+S goes to the shell; Save All and Cmd+S work there too.
- Saving writes the file in place: permissions stay, a symbolic link stays a link and its target is written. The
  file's line endings are kept (LF, CRLF or CR; a file with mixed endings is written with the ending of most of its
  lines). Nothing else is changed (no trimmed whitespace, no added final newline). If saving fails, an error says why
  and the tab keeps its unsaved changes.
- Undo (Ctrl+Z) and redo (Ctrl+Shift+Z), also in the context menu (below), cover the text only; typing without a
  pause of half a second is one step. The last 100 steps are kept ([ADR 0020](../adr/0020-editing-and-saving-files.md)).
- Soft wrap: one user-wide switch wraps long lines at the visible edge in every editor of every window (toolbar
  button, context menu, Shortcut+Alt+Z; off by default, remembered; [soft-wrap.md](soft-wrap.md)).
- Highlighting follows typing once it pauses (150 ms, 600 ms for very large files), computed in the background.
- Editing keys act while the text has the focus; Shortcut is Ctrl, Cmd on macOS. Each command is one undo step (Enter
  and a Tab within a line merge with the typing around them, like typed characters). Keys that change the text do nothing in a
  read-only view.

  | Key | What it does |
  |-----|--------------|
  | Enter, Shift+Enter | Replaces the selection by a line break and the indentation of the line up to the caret. After an opening `{`, `[` or `(` (spaces before the caret ignored) the new line gets one more level; if the closing bracket follows the caret, it moves to a line of its own with the old indentation, the caret on the line between. |
  | Tab | Within one line: replaces the selection by a tab or by spaces up to the next indentation stop. Over several lines: indents every non-empty line it touches by one level and keeps them selected. |
  | Shift+Tab | Removes one level (a tab, or up to one level of spaces) from every line the selection or caret touches. |
  | Shortcut+D | Duplicates the selection after it and selects the copy; without a selection, copies the line below and moves the caret along. |
  | Shortcut+Y | Deletes the lines the selection or caret touches; the caret keeps its column on the line that takes their place. |
  | Alt+Shift+Up / Down | Moves those lines above the previous / below the next line, with the selection. |
  | Cmd+Left / Right, Option+Left / Right, Cmd+Up / Down (macOS) | Line start / end, word left / right, text start / end; with Shift they extend the selection. Also in the side-by-side diff and read-only views. |
  | Option+Up / Down (macOS) | Start / end of the paragraph, then of the previous / next one. |
  | Option+Backspace / Delete, Cmd+Backspace / Delete (macOS) | Delete a word, or to the line start / end (one character when already there); with a selection, just the selection. |
  | Shortcut+/, Shortcut+Shift+7 | Comments the touched non-blank lines out, or back in if all of them are commented (see below). Shortcut+/ is matched by the character, so it also works where `/` is Shift+7; Shortcut+Shift+7 works on every layout. |
  | Shortcut+F | Opens the find bar (below). |
  | Shortcut+R | Opens the find bar with the row for replacing. |
  | F3 / Shift+F3 | Selects the next / previous match; opens the find bar if needed, with the focus staying in the text. On macOS keyboards F3 needs Fn. |
  | Shortcut+G | Asks for `line` or `line:column` (1-based; shows the caret's position) and moves the caret there, scrolling it into view. Numbers beyond the text go to its last line or the line's end; other input does nothing. |

  A selection that ends at the start of a line does not touch that line.
- Context menu ([ADR 0108](../adr/0108-code-editor-extensions-and-context-menu.md)), in every code editor: code and
  plain text, the sources of previews, `.http`, Gradle, shell script, `.env` and `.gitignore` views. Items: **Undo**,
  **Redo** | **Cut**, **Copy**, **Paste**, **Select All**, each showing its keys (which keep working as before, once) |
  **Soft Wrap** (a check item), then, after a separator, the items of window features for the caret's line and column (`CodeEditorExtensions`; no
  separator without such items). The menu is built anew each time it shows: Undo and Redo need history and an editable
  text, Cut a selection in an editable text, Copy a selection, Paste text on the clipboard and an editable text,
  Select All some text; read-only views (invalid encoding) can only copy and select. A right-click (Ctrl+click on
  macOS) outside the selection first moves the caret there, inside the selection it keeps the selection; in the gutter
  (line numbers, markers, columns) it neither moves the caret nor opens the menu. The Menu key
  and Shift+F10 open the menu below the caret (JavaFX on Linux turns neither into a context-menu request, so the
  editor binds them itself). Editors in dialogs (`CodeEditors.text`, `TextAreaEditor`) have no context menu.
- Indentation: tabs or spaces and the size come from `.editorconfig` (`indent_style`, `indent_size`, `tab_width`),
  each value not set there from the file's own indentation, else the language's default: tabs for Makefiles (recipe
  lines must start with one), 4 spaces for everything else. They are read when the file is opened, and again when
  it is renamed in the explorer (with the default of the viewer it opened in, until it is opened again). A global
  `[*]` section with `indent_style = space` therefore makes Makefile recipes use spaces unless a `[Makefile]` section
  says otherwise.
  Saving does not apply other `.editorconfig` properties (no trimmed whitespace, no added final newline).
- Comments per language: `#` in Python, YAML, shell scripts, PowerShell, Dockerfiles, Makefiles, config files (`.cfg`,
  `.conf`, …), ignore files, `.git-blame-ignore-revs`, SSH config, Caddyfiles, `.env` and TOML files; `;` in INI
  files; `--` in SQL; `%%` in Mermaid; `//` in Kotlin, Java, JavaScript, TypeScript, JSX, TSX, SCSS, LESS, Sass, Bicep
  and KQL; `/* */` in CSS;
  `<!-- -->` in XML, HTML, Markdown, MDX, Vue and Svelte files and SVG; none in JSON, CSV, cookie jars, PEM files,
  notebooks and plain text. Line comments go after the indentation the lines share, followed by a space, and
  uncommenting removes that space too. Languages with only block comments wrap each line's content instead
  (`/* a: b; */`, `<!-- text -->`) after the line's own indentation; a line counts as commented if it is one block
  comment.
- The find bar (top of the view, also in read-only views): the query, toggles for **Aa** (match case), **W** (whole
  words) and **.*** (regular expression), a counter ("3 of 12", "12 results", "No results", "Search took too long",
  or why a regular expression is invalid), previous / next and close. Shortcut+F takes a selection within one line as the query and
  focuses the query; typing it selects the first match at or after the selection. Enter and F3 go to the next match,
  Shift+Enter and Shift+F3 to the previous one, wrapping around; the match is selected and scrolled to. All matches
  are marked, the selected one stronger, over the syntax colours; the marks follow edits once typing pauses. Escape
  (in the bar or the text) closes it and the focus goes back to the text.
  - Limits: a search gives up after 200 ms ("Search took too long", e.g. for `(a+)+\1b`) and is then not repeated
    while the text is typed, only when the query or an option changes. At most 10,000 matches are marked and counted
    ("1 of 10000+"); next and previous wrap around within them. In texts above 1 MiB the query is searched once
    typing it pauses (300 ms), or right away on Enter or F3.
  - Whole words: a match that starts with a letter, digit or `_` must not follow one, and one that ends with such a
    character must not be followed by one. Regular expressions are Java's, with `^` and `$` at line breaks; empty
    matches are skipped when finding.
  - Replacing (Shortcut+R; disabled in read-only views): **Replace** (or Enter in the replacement) replaces the selected
    match and selects the next; without a selected match it only selects the next. **Replace All** replaces every match
    (also beyond the marked ones), each on its own so that the text between them keeps its colours, in one undo
    step, and the counter says how many; with regular expressions it also replaces empty matches, so `^`
    prefixes every line. With regular expressions, `$1` or `${name}` insert groups and `\n`, `\t`, `\\` and `\$` a
    line break, a tab, a backslash and a dollar sign; otherwise the replacement is taken literally. An invalid
    replacement (e.g. `$2` without a second group) is shown in the counter and changes nothing.
  - Shortcut+F and Shortcut+R in the bar switch the replacing row off and on and keep the query.
- When the file changes on disk:
  - without unsaved changes, the tab shows the new text, changing only what differs: caret, scroll position and undo
    history stay, and the reload can be undone;
  - with unsaved changes, they stay and a banner says "*file* changed on disk." with **Reload** (show the file's
    text) and **Keep mine** (keep editing; the tab stays dirty, also when undone back to the last save, and the next
    save writes over the file). Saving while the banner shows writes over the file as well;
  - the file's content after our own save is no change, also after typing on; a file changed to exactly the text
    the tab holds makes the tab clean, without a banner.
- When the file is deleted (or can no longer be shown) while its tab has unsaved changes, the tab stays with the banner
  "*file* was deleted on disk; saving recreates it." Saving creates the file again, not its folder: if the folder is
  gone too, saving shows an error. Without unsaved changes, the tab closes.
- Closing tabs with unsaved changes (×, middle click, any context menu entry) asks once for all of them: **Save**,
  **Don't Save** or **Cancel**. The files are listed by their path in the project (in full outside of it), so two
  `build.gradle.kts` tabs can be told apart. Closing the window asks the same for all its files, and so does quitting on macOS.
  This comes before the question about tabs that still run something ([editor-tabs.md](editor-tabs.md)).
- Previews follow the unsaved text once typing pauses while the user-wide Live Preview switch is on (the default);
  with it off they show the saved text and render again when the file is saved or changes on disk, or when Keep mine
  takes the file's new text as the saved one ([live-preview.md](live-preview.md), [previews.md](previews.md)).
- Files a tool generates, known by their exact name in any case (`uv.lock`, `poetry.lock`, `pdm.lock`,
  `Pipfile.lock`, `Cargo.lock`, `package-lock.json`, `yarn.lock`, `pnpm-lock.yaml`, `Gemfile.lock`, `composer.lock`, `.terraform.lock.hcl`;
  `GeneratedFiles`), show a blue information banner: "*file* is generated by *tool* from *source*; change the source
  and run "*command*" instead of editing this one." (e.g. uv, `pyproject.toml`, `uv lock`). It shows in every text
  view (code, plain text, preview sources, not diffs), below the find bar and above the other banners. **Dismiss**
  hides it for the tab and gives the focus back to the text; reloads keep it hidden. The file stays editable and
  saves as usual. A rename or move decides again: while the new name is the same tool's file (a moved folder, a
  case-only rename) nothing changes, another tool's name shows the banner for that tool, an ordinary name removes it.
- Files are read as UTF-8, else as Windows-1252 ([ADR 0098](../adr/0098-windows-1252-fallback.md)). A Windows-1252
  file is edited and saved as Windows-1252, with the blue banner "*file* is not valid UTF-8: it is opened and saved
  as Windows-1252." and a **Convert to UTF-8** button: it makes the tab dirty without changing the text, hides the
  banner, and the next save writes UTF-8. The status line's encoding item offers the same conversion in a menu, and its
  line endings item converts LF and CRLF ([status line](status-line.md)). Saving a character Windows-1252 cannot store
  (e.g. an emoji) fails with the
  error "*file* could not be saved. Line *n* contains '*c*' (U+*XXXX*), which Windows-1252 cannot store. Convert the
  file to UTF-8 first." and leaves the file as it is. The encoding follows the file on disk when it is read again
  (a reload, or the editor's own save coming back), unless a conversion is pending and the file is not UTF-8 yet;
  Keep mine keeps the view's encoding and a pending conversion. A file that is neither (bytes undefined in
  Windows-1252: `0x81 0x8D 0x8F 0x90 0x9D`) is shown read-only with the banner "*file* is not valid UTF-8; it is
  shown read-only."; those bytes show as replacement characters, and it is never saved. It becomes editable once it
  decodes on disk.
- Files always open in the editor, also when their git status is modified: the changed lines are marked in the
  gutter, following unsaved edits, and the read-only diff is shown on demand over the editor, which keeps its unsaved
  changes, caret and undo history meanwhile ([git-diff.md](git-diff.md)).
- Structure:
  - `text-editing`: `TextEncoding` (`decodeText`, `decodeTextLeniently`, `isTextSample`: UTF-8 or Windows-1252),
    `LineEnding` (detect, normalise, restore), `TextReplacement` (smallest replacement between two texts, mapping of
    positions), `DiskChange` (what a change on disk means for an edited file); the editing commands as `TextEdit`s of
    a text and `Selection`: `Indentation` (Enter, Tab, Shift+Tab, detection),
    `IndentStyle.forFile` with `EditorConfigIndent` (ec4j), `LineOperations`, `LineComments` with `CommentSyntax`,
    `TextSearch` (`SearchOptions`, find, replace, replace all), `parseGoTo` / `TextPosition`, `WordRules` (what a
    word is, for the status line's word counts).
  - `editor-core`: `EditableFileView` (`dirty`, `save()`, `showChanges(diff)`), `CodeView` (editable RichTextFX
    area with plain-text undo, banners styled by `code-view.css` (`generated-banner` for generated files,
    `encoding-banner` for Windows-1252 ones, whose encoding and line ending `SavedFormat` keeps, with `FileEncoding`),
    highlighting in the background with `changedSpanRange` from `StyleRanges.kt`, line numbers and change markers in
    its `Gutter`); `EditorContextMenu` (the context menu, `menuStates`); `EditorKeys.kt` (the
    editing keys as a wellbehavedfx `InputMap`, `applyEdit`, `applyEdits`), `FindBar` (matches overlaid on the token
    styles), `GoToLine` (dialog replaceable in tests); the viewers pass their `CommentSyntax` to the view.
  - `editor-area`: `EditorArea.save()`, `saveAll()`, `confirmCloseAll()`, `confirmSave` and `showError` (replaceable in
    tests), `OpenFile.dirty` for the title; `askToSave` / `SaveChoice` in `CloseConfirmation.kt`.
- Not yet implemented: encodings other than UTF-8 and Windows-1252 (no UTF-16, no byte order marks, `.editorconfig`'s
  `charset` is not read), Save As, autosave, an Edit menu or other ways to discover and rebind the keys, find in
  several files, smart indentation beyond brackets (e.g. after `:` in Python).
