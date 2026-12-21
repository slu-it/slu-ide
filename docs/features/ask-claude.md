# Ask Claude

**Module:** `modules/docker-sandbox` (`AskClaude` in `dev.sluide.dockersandbox`, the rest in package
`dev.sluide.dockersandbox.ask`), using `TerminalProgram` from `modules/terminal`; wiring in `ide` (`WindowTools`; for the git log `GitLogClaude`);
decisions in [ADR 0204](../adr/0204-ask-claude.md) and, for the git log, [ADR 0205](../adr/0205-ask-claude-about-commits.md)

Ask Claude puts a prompt about the code in an editor into a Claude Code session of a Docker sandbox
([docker-sandbox.md](docker-sandbox.md)). It never sends the prompt: the user reads, edits and submits it with Enter.

## Entry point
- The context menu of every code editor (project files, scratches, library sources; not decrypted files) has the
  submenu **Ask Claude** with one item: **Explain Selection** with a selection, **Explain File** without one.
- The submenu is there only once `sbx` was found (the check of the Docker Sandbox menu).
- With no running session and no new one possible, the item is disabled and says why, e.g. "Explain Selection (No
  folder is open.)". A prompt that carries more than 100 KiB of text is disabled as "(larger than 100 KiB)".
- In the git log ([git-log.md](git-log.md)), not in its File History tabs: **Ask Claude ▸ Explain Commit** in the commit
  table's menu (Explain Commits with several selected; the last section) and **Ask Claude ▸ Explain Changes** in the menu of the
  commit's changed files (a file, not a folder). Both are greyed out as "(repository outside the project folder)" when
  the sandbox cannot see the repository: its root above or beside the project folder, or its git data elsewhere (a
  linked worktree of a repository outside, a `.git` file pointing outside); like the editor's item, they also say why
  no session can be asked, e.g. "Explain Commit (Docker sandboxes run only …)" in the home folder. They stay enabled while a git operation
  runs.
- No key binding.

## Which session
- Sessions are this window's running Docker sandbox tabs ("Docker Sandbox N", Claude Code and Environment alike); ended
  and closed ones don't count, nor sessions started outside Thoreau or in another window.
- **No session:** a new one starts exactly like Docker Sandbox → New Session, with the same errors.
- **One or more:** a dialog "Ask Claude" asks "Which session should explain this?" and lists the sessions, then
  "New Session (Claude Code)" (or "(Environment)" when the folder has `sbxenv.yaml`; shown with the reason and not
  choosable when a new session cannot start). The session used last is preselected while it runs, else the newest.
  Ask (or Enter, or a double-click) sends; Cancel or closing the dialog does nothing. A session that ends or whose tab
  closes while the dialog is open gets nothing.

## Sending
- At the click, the chosen tab is selected and its terminal gets the focus. If Claude Code sits at its input box, the
  prompt is pasted after a short quiet moment (0.3 s).
- Otherwise (starting, working, or showing a dialog) the prompt waits: a background task "Waiting for Docker Sandbox N"
  shows (with ✕ to cancel), and the prompt is pasted as soon as the input box is back. The paste never selects the tab
  or moves the focus. The prompt is dropped when the session ends or its tab is closed; asking again
  for the same session replaces the waiting prompt.
- Text already typed in Claude Code's input box stays; the prompt is pasted at the cursor. Longer prompts show as
  "[Pasted text #1 +N lines]" there.

## The prompt
Fixed wording; paths relative to the project folder; lines and columns 1-based. Files are asked about as code,
except plain-text files (those the editor shows without highlighting: `.txt`, and also languages Thoreau does not
highlight), Markdown (`.md`, `.markdown`) and AsciiDoc (`.adoc`, `.asciidoc`), which are asked about as text
(as Read Aloud tells them apart, except that Read Aloud does not offer AsciiDoc yet): "Explain what the text in
docs/a.md, lines 12-40, says and what it is for." / "Explain what docs/a.md says and what it is for." / "Explain
what this text from notes.txt (not in the project) says:" and the text; unsaved changes as for code, with "text"
and "says and what it is for". The code
wordings:
- A saved file in the project folder, by reference only (the sandbox sees the file): "Explain what the code in
  src/Foo.kt, lines 12-40, does and why it exists." / "…, line 12 (columns 5-31), …" / "Explain what src/Foo.kt does
  and why it exists."
- A file with unsaved changes: "Explain what this code from src/Foo.kt (unsaved changes; lines 12-40 of the editor)
  does and why it exists:" followed by the text.
- A file outside the project (scratch, library source): "Explain what this code from Foo.java (not in the project)
  does:" and the text; only the file name, never its path on the host.
- Text without a file: "Explain the following text:" and the text.
- A commit, by its full hash and subject: "Explain commit 1a2b…9f (\"Fix the parser\"): what it changes and why." In a
  repository below the project folder: "… of the repository in libs/x: …" (also for several commits). A file of it, path relative to the project
  folder: "Explain the changes commit 1a2b…9f (\"Fix the parser\") made to src/Foo.kt (renamed from src/Bar.kt): what
  they do and why." A merge commit adds "It is a merge commit: compare it with its first parent." No diff text is
  pasted; Claude reads the commit with git in the sandbox.
- Several commits, oldest first: "Explain these 3 commits, oldest first: what each changes, how they fit together and
  why." and one line per commit, "- 1a2b…9f (\"Fix the parser\")", a merge commit's line ending in "(merge commit:
  compare it with its first parent)". Above 100 KiB the item is greyed out "(larger than 100 KiB)".
- Control characters are removed from the prompt before it is pasted.

## Structure
`AskClaude` (constructed by `WindowTools` with its collaborators; `editorExtension`), `AskClaudeExtension` (menu),
`AskClaude.sessionPicker` (a replaceable `SessionPicker` answering a `SessionChoice`; by default
`FxAskClaudeDialogs` with its `SessionChooser` dialog), `SandboxSessions` (the sessions seam over
`DockerSandbox`), `explainSource` and `ExplainPrompt` (prompt), `CommitQuestion`, `AskClaude.problem`/`explain` and
`repositoryInProject` (commits; the git log's `GitLogAskClaude` seam is connected in `ide` by `GitLogClaude`), `claudeState`
(readiness), `PromptDelivery` (waiting and pasting), `DockerSandbox.sessions` (`SessionTabs`).

## Not checked in the sandbox
Real `sbx` (what it prints before Claude Code starts, Environment sessions) and macOS.
