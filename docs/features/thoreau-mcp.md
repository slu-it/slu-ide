# Thoreau MCP

**Module:** `modules/mcp` (package `dev.sluide.mcp`); decisions in [ADR 0220](../adr/0220-thoreau-mcp.md)

Thoreau MCP gives the agent in a Docker Sandbox session ([docker-sandbox.md](docker-sandbox.md)), Claude Code, a Model
Context Protocol (MCP) server in the IDE, so that it can show the user a file, hand over a scratch and ask for the
user's attention. Each project window has its own server; each session its own token.

This round builds it in steps. The server core and the port and settings exist; the parts marked *coming in this round*
follow. No session uses the server yet.

## Server (exists)
- `McpServer`: HTTP on `127.0.0.1:<port>`, `POST /mcp` only; other methods get 405, other paths 404. It starts
  explicitly (a taken port fails with a bind error) and stops at once, cutting requests in flight.
- Every request is answered on a virtual thread of its own; the tools run there and may wait.
- Server name `thoreau`, so Claude Code names the tools `mcp__thoreau__<tool>`. The server's instructions (at most
  4,096 characters) tell the agent when to use the tools.

## Protocol (exists)
- MCP revision **2026-07-28 only**, stateless, JSON answers: `server/discover`, `tools/list`, `tools/call`.
- Request ids may be strings or integers (0 too) and are echoed. A notification is accepted with 202 and no body. A
  batch (a JSON array) is refused.
- A tool's failure is an error result the agent reads, not a crash. An unknown tool is a JSON-RPC error; a tool that
  throws an exception gives a generic error result, and Thoreau's log names the tool and the exception, never the
  arguments. Anything else that goes wrong while answering (an Error included) is logged and answered with 500.
- **Known limit:** Claude Code before 2.1.274, or run with `MCP_PROTOCOL_NEGOTIATION=legacy`, cannot connect: it
  starts with `initialize`, which gets the unsupported-version error ("this server speaks only 2026-07-28"), shown to
  the user as is.

## Security (exists)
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

## Port and settings (exists)
- On by default for every project. **File → Project Settings… → Thoreau MCP** has:
  - "Give Docker Sandbox sessions the Thoreau MCP server" to turn it off;
  - the port (1024–65535; empty: picked automatically). An invalid port is refused and nothing is stored;
  - the state: "Off", "Port 28712 · starts with the first Docker Sandbox session" (without a stored port "Port picked
    automatically · …"), "Running on 127.0.0.1:28712 · 2 sessions", "No free port in 28700–28799" or "Port 28712 was in
    use; now 28713";
  - a note that running sessions lose the connection when these settings change, and that Environment sessions whose
    `sbxenv.yaml` sets `cmd` or `entrypoint`, or an agent other than `claude`, get no MCP server.
- The port is picked from 28700–28799 (no other project's port) and stored; if it is taken when the server starts, the
  first port of the range that is free and no other project's is picked and stored (it may be lower than the old one).
  With no free port, sessions start without MCP.
- The switch and the port are stored as plain text in the project's file in `~/.sluide/projects` (field `mcp`). Tokens
  are never stored.
- The server starts with the window's first session and stops when the window closes.

## Coming in this round
- **Tools:** `open_file` (a project file at a line, column or range, beside the session's tab without taking the focus),
  `create_scratch` (a scratch with the agent's text) and `notify` (a marker on the session's tab, a notice row and an OS
  notification).
- **Sandbox wiring:** the session command adds the network rule for the port and passes the server with its token as
  `--mcp-config` through the terminal environment, never on the command line.
