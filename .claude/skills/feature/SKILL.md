---
name: feature
description: Use when the user describes a new Thoreau feature or a bigger change to plan (often vague, "grill me", "plan the next integration"). Plans in plan mode by asking about the details until the spec is closed, suggests extras, writes a plan of Sonnet-sized packages, then builds it with the delegate skill.
---

# Planning and building a feature

The user usually has a rough idea and wants to be asked about the details instead of having them guessed. Ask; don't
decide what is theirs to decide. Decide yourself what follows from the code, the ADRs or an obvious default, and say so.

## 1. Plan mode
Enter plan mode (`EnterPlanMode`) unless the session already is in it. Nothing but the plan file changes until the
user approves.

## 2. Orient
- Read `docs/ui-conventions.md` (and `docs/safety.md` when the feature touches files, runs commands or
  handles secrets), then grep `docs/index.md` for the feature's words and read only the ADRs and feature pages of the
  matching rows.
- Wide research goes to `explorer`, with numbered questions, what the answer feeds into and how thorough to be;
  read the few files that matter yourself. How a foreign tool behaves (a server, a CLI, a library the design rests
  on) goes to `spiker` before the plan decides on it (`delegate` skill, "Spiker brief").
- Look for what can be reused: a similar view, tool, dialog or runner the feature should behave like (when the user
  names one, read it).

## 3. Suggest
When the user asks for ideas or the request is open ("any other formats?", "what else would help?"), offer a short
list of concrete extras with one line each, marked as optional. Extras the user wants to keep for later go to
`docs/ideas/`.

## 4. Ask until nothing is open
Use AskUserQuestion in rounds of up to four questions, each with 2-4 concrete options, the recommended one first.
Questions stand on their own (name the thing asked about). Go through what applies:
- behavior and corner cases: empty, huge, invalid, unsaved, concurrent, missing tools, errors shown how;
- layout and defaults: where it lives, what is selected or expanded first, labels, dark theme look;
- entry points: menus, context menus, explorer, editor, toolbar buttons;
- key bindings: check `docs/features/keyboard-shortcuts.md` for free keys first;
- persistence: nothing, per window, per project (`~/.sluide/projects`), shared (`~/.sluide/shared.json`), settings;
- platforms: macOS behavior (the user's platform), Linux;
- naming in the UI, and what is explicitly out of scope. A game modelled on a specific title gets its own name and
  look; briefs give no dimensions or shapes taken from the original.
Stop when the answers leave no design question. A follow-up round is fine; asking what the code already answers is not.

## 5. Plan file
Write the plan to the plan file plan mode names:
- **Context**: the user's request in their words, the problem it solves.
- **Decisions**: every answer from the rounds, as the spec; out-of-scope items and where they go.
- **Packages**: split and sized as the `delegate` skill says ("Packages and model"); per package the model, files,
  test levels and docs (feature page, ADR, index, keyboard shortcuts).
- **Interactions**: frozen signatures are not enough; decide how the packages behave together, or reviews find it one
  round at a time. For every hook between packages state: the coordinate or offset space of each value (whole document
  or the shown part, source or rendered, local or scene); which actions count as the user's (scroll, navigation, click)
  and which are the app's own, and who is told about each; who owns which keys and the focus when two packages add
  controls to one view (a text field must keep Space and Escape); the lifecycle (who stops background work on dispose,
  what survives a reload); for a cache or state two packages read (a toolchain lookup, a trust answer), who clears it
  and how every reader hears of it (the Rust round's Retry reached only one side until the cross-package review),
  and what resets it when the user changes the answer it came from (a cached "untrusted" stayed after Trust). Add
  the hooks these need (a user-scroll list, a navigation list, `onDispose`) to the frozen signatures up front.
- **Order**: what runs in parallel worktrees, what waits.
- **Verification**: targeted tests per package, the real-app checks and the final gate as in the `delegate` skill,
  and what cannot be checked in the sandbox.
- **Network**: a feature that downloads (models, packages) names every host the sandbox must allow, redirect targets
  included (a download host often redirects to a CDN host), and asks the user once before the round starts. The
  real-model or real-service check runs right after the engine package, before packages build on its assumptions.
  A feature around an external server (a language server, a protocol) records the server's traffic for the cases
  the tests will fake, in the spike (`spiker`) or the engine package (`docs/testing.md`, "Fakes of external
  servers"). The plan names the owner package that commits the recordings and their fake contracts (the engine
  package writes the contracts itself when it records), and the briefs of the packages with fakes cite them.
Then `ExitPlanMode`.

## 6. Round note
After approval, write one project memory note for the round: the plan file path, the decisions, and a progress line
updated after each package, so a later session can continue. The progress line keeps the clock time each step of a
package started and ended (brief, implementer report, each review and fix round, mutation runs, merge, real-app
check), so the final report's timings survive compactions. A session that resumes a round first checks in
`git log` which packages have landed (the note can lag behind), and does not ask again what the note or the plan
file already decided. When the round is done:
- lessons for agents go where the agent that needs them reads them, not into memory: a rule for code or tests as one
  line in `.claude/rules/` (loaded with the files it governs), the story behind it once in `docs/testing.md` or the
  ADR, a step of the workflow in `.claude/skills/`, role behavior in `.claude/agents/`; don't copy one lesson into
  several files;
- what only the user can check or decide (macOS, Windows, what the sandbox blocks, open decisions) goes into
  `docs/todos/human-todos.md` as checkboxes, a new section at the top in that page's format, committed with the
  round; agent-side leftovers (known test and mutation gaps, flakes, code-level limits) into the `open-follow-ups`
  memory note;
- delete the round note and its `MEMORY.md` line. ADRs, feature pages, the plan file and git keep the rest.

## 7. Build
Load the `delegate` skill and run the round as its "Order of a round" says. Then report what was built, the commits,
Sonnet/Opus implementer counts, review Nits dropped, what was not verified (pointing to the new
`docs/todos/human-todos.md` section), and the timings: a table per package from the round note's clock times
(implementing, reviews and fixes, mutation runs, waiting for a merge) and the round's total, with where most of the
time went.
