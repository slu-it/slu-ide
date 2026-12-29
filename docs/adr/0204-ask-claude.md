# 0204. Ask Claude pastes prompts into sandbox sessions and never submits them

- Status: accepted; extended by [0205](0205-ask-claude-about-commits.md) (commits in the git log); amended by
  [0220](0220-thoreau-mcp.md) (the way back: agents open files and more)
- Date: 2026-12-01

## Context
Asking Claude Code about code in the editor meant copying a path and line numbers by hand into a Docker sandbox tab
("Claude Code N", [ADR 0010](0010-docker-sandbox.md)). Those tabs are terminals running Claude Code's TUI: there is
no API to send it a prompt, only the terminal's input. Typing into a TUI blind is risky: when Claude Code shows a dialog
(a tool permission, a question it asks, the `/model` picker), keys typed there answer it. Thoreau needs to know when
the session sits at its input box, and must not decide anything for the user.

A spike against Claude Code 2.1.333 in a pty (recordings in
`modules/docker-sandbox/src/test/resources/claude-code/`) measured:
- At startup it turns on bracketed paste (`ESC[?2004h`) and sets the window title `Claude Code`, then `✳ Claude Code`
  once idle; after the first prompt the idle title is `✳ <topic>`. While it works, the title starts with a spinner
  glyph (`◐`, `◑`). After `/exit` the title is empty and bracketed paste is off.
- Dialogs keep the `✳` title and bracketed paste: only the screen tells them from the input box. The input box is a
  `❯` line right under a rule of `─`, a second rule below it and one or two footer lines without a dialog hint
  ("Esc to cancel", "Enter to select", "Tab to amend").
- A bracketed paste never picks an option in a dialog, but in the question dialog it fills the free-text answer, and a
  later Enter would send it. A paste while Claude works lands in the input box, but a dialog may open mid-turn.
  Pastes right after the start are kept; 100 KiB arrive intact (shown as "[Pasted text #1 +N lines]").
- No other signal exists: no OSC 9/777 notification, no synchronized-output marks.

## Decision
- **Ask Claude ▸ Explain Selection / Explain File** in the code editors' context menu (a `CodeEditorExtension`,
  [ADR 0108](0108-code-editor-extensions-and-context-menu.md)), absent until `sbx` was found. It sends to this window's running sandbox
  session tabs only (Claude Code and Environment sessions; ended and closed ones don't count): none → a new session as
  the Docker Sandbox menu starts it; one or more → a chooser with the sessions and "New Session (…)", the last used
  preselected.
- **Paste only, never Enter.** The user reads, edits and submits the prompt. Thoreau pastes it as a bracketed paste
  (`TerminalProgram.paste`) with every C0 control except line feed and tab, DEL and C1 removed (`ExplainPrompt`), so
  text containing `ESC[201~` cannot end the paste and type keys.
- **Paste only at the input box.** `claudeState(title, bracketedPaste, ended, screen)` gives STARTING, READY, BUSY,
  DIALOG or ENDED from the spike's measurements; anything unrecognised on screen counts as DIALOG (wait). The screen
  part is a heuristic over Claude Code's layout, the only one available.
- **A quiet period.** `PromptDelivery` pastes only after the session was READY for 300 ms with no change of title,
  mode or screen: the terminal's emulator thread can have drawn a new screen without yet setting the new title when
  the FX thread reads both (`TerminalProgram` applies the latest title and mode before every screen notification, but
  nothing marks the end of one update). This is a time-based heuristic, chosen because no exact signal exists.
- **Waiting is visible and cancellable**: a background-task row "Waiting for Claude Code N"; the prompt is dropped
  when the row is cancelled or the session ends or its tab closes; a new request for the same session replaces it.
- **Focus:** at the user's click the chosen (or newly started) session's tab is selected and its terminal focused,
  as every terminal tab takes the focus when shown. Afterwards nothing is selected or focused, whether the paste comes
  at once or after a wait, so the user's typing (and Enter) never moves into the terminal by surprise.
- **What is sent:** a saved file inside the project folder (the sandbox mounts it) as a reference only: relative path
  and 1-based lines (columns for part of one line). An unsaved project file, a file outside the project (scratches,
  library sources: only its name, never the host path) or text without a file goes as text, up to 100 KiB. Fixed
  wording, no setting. Amendment 2026-12-04: plain-text files (`ExtensibleCodeEditor.plainText`) and Markdown (by
  name) are asked about as text ("what it says and what it is for"), every other file as code, the split Read Aloud
  uses ([ADR 0128](0128-read-aloud-in-editors.md)).
- `modules/terminal` exposes `TerminalProgram` (`Terminals.program(tab)`) for this: window title, bracketed-paste mode,
  ended, screen lines, screen-change notifications and paste, all on the FX thread.

## Consequences
- Amendment 2026-12-29: Ask Claude now has a way back. The agent of a sandbox session can show a file, hand over a
  scratch and notify the user over Thoreau MCP ([ADR 0220](0220-thoreau-mcp.md)).
- The readiness rule is tied to Claude Code's TUI (measured on 2.1.333, both renderers). A new layout makes READY rarer,
  never wrong in the unsafe direction: a prompt then waits until the user cancels it. The recordings and
  `ClaudeStateTest` are the place to update.
- The rule is tested on pyte renders of the recordings; that JediTerm's screen gives the same READY was checked in the
  real app on 2026-12-02 (Claude Code 2.1.334 through a stand-in `sbx`: it waited through the folder-trust dialog and
  a release note, then pasted), not by an automated test.
- A paste can still land in a dialog that opens within the quiet period after the check; it is never submitted.
- Sessions started outside Thoreau or in another window cannot be chosen.
- Unchecked in the sandbox: real `sbx` (output before Claude Code starts, Environment sessions) and macOS.
- Left for later: other prompts, more entry points (explorer, terminal selection, Translate and Read Aloud texts), a
  key binding, auto-submit: [ask-claude-later.md](../ideas/ask-claude-later.md).
