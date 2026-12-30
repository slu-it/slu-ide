# Safety: the user's files, commands and secrets

Thoreau runs inside the user's projects. These are the conventions for new code, taken from the features that follow
them; a feature that deviates says why in its ADR. Known deviations are listed at the end. There are no shared helpers
for any of this: the named functions are patterns to copy (most are `private` or `internal`).
The short form that loads with production code is `.claude/rules/safety.md`; keep the two in line.

## Files
- Never overwrite or lose a file silently. Moves and renames never replace (no `REPLACE_EXISTING`); clashes are
  skipped after a question (ADR 0073). A name the user typed that is taken is refused ("already exists"); a name the
  app generates (copies `-copy`, `-copy2`, ... before the first extension, ADR 0092; scratch files) is created with
  `CREATE_NEW` and retried under the next name. The Markdown editor's Paste Image dialog refuses a taken name the same
  way and writes with `CREATE_NEW`, so a name taken meanwhile is an error, never an overwrite (ADR 0206).
- Replacing an existing target the app picked (export, Convert to ▸) asks "Replace X?" ("Replace N files?" for an export
  of several) with Cancel as the default, then writes a temp file and moves it with `ATOMIC_MOVE`, keeping the
  permissions (`writeReplacing` in `modules/editors/editor-preview/.../FileExport.kt`, `writeAtomically` in
  `ide/.../conversions/AtomicWrite.kt`; ADR 0058, 0115). Editor Save writes in place by decision (ADR 0020).
  The copies Open Schema makes of bundled and downloaded schemas in the app-owned `~/.sluide/schema-copies/` are
  replaced without asking, through the same temp file and `ATOMIC_MOVE` (ADR 0200).
- Unsaved editor content: an action that reads the file from disk either asks ("Save and <Verb>",
  "<Verb> Saved Version", Cancel; ADR 0089) or says it uses the saved file. Git operations that change files first
  ask through `EditorArea.saveBeforeGitChange` (Save, "<Action> Anyway", Cancel; ADR 0041, 0042).

## Destructive actions
- Deleting, removing, resetting, dropping, pruning, killing and force operations ask first. The text names what is
  lost and that it is permanent; Cancel is the default button and has the focus, so Enter keeps the data (copy
  `cancelFirst` in git-log's `RefDialogs.kt`, or the explorer's `DeleteConfirmation`). Reversible actions (start,
  stop, fetch, plain push) do not ask.
- Branch protection: force push and remote delete are refused for branches named `main` and `master`
  (`isProtectedBranch`; ADR 0049, 0078) and use `--force-with-lease` with the expected hash. Reword is refused for
  every commit on the default branch (`origin/HEAD` of each remote, else `main`/`master`; ADR 0100).

## Running what the project configures
- Code or tools the project configures that would run without an explicit click (on open, on a file change, on
  save: git status with its filters and hooks, Gradle's task list) register a `ProjectTrustCheck` and run only after
  `ProjectTrust.allows(id)` / `awaitAllows` (ADR 0053). An explicit Run by the user needs no trust check (ADR 0089).
  Reading or rendering project files (previews, parsers) is not running them. A new integration's ADR lists what it
  runs without a click.
- A tool started outside the project folder must not pick up a configuration above its working folder: rust-analyzer
  runs in an app-owned folder under `~/.sluide/cache/rust-analyzer` and loads the nearest `rust-project.json`,
  `.rust-project.json` or `Cargo.toml` above it (measured; a `rust-analyzer.toml` above was not read), so that folder
  holds an empty stopper project, rewritten before each start; when it cannot be written rust-analyzer does not start
  (ADR 0215).
- Values from the user or the project never become shell code. Background CLI calls (git, the Docker tab) get
  argument lists through `ProcessBuilder`, never a shell string; names starting with `-` are refused and git writes
  use `--end-of-options` (ADR 0041). Commands shown in a terminal (`$SHELL -l -i -c`, ADR 0087) quote every value
  (`ShellWords.quote` in `command-runs`; docker's `shellQuoted`); typed arguments are tokenized, never expanded.
- Background CLI calls are never interactive (`GIT_TERMINAL_PROMPT=0`, `GIT_EDITOR=false`, ssh `BatchMode`; ADR 0043)
  and have a timeout or a cancel. Runs in a terminal are interactive by design (ADR 0087) and have Stop. Neither runs
  on the FX thread.
- The one exception to "never interactive": the git log's fetch and push calls let ssh ask for a key's passphrase or
  about an unknown host through Thoreau's own dialogs, over its askpass helper (`SshPrompts`, ADR 0194), never on a
  terminal; password logins are turned off there (unless the user set their own ssh command), and every other prompt
  gets no answer.

## Secrets
- Never log secrets, stdin, HTTP bodies, headers or query strings; name tasks without paths that could hold tokens
  (ADR 0060, 0061). Remote URLs can carry credentials: never show or log them (ADR 0076).
  The command log masks the userinfo of URL arguments, also inside an argument (`-c remote.origin.url=https://…`,
  `url=…`), and of URLs in git's messages (`scheme://***@host`). Known limit: only URL userinfo is masked, so a
  header-style value (`-c http.extraHeader=Authorization: …`) would be logged as given; no code passes one. The one
  place a remote URL is shown is the git log's Change URL dialog, with credentials masked as `****` (ADR 0183).
  The http-client is a decided exception: its URL errors ("Invalid URL …", "Only http and https URLs …") show the
  URL as written, in the response pane's error label only, never in logs or task names (ADR 0028).
- Show secret values masked by default: `.env` values with a per-tab Show values toggle that is never stored
  (ADR 0030), HTTP auth headers always masked in the Request tab (ADR 0028), Docker environment tables with Show
  values (`docs/features/docker.md`, `docker-compose.md`). PEM views never show key material. A masked `.env` value
  is only the `masked` style class, so the span budget of very long lines keeps that class where it drops all others
  (ADR 0199).
- Values that must not appear on a command line go into the terminal environment under private names (`SLUIDE_*`)
  that the shell expands (ADR 0120). Copying something that includes private values asks first (ADR 0116).
- Tools don't store pasted text (Codecs, Converting). Values remembered in `~/.sluide/projects` are plain text
  (owner-only only because `JsonFiles` writes through `createTempFile`); the feature page says they are plain text.
- A secret that is stored at all is opt-in per value ("Save password") and goes through `Secrets` (module `secrets`,
  ADR 0122): AES-GCM encrypted with a context naming where it belongs, one key in the OS store. The key is read only
  off the FX thread (a Keychain prompt can block), only "missing" creates a key, an unreadable value counts as nothing
  saved, and a disabled Save box (no store, access denied) neither saves nor removes what is saved (databases'
  `EntrySessions`, http-client's `SslContexts`). A module that saves values lists them for Settings → Secrets as a
  `SavedSecretSource` unless they are managed where they are used.

## Network
- Fetching from remotes, registries or the web is an explicit action (ADR 0043, 0076): no background fetch.
  Decided exceptions on open: Markdown and HTML previews load remote images and resources (ADR 0016, 0017, 0018) of
  files the user opens; a file an agent opens over Thoreau MCP shows its source only, a preview rendering nothing until
  the user switches to Split or Preview or exports it, and a compose file as plain text (`FileViewer.openSourceOnly`,
  ADR 0220), while the trust-gated runs on open (Gradle's task list, `cargo metadata`, rust-analyzer, jdtls; see Known
  deviations) still start for it;
  the TODOs panel fetches the web images of Markdown, bounded to 10 s and 20 MiB and checked before decoding
  (ADR 0175); a trusted Gradle task-list load may download the wrapper's distribution (ADR 0085); a trusted Java build import downloads
  the build's dependencies, their source jars and the Gradle distribution (ADR 0179); a click on Download (or Update
  Downloaded Schemas) fetches a JSON Schema and its remote `$ref`s over https, bounded to 10 s, 5 MiB and 50 files, with
  host-only messages (ADR 0200); a click on Check Crate Versions asks crates.io's sparse index for the crates of
  one `Cargo.toml`, at most 200 crates, 8 requests at a time, 10 s and 5 MiB each, with a generic User-Agent and
  host-only messages (ADR 0216); a trusted Cargo project's load in rust-analyzer downloads the crates of its lock file
  and, when missing, rustup's rust-src (ADR 0215). A new exception needs an ADR.
- Local servers bind `127.0.0.1` with a token in the path and serve only the project folder, or the file's own folder
  when it is outside any project, without hidden files (ADR 0018); the HTML preview's unsaved text is served from memory only for a
  page that passes the same checks (ADR 0209). The Thoreau MCP server binds `127.0.0.1` too but takes its token as
  `Authorization: Bearer` per agent session, refuses any request with an `Origin` header and serves no files, only
  its tools (ADR 0220).

## Untrusted input
- Content from outside the project's control (archives, documents, HTML, XML, CSS, markup in user files) is parsed
  with limits (entries, sizes, nesting depth; count what is actually read, not what headers claim) and with XML DTDs
  and external entities off (`XmlTree`, `EpubXml`, `SvgSyntax`).
- A relative `$schema` path or YAML modeline value of a JSON or YAML document is read only when it names a regular
  file of at most 5 MiB whose real path (symlinks resolved) is inside the project folder, or inside the file's own
  folder when the file is outside any project; `..` out of that folder, links out, absolute paths and `//host`
  spellings give nothing, and remote values are never fetched without a click (`LocalSchemas.refFor`, ADR 0200).
- A project's `sbxenv.yaml`, read to decide whether a Docker Sandbox session's agent takes arguments: only a regular
  file, with links followed neither on the check nor on the open, at most 1 MiB, SnakeYAML's `SafeConstructor`, no
  duplicate keys, at most 20 aliases of collections and a nesting limit of 20. It is read on a thread of its own that
  the FX thread waits for at most 1 s, as a sandbox can swap a pipe in after the check; anything refused means no
  arguments (`acceptsAgentArguments`, ADR 0220).
- An AsciiDoc `include::` is read only by our include processor, never by Asciidoctor (SECURE mode): only a regular
  file whose real path (symlinks resolved) is inside the conversion's root; no URL in any scheme; at most 64 levels
  deep and 1,000 includes per conversion; at most 5 MiB per file and 16 MiB over all includes of one conversion,
  read with `readNBytes` up to the limit, never whole. A refused include is an error on its line, not a read
  (`RootIncludes`, ADR 0210).
- The AsciiDoc link completion and checks read another file only for the ids of an `xref:file#`: a regular file of
  at most 1 MiB, strictly UTF-8, whose real path is inside the conversion's root (a link out of it is not followed),
  through `readSmallText`. Every other link target is only looked up (`Files.exists`, never opened), and only when its
  normalized path lies inside the root lexically, as for the stylesheet below: an absolute path, a `//host/share` or
  an automounter path (`/net/host/...`) in an untrusted document is left unchecked, so that opening a file contacts no
  host (`AsciidocDiagnostics`, ADR 0212). The link completion lists the path the user typed as typed (an explicit
  action, outside the root too, as Markdown's does), but a folder the document chooses, an image's `:imagesdir:`,
  only when its normalized path lies inside the root lexically; otherwise it offers nothing and opens nothing
  (`AsciidocLinkCompletionSource`). An `include::` target is listed only inside the root's real path. A symbolic
  link inside the root that points to a network path is followed, as the app's other file listings do.
- The `:stylesheet:` of an AsciiDoc document that the HTML export inlines (resolved against `stylesdir`, relative to the
  document's folder) is read only when its path is inside the project root lexically first (so that a UNC path or
  `..` is refused before any file system lookup), then its real path (symlinks resolved) is inside the root's real
  path; only a regular file (a named pipe is refused, it would block), at most 5 MiB, read with `readNBytes` up to the
  limit; its `@import` rules and plain remote `url()`s are cleaned out on a best-effort basis (`withoutRemote`), which
  obfuscated spellings get past (`exportStyles`, ADR 0210; the limits are in the export page).
- PlantUML sources (files, fences) are drawn by the bundled library in its SANDBOX profile: no URL is fetched, only
  the stdlib inside the jar is included, and no local file is read except one known gap (a missing stdlib JSON makes
  PlantUML look for a fixed-name `stdlib/…/*.spm` file in the working folder); a source over 512 KiB is not parsed
  and a render past 20 s is abandoned (ADR 0193).
- Images from outside: JavaFX `Image` with a requested size still allocates the whole picture for PNG, GIF (every
  frame) and BMP, only baseline JPEG decodes scaled; cap the pixel count from the header before decoding, and
  refuse a header that cannot be read (`ImageLimits.check` over `ImageHeaders` in `image-limits`, ADR 0175). Read
  files with `readNBytes(limit + 1)` (`ImageLimits.readFile`), never `readAllBytes`.
- Escape every value written into HTML, CSS or an attribute, also the ones that look safe (a media type, an id): an
  unescaped EPUB media type once ran the book's own script. Rendered pages run only Thoreau's script (a CSP with its
  hash) and load nothing remote (ADR 0165).
- Test with hostile input in every value the code writes: quotes and markup, remote URLs in every spelling (escapes,
  `//host`, mixed case), deep nesting, oversized and lying archives.
- Paths and text an agent sends over Thoreau MCP are untrusted (ADR 0220). `open_file` refuses a path that is outside
  the project folder lexically (its normalized form, under the folder's own or its real spelling) before any file
  system lookup, so an outside alias of the project is refused too; the checked path's real path (symlinks resolved)
  must then lie inside the folder's real path and be a regular file. Unlike a POSIX shell, `..` is applied to the path
  as written, before any link is followed (`alias/../x` names the project's `x`). A link that cannot be followed gets
  the same answer as one that leads out. `create_scratch` removes invisible characters from the name and refuses path
  separators, blank names, `.` and `..`; `notify` removes invisible and reordering characters and cuts the text.

## Known deviations (fix when touching them, or decide in an ADR)
- Enter confirms: `FxDockerDialogs.ask` (Remove, Kill, Prune), `ComposeView.confirm` ("Down and Remove Volumes"),
  http-client `EnvDialogs.confirm`, the Gradle stop question.
- Codecs and Converting "Save as…" write directly on the FX thread, without temp file or atomic move.
- The image viewer reads image files (up to 50 MB) whole with `readBytes` on the FX thread, not through
  `ImageLimits.readFile`; its header check still runs before anything is decoded (ADR 0175).
- Gradle's trust check runs only at window open (no `recheck`), so a wrapper that arrives or changes later loads
  without a new question (contradicts ADR 0085).
- An agent's open over Thoreau MCP starts the trust-gated runs on open as the user's open does (Gradle's task list,
  `cargo metadata`, rust-analyzer, jdtls), and what the agent changed in the sandbox runs under the trust given before,
  as trust is not asked again for changes made outside Thoreau (a known limit of ADR 0220, kept by the user's decision).
- Cargo's trust check sees the Cargo workspaces present when it runs: a folder without a `Cargo.toml` then is clean,
  so a crate that arrives later (a pull, a copy) loads in rust-analyzer, build scripts and proc macros included,
  without a question (ADR 0215). A Cargo manifest, config or `rust-toolchain` file saved in Thoreau is asked about again at the
  Cargo view's next load of any root (`recheck`); one changed from outside (a pull) asks only at window open (no
  recheck on window focus). rust-analyzer is not rechecked: a restart of it (Restart, either Retry, a new cargo path)
  runs a saved config under the existing decision, as its gate waits with `awaitAllows` and a running server is not
  stopped when the state becomes Ask.
- `docker compose config` runs on attach and save without a trust check (ADR 0119); it follows `extends`, `env_file`
  and `include:` to any path, and remote `include:` entries reach the network on open (not decided anywhere; an
  agent's open over Thoreau MCP shows the file as plain text, ADR 0220).
- Plain-text storage is stated only on `docs/features/docker.md`, not on the Compose, Dockerfile or shell-script pages.
