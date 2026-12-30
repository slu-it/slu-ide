# Thoreau MCP

**Module:** `modules/mcp` (package `dev.sluide.mcp`); decisions in [ADR 0220](../adr/0220-thoreau-mcp.md)

Thoreau MCP gives the agent in a Docker Sandbox session ([docker-sandbox.md](docker-sandbox.md)), Claude Code, a Model
Context Protocol (MCP) server in the IDE, so that it can show the user a file, hand over a scratch and ask for the
user's attention. Each project window has its own server; each session its own token.

Claude Code 2.1.274 or later in the sandbox is needed.

## What the agent can do
Its tools are `mcp__thoreau__open_file`, `…create_scratch` and `…notify`. None of them takes the keyboard focus or
changes what you work in: files open on the side of the editor area away from the session's terminal tab (a side that
holds the focus keeps what it shows), and are no place for Back and Forward. A file that is not open yet shows its
source only, so that its preview fetches nothing the agent wrote into it: a Markdown, HTML or other preview opens in
**Source** and renders nothing until you switch to Split or Preview (or export it), and a compose file opens as plain
text (`EditorArea.openFileOnSide(…, sourceOnly = true)`, [editor-tabs.md](editor-tabs.md)). A file that is open already
keeps its view and mode. What a trusted project runs when a file opens still runs (see Known limits).

- **Show a file** (`open_file`): a file of the project, at a line, column or range (1-based), which is selected. Only
  regular files inside the project folder (where symbolic links lead counts); a path outside is refused. A file already
  open is selected where it is.
- **Hand over a scratch** (`create_scratch`): a scratch file ([scratch-files.md](scratch-files.md)) with the agent's
  name, extension and text (at most 1 MiB), opened but not revealed in the explorer (Select Opened File does that).
  These files land in `~/.sluide/scratches/from-agents/`, shown below the explorer's Scratches; a name that is taken
  gets a number (`plan.md`, `plan_1.md`). An empty one is deleted when closed, as every empty scratch.
- **Notify you** (`notify`): the session's tab gets an amber dot until you look at it, a notice row under the menu bar
  (below the trust bar) shows the tab's name and the message, with **Show** (selects the tab; gone once that tab is
  closed) and a button to dismiss it; a new message replaces the old one. If the window is not focused, you also get
  a notification of your system, titled "Thoreau: <tab name>". Messages are cut after 500 characters. Clicking it
  brings that window forward, where the desktop allows it, and selects the session's tab (a closed tab: only the
  window; a closed window: nothing).
  - macOS: the notification comes from Thoreau, with its name and icon. Thoreau asks for the permission at its first
    notification, once; to allow it later, use System Settings → Notifications → Thoreau. Started from the plain jar
    instead of `Thoreau.app`, Thoreau shows no OS notification ([ADR 0221](../adr/0221-native-os-notifications.md)).
  - Linux: through `notify-send`. The click needs libnotify 0.7.10 or later (older ones show the notification without
    it); with dunst, the middle button opens it (the left one closes it).

## How a session gets it
Every Claude Code session, and an Environment session only when its `sbxenv.yaml` names `agent: claude` and neither
`cmd` nor `entrypoint` (a file without an `agent` key gets nothing), starts with a network rule for the port,
`sbx policy allow network localhost:<port>`, and ends with `-- --mcp-config "$SLUIDE_MCP_CONFIG"`. The token is in the
session's environment, not in the command you see.

## Known limits
- Not checked with a real `sbx` yet ([human todos](../todos/human-todos.md)).
- In a trusted project, an agent's open starts what opening the file starts for you: the Gradle view of a build file
  loads its task list (running the build scripts, maybe downloading the wrapper's distribution), the Cargo view of a
  `Cargo.toml` runs `cargo metadata`, and a `.rs` or `.java` file starts rust-analyzer or jdtls, which may run build
  scripts, download crates or import the Gradle build. The trust given before still counts: changes the agent made
  outside Thoreau are not asked about again ([safety.md](../safety.md), ADR 0220).
- Claude Code before 2.1.274 cannot connect (see Protocol).
- The shell expands the variable, so the token is in `sbx`'s process arguments: local users can see it with `ps` while
  the session runs. With it one can only open project files, create scratches and notify through this window, only
  while the session runs.
- Sessions that run while Thoreau is restarted, or while the port or the switch is changed, lose the connection; start a
  new session.

## Server
- `McpServer`: HTTP on `127.0.0.1:<port>`, `POST /mcp` only; other methods get 405, other paths 404. It starts
  explicitly (a taken port fails with a bind error) and stops at once, cutting requests in flight.
- Every request is answered on a virtual thread of its own; the tools run there and may wait.
- Server name `thoreau`, so Claude Code names the tools `mcp__thoreau__<tool>`. The server's instructions (at most
  4,096 characters) tell the agent when to use the tools.

## Protocol
- MCP revision **2026-07-28 only**, stateless, JSON answers: `server/discover`, `tools/list`, `tools/call`.
- Request ids may be strings or integers (0 too) and are echoed. A notification is accepted with 202 and no body. A
  batch (a JSON array) is refused.
- A tool's failure is an error result the agent reads, not a crash. An unknown tool is a JSON-RPC error; a tool that
  throws an exception gives a generic error result, and Thoreau's log names the tool and the exception, never the
  arguments. Anything else that goes wrong while answering (an Error included) is logged and answered with 500.
- **Known limit:** Claude Code before 2.1.274, or run with `MCP_PROTOCOL_NEGOTIATION=legacy`, cannot connect: it
  starts with `initialize`, which gets the unsupported-version error ("this server speaks only 2026-07-28"), shown to
  the user as is.

## Security
- Bound to `127.0.0.1` only. Inside a sandbox the agent reaches it through the sbx proxy as
  `host.docker.internal:<port>`; the `Host` header is therefore not checked.
- Every request needs `Authorization: Bearer <token>` with its session's token: random 256 bits, kept in memory only
  (as a hash), one per session. A missing, unknown or revoked token gets 401 with a generic message; Claude Code then
  marks the server as needing re-authentication until the session is restarted.
- Any `Origin` header gets 403, so a web page in a browser cannot call the server, even if it learned a token.
- Bodies up to 2 MiB (also chunked ones); at most 20 tool calls per 10 s per session, after that the agent reads "Too
  many calls; wait a few seconds."
- The protocol version and the `Mcp-Method` and `Mcp-Name` headers must match the request's body.
- The log has one line per request (method, status, duration) and the server's start and stop; never bodies, headers
  or tokens.

## Port and settings
- On by default for every project. **File → Project Settings… → Thoreau MCP** has:
  - "Give Docker Sandbox sessions the Thoreau MCP server" to turn it off;
  - the port (1024–65535; empty: picked automatically). An invalid port is refused and nothing is stored;
  - the state: "Off", "Port 28712 · starts with the first Docker Sandbox session" (without a stored port "Port picked
    automatically · …"), "Running on 127.0.0.1:28712 · 2 sessions", "No free port in 28700–28799" or "Port 28712 was in
    use; now 28713";
  - a note that running sessions lose the connection when these settings change, and that Environment sessions get
    the MCP server only when `sbxenv.yaml` names `agent: claude` and neither `cmd` nor `entrypoint` (a file without an
    `agent` key gets nothing).
- The port is picked from 28700–28799 (no other project's port) and stored; if it is taken when the server starts, the
  first port of the range that is free and no other project's is picked and stored (it may be lower than the old one).
  With no free port, sessions start without MCP.
- The switch and the port are stored as plain text in the project's file in `~/.sluide/projects` (field `mcp`). Tokens
  are never stored.
- The server starts with the window's first session and stops when the window closes.
