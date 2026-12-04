# 0205. Ask Claude about commits or a file of one, by hash, when the sandbox sees the repository

- Status: accepted; extends [0204](0204-ask-claude.md), amends [0172](0172-commit-menu.md) (a last section in the
  commit menu)
- Date: 2026-12-04

## Context
Ask Claude ([ADR 0204](0204-ask-claude.md)) explains code from an editor. Reading an unfamiliar commit in the git log
is the same kind of question: what does this change do, and why. A Claude Code session in a Docker sandbox runs
`sbx run claude .` in the project folder and sees only that folder, `.git` included when the repository lives there.
The git log may show a repository whose root is above the project folder (`git rev-parse --show-toplevel` of a
subfolder), and a linked worktree or submodule keeps its git data where its `.git` file points.

## Decision
- **Two entry points**, both a submenu "Ask Claude" with one item, the editor's pattern: **Explain Commit** in the
  commit table's menu (**Explain Commits** with several selected; the menu's last section, after ADR 0172's), and **Explain Changes**
  in the changed-files tree of the commit details (a file, not a folder; after Copy Path). File History tabs (their own
  table, `FileHistoryView`), the push dialog and the working-tree window don't have them. Absent while `sbx` was not found; Ask Claude only
  reads, so a running operation or a busy repository does not grey it out.
- **By reference only:** the prompt names the full hash and the subject, for a file its path relative to the project
  folder (and the old path of a rename); Claude reads the commit with git in the sandbox. Merge commits ask to compare
  with the first parent, as the changed files and diffs do. Several commits are listed oldest first, one per line,
  asking what each changes and how they fit together; the selection need not be contiguous, so no range is named.
  No diff text is carried; only a list of about a thousand commits reaches the 100 KiB limit of ADR 0204 and is greyed
  out as "(larger than 100 KiB)".
- **Only when the sandbox sees the repository:** its root is the project folder or below it, and its git data is
  inside the project folder (`.git` a folder, or a `.git` file whose `gitdir`, and a linked worktree's `commondir`,
  resolve inside). Otherwise the item is greyed out with "(repository outside the project folder)". Real paths, as
  for files.
- **Seam:** `modules/git-log` does not depend on `modules/docker-sandbox`. The git log asks a `GitLogAskClaude`
  (`GitLogView.askClaude`, null = no Ask Claude) with a `CommitExplainRequest` (commits in table order); `ide` connects it to
  `AskClaude.problem`/`explain` with a `CommitQuestion`. Session choice, focus, waiting and pasting are ADR 0204's.

## Consequences
- A commit of a repository above the project folder or of a linked worktree whose main repository is outside cannot
  be explained; carrying `git show` output as text (as for unsaved files) would lift that, left in
  [ask-claude-later.md](../ideas/ask-claude-later.md).
- The check runs when a menu opens, on the FX thread: real paths and the `.git` file are read there, as the editor's
  item resolves its file's real path; the commit table builds its menu twice per opening.
- File History tabs could get the same items through the seam; not done yet.
- A repository whose objects come partly from outside the project folder (`objects/info/alternates`, from
  `git clone --shared` or `--reference`) counts as visible, but git in the sandbox cannot read those commits.
- The prompt trusts that the sandbox has git and the commit; a commit only in a remote ref is still
  in the object store, since the git log read it there.
