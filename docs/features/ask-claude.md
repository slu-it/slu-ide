# Ask Claude

**Module:** `modules/docker-sandbox` (`AskClaude` in `dev.sluide.dockersandbox`, the rest in package
`dev.sluide.dockersandbox.ask`), using `TerminalProgram` from `modules/terminal`; wiring in `ide` (`WindowTools`);
decision in [ADR 0204](../adr/0204-ask-claude.md)

Ask Claude puts a prompt about the code in an editor into a Claude Code session of a Docker sandbox
([docker-sandbox.md](docker-sandbox.md)). It never sends the prompt: the user reads, edits and submits it with Enter.

## Entry point
- The context menu of every code editor (project files, scratches, library sources; not decrypted files) has the
  submenu **Ask Claude** with one item: **Explain Selection** with a selection, **Explain File** without one.
- The submenu is there only once `sbx` was found (the check of the Docker Sandbox menu).
- With no running session and no new one possible, the item is disabled and says why, e.g. "Explain Selection (No
  folder is open.)". A prompt that carries more than 100 KiB of text is disabled as "(larger than 100 KiB)".
- No key binding.

## Which session
- Sessions are this window's running Docker sandbox tabs ("Claude Code N", Claude Code and Environment alike); ended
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
- Otherwise (starting, working, or showing a dialog) the prompt waits: a background task "Waiting for Claude Code N"
  shows (with ✕ to cancel), and the prompt is pasted as soon as the input box is back. The paste never selects the tab
  or moves the focus. The prompt is dropped when the session ends or its tab is closed; asking again
  for the same session replaces the waiting prompt.
- Text already typed in Claude Code's input box stays; the prompt is pasted at the cursor. Longer prompts show as
  "[Pasted text #1 +N lines]" there.

## The prompt
Fixed wording; paths relative to the project folder; lines and columns 1-based:
- A saved file in the project folder, by reference only (the sandbox sees the file): "Explain what the code in
  src/Foo.kt, lines 12-40, does and why it exists." / "…, line 12 (columns 5-31), …" / "Explain what src/Foo.kt does
  and why it exists."
- A file with unsaved changes: "Explain what this code from src/Foo.kt (unsaved changes; lines 12-40 of the editor)
  does and why it exists:" followed by the text.
- A file outside the project (scratch, library source): "Explain what this code from Foo.java (not in the project)
  does:" and the text; only the file name, never its path on the host.
- Text without a file: "Explain the following text:" and the text.
- Control characters are removed from the prompt before it is pasted.

## Structure
`AskClaude` (constructed by `WindowTools` with its collaborators; `editorExtension`), `AskClaudeExtension` (menu),
`AskClaude.sessionPicker` (a replaceable `SessionPicker` answering a `SessionChoice`; by default
`FxAskClaudeDialogs` with its `SessionChooser` dialog), `SandboxSessions` (the sessions seam over
`DockerSandbox`), `explainSource` and `ExplainPrompt` (prompt), `claudeState`
(readiness), `PromptDelivery` (waiting and pasting), `DockerSandbox.sessions` (`SessionTabs`).

## Not checked in the sandbox
Real `sbx` (what it prints before Claude Code starts, Environment sessions) and macOS.
