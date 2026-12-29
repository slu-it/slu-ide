# Recordings of Claude Code 2.1.358's MCP client (spike S0, 2026-12-29)

What these files are: the HTTP traffic between real Claude Code 2.1.358 and a stub MCP server that speaks only protocol
revision 2026-07-28, recorded in the Thoreau MCP spike S0 on 2026-12-29 (ADR 0220). The tests of `modules/mcp` replay
them (`McpServerReplayTest`). The stub script, the client scripts and the client logs the text below mentions stayed in
the spike's scratch folder and are not committed; only the recordings (`*.jsonl`) and this README are.

The rest of this file is the spike's README as written, with the fake contracts and their line citations.

## Claude Code MCP client vs. a 2026-07-28-only HTTP server (spike S0)

Tool: Claude Code 2.1.358 (`claude --version`), Linux arm64. Server: `stub.py` (Python 3 stdlib, `python3 -I`),
127.0.0.1, bearer token `spike-made-up-token-0000` (made up). Each recording is the stub's own log, one JSON line per
HTTP request (`dir: in`: method, path, all headers, body) and response (`dir: out`: status, headers, body), plus a
`start` line per stub process (its `seq`/`t` restart there). `record-lsp.sh` was not used: it records stdio, this is
HTTP. No paths or user names in the recordings (grepped).

Two client commands (placeholders: `SCRATCH` = spike folder, `CFG` = the `--mcp-config` JSON
`{"mcpServers":{"thoreau":{"type":"http","url":"http://127.0.0.1:<port>/mcp","headers":{"Authorization":"Bearer spike-made-up-token-0000"}}}}`):
- `list`: `CLAUDE_CONFIG_DIR=SCRATCH/cfgdir claude mcp list` (server added there once with
  `claude mcp add --transport http -s user thoreau http://127.0.0.1:28750/mcp --header "Authorization: Bearer ..."`;
  `claude mcp list` ignores `--mcp-config`). Script `run-list.sh <case> <modes>`. No model call.
- `session`: `claude -p "<prompt>" --mcp-config "CFG" --strict-mcp-config --allowedTools 'mcp__thoreau__*'
  --permission-mode default --output-format stream-json --verbose --no-session-persistence --debug-file ...`
  from `SCRATCH/project`, port 28751. Script `run-p.sh <case> <prompt> <modes>`. Agent view in
  `logs/<case>.stream.jsonl`, client log in `logs/<case>.debug` (logs are not scrubbed; do not commit them).

All sessions ended by `claude -p` finishing (exit 0); stubs were stopped by SIGTERM afterwards.

| Recording | Client | Stub modes | What was done | How it ended |
|---|---|---|---|---|
| mcp-list-ok.jsonl | list | ok | health check | Connected |
| list-unauth.jsonl | list | unauth | every POST 401 | "Failed to connect — Server rejected the configured Authorization header (HTTP 401)..." |
| list-discover-nofields.jsonl | list | discover_nofields | discover without resultType/ttlMs/cacheScope | Connected |
| list-discover-bad.jsonl | list | discover_bad | discover resultType "bogus", ttlMs -5, cacheScope "nope" | Connected |
| list-tools-nofields.jsonl | list | list_nofields | tools/list without the three fields | Connected |
| list-plain404.jsonl | list | plain404 | discover 404, empty body | falls back to initialize, which gets -32022; "Failed to connect — HTTP 400: ..." |
| list-legacy-negotiation.jsonl | list, env `MCP_PROTOCOL_NEGOTIATION=legacy` | ok | legacy client | initialize refused with -32022; "Failed to connect — HTTP 400: ..." |
| list-nocaps.jsonl | list | nocaps | discover `capabilities: {}` | Connected, but tools/list never sent |
| (no file) list-refused | list | none | nothing listening | "Failed to connect — ECONNREFUSED: Unable to connect...", one attempt, 206 ms (`logs/list-refused.out`) |
| session-planmode-no-call.jsonl | session without `--permission-mode` | ok | user default is plan mode; no call made, agent quoted the instructions | exit 0 |
| session-happy.jsonl | session | ok | notify ok, open_file isError, create_scratch JSON-RPC error | exit 0 |
| session-nofields.jsonl | session | discover_nofields list_nofields call_nofields | notify | works; debug log: "filled in resultType=complete, ttlMs=0, cacheScope=private instead of rejecting it" |
| session-badfields.jsonl | session | all_bad | notify | tools/list rejected ("Unsupported result type 'bogus'"), 4 attempts, server connected with no tools |
| session-restart.jsonl | session, stub via `restart-loop.sh <log> 1 3` | ok die_after_call | notify twice; stub exits after each call, back 1 s later | both calls succeed; second goes to the new process without discover |
| session-restart-revoked.jsonl | session | ok die_after_call, then unauth | notify twice; restarted stub rejects the token | 2nd call 401; agent: `MCP server "thoreau" rejected the Authorization header in its config (update it, then run /mcp to reconnect)` |
| session-unauth-startup.jsonl | session | unauth (stub left over, see its note line) | notify | server failed at start, discover 401, initialize 401 |
| (no file) session-refused | session | none | notify | server failed; attempts at 0 and +0.5 s, third skipped at shutdown (`logs/session-refused.debug`) |
| session-late-start.jsonl | session | ok, stub started 1.2 s after claude | notify | connected on 3rd attempt (+2.0 s), after the first turn had already been told ECONNREFUSED |
| session-late-start-15s.jsonl | session + `Bash(sleep:*)` | ok, stub started 15 s after claude | sleep 25, then notify | 4 attempts (0, +0.5, +2.0, +6.0 s), then "still failed after all retries"; never reconnected; no request reached the stub |

## Fake contract: startup and tool calls (session-happy.jsonl)
Client sends (in order), server answers:
1. L2 `POST /mcp` `server/discover`, `id` = string `"server-discover-probe-1"`, headers `Mcp-Method: server/discover`,
   `MCP-Protocol-Version: 2026-07-28`, no `Mcp-Name`. `params._meta`: protocolVersion `2026-07-28`, clientInfo
   (name `claude-code`, version `2.1.358`, title, description, websiteUrl), clientCapabilities
   `{"roots":{"listChanged":true},"elicitation":{"form":{},"url":{}}}`.
   L3: `200`, `application/json`, `result` = `{resultType:"complete", supportedVersions:["2026-07-28"],
   capabilities:{tools:{}}, _meta:{serverInfo}, instructions, ttlMs:0, cacheScope:"private"}`.
2. L4 `tools/list`, `id` = integer `0`, same headers with `Mcp-Method: tools/list`, `_meta` as above, no cursor.
   L5: `200`, `{resultType:"complete", tools:[3], _meta, ttlMs:0, cacheScope:"private"}`, no nextCursor.
3. L6, L8, L10 `tools/call`, ids 1, 2, 3 (one counter shared with tools/list), header `Mcp-Name: <tool name>`,
   `_meta` adds `claudecode/toolUseId` and `progressToken` (= the id). Arguments typed as in the schema:
   L8 `{"path":"a.txt","line":3,"column":5}` (integers, not strings).
   L7 result `{resultType, content:[text]}`; L9 result with `isError:true`; L11 JSON-RPC error `-32602` (HTTP 200).
Never arrives: `initialize`, `notifications/*`, GET, DELETE, `subscriptions/listen` (not with `tools:{}`), `ping`,
a second discover, an `Origin` header, `Mcp-Session-Id`. Every request has `Content-Length`, `Connection: keep-alive`,
`Accept-Encoding: identity`, `User-Agent: claude-code/2.1.358 (sdk-cli)`.
Agent view (`logs/session-happy.stream.jsonl`): L9 → tool_result `is_error:true`, content `No such file in the project: a.txt`;
L11 → tool_result `is_error:true`, content `Scratch folder is not writable (spike error E-42)` (message only, no code).

## Fake contract: restart on the same port (session-restart.jsonl, session-restart-revoked.jsonl)
- After the stub process changes (L8 `start`), the next request is the `tools/call` itself (L9, id 2), no discover,
  no tools/list. With the token still valid it succeeds (session-restart L10).
- With the token refused, L10 `401`; the client marks the server as needing re-auth and the agent gets
  the error text above; no retry, no discover, no initialize after it (session-restart-revoked L9–L10 are the last lines).

## Fake contract: failures at startup
- 401 on discover (list-unauth L2–L5, session-unauth-startup L2–L5): the client then sends `initialize`
  (id 0, `protocolVersion: "2025-11-25"`, no `Mcp-Method`/`MCP-Protocol-Version` headers); 401 again → failed,
  message "Server rejected the configured Authorization header (HTTP 401)..." with the body appended.
- 404 with empty body on discover (list-plain404 L2–L5): fallback to `initialize`; the server's 400 `-32022`
  `{supported:["2026-07-28"], requested:"2025-11-25"}` ends it; the body is shown verbatim in the failure.
- Legacy client (list-legacy-negotiation L2–L3): only `initialize`; same 400 `-32022` → shown verbatim.
- `capabilities: {}` in discover (list-nocaps L2–L3): no tools/list follows.
- tools/list with an unknown resultType (session-badfields L4–L11): tools/list repeated 4 times (ids 0–3, t 0.58,
  0.89, 1.40, 2.40 s), then no more; server stays "connected" with no tools.
