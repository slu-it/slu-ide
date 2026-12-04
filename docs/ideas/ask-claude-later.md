# Idea: Ask Claude, later

**Status:** idea, collected 2026-12-01 while planning Ask Claude ([ADR 0204](../adr/0204-ask-claude.md)); nothing
decided or built.

- **More prompts** in the Ask Claude submenu: review the selection, write tests for it, find usages, explain an error.
- **More entry points:** the explorer (Explain File for a file or folder), a terminal's selection (an error message),
  the text areas of the Translate and Read Aloud tabs (they are plain text areas without editor extensions today).
- **Commits the sandbox cannot see** (repository above the project folder, linked worktree of an outside
  repository): carry `git show` output as text, as for unsaved files ([ADR 0205](../adr/0205-ask-claude-about-commits.md)).
- **File History tabs:** Explain Commit and Explain Changes there too ([ADR 0205](../adr/0205-ask-claude-about-commits.md)).
- **A key binding** for Explain Selection.
- **Editable prompt wording** in Settings (a template per case).
- **Submitting automatically** when the session is at its input box. Left out on purpose: the screen check is a
  heuristic, and an Enter into a dialog answers it.
- **Sessions of other windows** or started outside Thoreau.
