# Idea: Thoreau MCP, later

**Status:** idea, collected 2026-12-29 while building Thoreau MCP ([ADR 0220](../adr/0220-thoreau-mcp.md)); nothing
decided or built.

- **Reading the editor's state:** the selection, the open files, so that an agent can be asked about "this".
- **Diagnostics and diffs:** what the language servers report, and showing a diff or proposed change.
- **The sbx MCP gateway route** (`sbx mcp add --sandbox-identity-headers`) instead of `--mcp-config` on the command
  line: the sandbox would identify itself to the server.
- **Network rules scoped to the sandbox** instead of a global one per port.
- **Tokens stored through Secrets**, so that running sessions survive a restart of the app.
- **Per-tool permissions** in Project Settings, and an **audit tab** listing the calls.
- **The legacy `initialize` handshake** (2025-11-25) for clients older than the 2026-07-28 revision.
- **Keeping the token out of argv:** Claude Code expands `${VAR}` in `--mcp-config`, so the config could name the
  variable and `sbx run -e KEY` pass its value into the sandbox. Environment sessions have no `-e`.
- **The overflow menu** of the tabs does not show the attention dot of a tab that is out of view.
- **Agent-written Markdown in the TODOs panel:** the panel fetches the web images of Markdown files in the project
  (ADR 0175). An agent in the sandbox can write such a file without Thoreau MCP, so the host fetches its images
  without a click; MCP opens are source-only (ADR 0220), this path is not.
- **Trust asked again after changes from outside:** in a trusted project an agent's open still starts the trust-gated
  runs (Gradle's task list, `cargo metadata`, rust-analyzer, jdtls) on files the agent may have changed (ADR 0220,
  known limit); a recheck when such files change on disk would close it for every open, the user's too.
- **More from the OS notification:** buttons in it, a sound, grouping per session, and Windows notifications.
- **Raising the window on a click:** X11's focus-stealing prevention may only flag the taskbar entry, and Wayland
  needs the click's activation token passed on.
