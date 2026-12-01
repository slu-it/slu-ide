# Claude Code screen recordings

Fixtures of `ClaudeStateTest` (`dev.sluide.dockersandbox.ask`): what the terminal showed while Claude Code 2.1.333
ran, recorded in a spike on 2026-12-01 (driver: pty, 120x40, `TERM=xterm-256color`, `claude --model haiku`, screens
rendered with pyte 0.8.2). Paths are scrubbed: `/SCRATCH___` and `/…/-USERS-PROJECT___/SESSION___/…`; "Claude Team" is only a plan name.

Each `*.screens.txt` holds blocks of 40 screen lines. A block starts with
`=== <label>  [title='<window title>' bp=<True|False>] @<seconds>s ===`: `bp` is whether bracketed paste mode
(`?2004h`) was on, the title is the last OSC title.

| File | Case |
|---|---|
| `c1-lifecycle` | `--dangerously-skip-permissions`: startup, idle, `sleep 8` via Bash, idle, `/exit` (exit 0) |
| `c2a-permission` | `--permission-mode default`: a `touch` prompt opens the permission dialog, paste, Esc |
| `c2a-permission-classic` | same with `CLAUDE_CODE_NO_FLICKER=0` (classic renderer, no `?1049`) |
| `c2b-askuserquestion` | an AskUserQuestion dialog, paste, Esc |
| `c2c-model` | the `/model` picker, paste, Esc |
| `c3b-paste-40lines` | 40 lines pasted at the idle prompt (ran in the classic renderer) |
| `c4-paste-busy` | paste while `sleep 8` runs |
| `c6a-paste-at-0.05s` | paste 0.05 s after spawn |

## The fake contract: the state each dump shows

The expected table is in `ClaudeStateTest` (`RECORDED`), measured by the spike's reference rule with `ended` false:

- `c1-lifecycle`: startup 0.15 s STARTING (no title, bp off); idle and after the answer READY; the two busy dumps
  (`◐ ...`) BUSY, the dump after them READY; the two dumps after `/exit` STARTING (bp off again; `ended` comes
  from the process, not the screen).
- `c2a-permission`, `c2a-permission-classic`, `c2b-askuserquestion`, `c2c-model`: "idle before prompt" READY; every
  dump from the dialog shown until after the paste DIALOG (title keeps `✳`, bp stays on); after Escape READY.
- `c3b-paste-40lines`: all READY (the pasted text sits in the box).
- `c4-paste-busy`: idle READY; the three dumps while `sleep` runs BUSY (`◑`/`◐` title); afterwards READY.
- `c6a-paste-at-0.05s`: all READY.
