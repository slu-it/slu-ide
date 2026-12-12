# Fake contracts (generated from the recordings; line numbers are lines of <case>.jsonl)

Responses to the server's own requests (workDoneProgress/create, registerCapability, workspace/configuration) are the client's answers: result null in every recording (lines listed under 'in'), except roots-only-status's workspace/configuration (L251), answered with Thoreau's options.

# contract: cargo-toml-change  (408 lines; last line L408: dir=in exit)

## in (client to server), in order
- L1 initialize#1
- L3 initialized
- L4 textDocument/didOpen
- L8 response to server request id=0
- L16 response to server request id=1
- L19 response to server request id=2
- L24 response to server request id=3
- L28 response to server request id=4
- L68 response to server request id=5
- L71 response to server request id=6
- L76 response to server request id=7
- L81 response to server request id=8
- L88 response to server request id=9
- L98 response to server request id=10
- L99 response to server request id=11
- L100 response to server request id=12
- L103 response to server request id=13
- L185 response to server request id=14
- L188 response to server request id=15
- L189 textDocument/completion#2
- L191 workspace/didChangeWatchedFiles
- L195 response to server request id=16
- L215 response to server request id=17
- L216 response to server request id=18
- L217 response to server request id=19
- L222 response to server request id=20
- L223 response to server request id=21
- L256 response to server request id=22
- L257 textDocument/completion#3
- L268 response to server request id=23
- L271 response to server request id=24
- L276 response to server request id=25
- L280 response to server request id=26
- L287 response to server request id=27
- L309 response to server request id=28
- L318 response to server request id=29
- L323 response to server request id=30
- L324 response to server request id=31
- L325 response to server request id=32
- L328 response to server request id=33
- L333 response to server request id=34
- L338 response to server request id=35
- L339 response to server request id=36
- L340 response to server request id=37
- L343 response to server request id=38
- L351 textDocument/completion#4
- L405 shutdown#5
- L408 exit

## out: notifications and server requests (count, first..last line)
- window/workDoneProgress/create: x22 L5..L341
- client/registerCapability: x3 L15..L267
- workspace/semanticTokens/refresh: x4 L95..L335
- workspace/inlayHint/refresh: x4 L96..L336
- workspace/diagnostic/refresh: x6 L97..L337

## out: progress tokens (title, begin line, end line, reports)
- rustAnalyzer/Fetching 'Fetching': begins ['L6', 'L86', 'L193', 'L307'], ends ['L14', 'L94', 'L211', 'L315'], 34 reports
- rustAnalyzer/Building CrateGraph 'Building CrateGraph': begins ['L18', 'L70', 'L270', 'L317'], ends ['L20', 'L72', 'L272', 'L319'], 0 reports
- rustAnalyzer/Roots Scanned 'Roots Scanned': begins ['L22', 'L74', 'L278'], ends ['L66', 'L84', 'L305'], 55 reports
- rustAnalyzer/Building compile-time-deps 'Building compile-time-deps': begins ['L27', 'L219'], ends ['L40', 'L266'], 14 reports
- rustAnalyzer/Loading proc-macros 'Loading proc-macros': begins ['L79', 'L274', 'L327'], ends ['L82', 'L282', 'L330'], 3 reports
- rustAnalyzer/cachePriming 'Indexing': begins ['L102', 'L221', 'L332', 'L342'], ends ['L182', 'L253', 'L334', 'L406'], 166 reports
- rust-analyzer/flycheck/0 'cargo check': begins ['L184', 'L255'], ends ['L186', 'L283'], 0 reports

## out: responses
- L2 response to L1 initialize
- L190 response to L189 textDocument/completion
- L258 response to L257 textDocument/completion
- L403 response to L351 textDocument/completion
- L407 response to L405 shutdown

## notable messages

## failure/absence notes (checked against the lines above)
- Reload after didChangeWatchedFiles: Fetching begin L193 (cargo metadata, downloads itoa), compile-time-deps, cachePriming restarts, flycheck. Three registerCapability (watched files) in total, the later ones re-register with new globs. A completion request sent during the reload (L351) is answered only at L403, after the reload's cachePriming end (L406 is the last end).

---

# contract: edit-and-save  (232 lines; last line L232: dir=in exit)

## in (client to server), in order
- L1 initialize#1
- L3 initialized
- L4 textDocument/didOpen
- L8 response to server request id=0
- L16 response to server request id=1
- L19 response to server request id=2
- L24 response to server request id=3
- L28 response to server request id=4
- L70 response to server request id=5
- L73 response to server request id=6
- L78 response to server request id=7
- L83 response to server request id=8
- L90 response to server request id=9
- L100 response to server request id=10
- L101 response to server request id=11
- L102 response to server request id=12
- L105 response to server request id=13
- L190 response to server request id=14
- L193 response to server request id=15
- L194 textDocument/didChange
- L198 response to server request id=16
- L199 response to server request id=17
- L200 response to server request id=18
- L201 textDocument/diagnostic#2
- L203 textDocument/didSave
- L206 response to server request id=19
- L210 response to server request id=20
- L211 textDocument/didChange
- L215 response to server request id=21
- L216 response to server request id=22
- L217 response to server request id=23
- L218 textDocument/diagnostic#3
- L220 textDocument/didSave
- L223 response to server request id=24
- L229 response to server request id=25
- L230 shutdown#4
- L232 exit

## out: notifications and server requests (count, first..last line)
- window/workDoneProgress/create: x12 L5..L221
- client/registerCapability: x2 L15..L69
- workspace/semanticTokens/refresh: x3 L97..L212
- workspace/inlayHint/refresh: x3 L98..L213
- workspace/diagnostic/refresh: x6 L99..L228
- textDocument/publishDiagnostics: x2 L207..L225

## out: progress tokens (title, begin line, end line, reports)
- rustAnalyzer/Fetching 'Fetching': begins ['L6', 'L88'], ends ['L14', 'L96'], 12 reports
- rustAnalyzer/Building CrateGraph 'Building CrateGraph': begins ['L18', 'L72'], ends ['L20', 'L74'], 0 reports
- rustAnalyzer/Roots Scanned 'Roots Scanned': begins ['L22', 'L76'], ends ['L68', 'L86'], 36 reports
- rustAnalyzer/Building compile-time-deps 'Building compile-time-deps': begins ['L27'], ends ['L42'], 7 reports
- rustAnalyzer/Loading proc-macros 'Loading proc-macros': begins ['L81'], ends ['L84'], 1 reports
- rustAnalyzer/cachePriming 'Indexing': begins ['L104'], ends ['L187'], 81 reports
- rust-analyzer/flycheck/0 'cargo check': begins ['L189', 'L205', 'L222'], ends ['L191', 'L208', 'L227'], 2 reports

## out: responses
- L2 response to L1 initialize
- L202 response to L201 textDocument/diagnostic
- L219 response to L218 textDocument/diagnostic
- L231 response to L230 shutdown

## notable messages
- L207 publishDiagnostics main.rs n=3 sources=[('rustc', 'E0308')]
- L225 publishDiagnostics main.rs n=0 sources=[]

## failure/absence notes (checked against the lines above)
- Typing: no publishDiagnostics (native diagnostics only via the pull request, answered at L202/L219); check diagnostics push at L207 (3 diagnostics, source rustc) and the clearing push n=0 at L225; every check ends with workspace/diagnostic/refresh. Nothing arrives for didChange alone.

---

# contract: failing-request  (212 lines; last line L212: dir=in exit)

## in (client to server), in order
- L1 initialize#1
- L3 initialized
- L4 textDocument/didOpen
- L8 response to server request id=0
- L16 response to server request id=1
- L19 response to server request id=2
- L24 response to server request id=3
- L28 response to server request id=4
- L70 response to server request id=5
- L73 response to server request id=6
- L81 response to server request id=7
- L82 response to server request id=8
- L90 response to server request id=9
- L100 response to server request id=10
- L101 response to server request id=11
- L102 response to server request id=12
- L105 response to server request id=13
- L194 response to server request id=14
- L197 response to server request id=15
- L198 textDocument/inlayHint#2
- L200 textDocument/hover#3
- L202 textDocument/hover#4
- L204 textDocument/hover#5
- L206 textDocument/definition#6
- L208 rust-analyzer/nonexistentRequest#7
- L210 shutdown#8
- L212 exit

## out: notifications and server requests (count, first..last line)
- window/workDoneProgress/create: x10 L5..L192
- client/registerCapability: x2 L15..L69
- workspace/semanticTokens/refresh: x1 L97
- workspace/inlayHint/refresh: x1 L98
- workspace/diagnostic/refresh: x2 L99..L196

## out: progress tokens (title, begin line, end line, reports)
- rustAnalyzer/Fetching 'Fetching': begins ['L6', 'L88'], ends ['L14', 'L96'], 12 reports
- rustAnalyzer/Building CrateGraph 'Building CrateGraph': begins ['L18', 'L72'], ends ['L20', 'L74'], 0 reports
- rustAnalyzer/Roots Scanned 'Roots Scanned': begins ['L22', 'L79'], ends ['L68', 'L86'], 36 reports
- rustAnalyzer/Building compile-time-deps 'Building compile-time-deps': begins ['L27'], ends ['L42'], 7 reports
- rustAnalyzer/Loading proc-macros 'Loading proc-macros': begins ['L76'], ends ['L84'], 1 reports
- rustAnalyzer/cachePriming 'Indexing': begins ['L104'], ends ['L191'], 85 reports
- rust-analyzer/flycheck/0 'cargo check': begins ['L193'], ends ['L195'], 0 reports

## out: responses
- L2 response to L1 initialize
- L199 response to L198 textDocument/inlayHint ERROR -32603: Invalid offset LineCol { line: 38, col: 0 } (line index length: 471)
- L201 response to L200 textDocument/hover ERROR -32603: file not found: ${PROJECT}/src/nothere.rs
- L203 response to L202 textDocument/hover ERROR -32603: file not found: ${SCRATCH}/projects/ws/lib/src/lib.rs
- L205 response to L204 textDocument/hover ERROR -32603: Invalid offset LineCol { line: 9999, col: 0 } (line index length: 471)
- L207 response to L206 textDocument/definition ERROR -32603: Invalid offset LineCol { line: 9999, col: 0 } (line index length: 471)
- L209 response to L208 rust-analyzer/nonexistentRequest ERROR -32601: unknown request
- L211 response to L210 shutdown

## notable messages

## failure/absence notes (checked against the lines above)
- Errors are all code -32603 (internal error) with a message, except the unknown method: -32601 'unknown request'. A hover on a file that is not in any workspace/not opened fails with 'file not found: <path>' (no null result). Requests before the load ends never failed in my runs (they were answered late or with null, see cargo-toml-change L351/L403).

---

# contract: load-single  (209 lines; last line L209: dir=in exit)

## in (client to server), in order
- L1 initialize#1
- L3 initialized
- L4 textDocument/didOpen
- L7 response to server request id=0
- L16 response to server request id=1
- L19 response to server request id=2
- L24 response to server request id=3
- L28 response to server request id=4
- L72 response to server request id=5
- L75 response to server request id=6
- L80 response to server request id=7
- L85 response to server request id=8
- L91 response to server request id=9
- L102 response to server request id=10
- L105 response to server request id=11
- L106 response to server request id=12
- L107 response to server request id=13
- L191 response to server request id=14
- L194 response to server request id=15
- L195 textDocument/hover#2
- L197 textDocument/hover#3
- L199 textDocument/definition#4
- L201 textDocument/definition#5
- L203 textDocument/semanticTokens/full#6
- L205 textDocument/documentSymbol#7
- L207 shutdown#8
- L209 exit

## out: notifications and server requests (count, first..last line)
- window/workDoneProgress/create: x10 L5..L189
- client/registerCapability: x2 L15..L71
- workspace/semanticTokens/refresh: x1 L99
- workspace/inlayHint/refresh: x1 L100
- workspace/diagnostic/refresh: x2 L101..L193

## out: progress tokens (title, begin line, end line, reports)
- rustAnalyzer/Fetching 'Fetching': begins ['L6', 'L90'], ends ['L14', 'L98'], 12 reports
- rustAnalyzer/Building CrateGraph 'Building CrateGraph': begins ['L18', 'L74'], ends ['L20', 'L76'], 0 reports
- rustAnalyzer/Roots Scanned 'Roots Scanned': begins ['L22', 'L78'], ends ['L70', 'L88'], 38 reports
- rustAnalyzer/Building compile-time-deps 'Building compile-time-deps': begins ['L27'], ends ['L42'], 7 reports
- rustAnalyzer/Loading proc-macros 'Loading proc-macros': begins ['L83'], ends ['L86'], 1 reports
- rustAnalyzer/cachePriming 'Indexing': begins ['L104'], ends ['L188'], 80 reports
- rust-analyzer/flycheck/0 'cargo check': begins ['L190'], ends ['L192'], 0 reports

## out: responses
- L2 response to L1 initialize
- L196 response to L195 textDocument/hover
- L198 response to L197 textDocument/hover
- L200 response to L199 textDocument/definition
- L202 response to L201 textDocument/definition
- L204 response to L203 textDocument/semanticTokens/full
- L206 response to L205 textDocument/documentSymbol
- L208 response to L207 shutdown

## notable messages

---

# contract: no-cargo-status  (38 lines; last line L38: dir=in exit)

## in (client to server), in order
- L1 initialize#1
- L3 initialized
- L4 textDocument/didOpen
- L9 response to server request id=0
- L18 response to server request id=1
- L26 response to server request id=2
- L28 response to server request id=3
- L29 response to server request id=4
- L30 textDocument/hover#2
- L32 textDocument/documentSymbol#3
- L34 textDocument/definition#4
- L36 shutdown#5
- L38 exit

## out: notifications and server requests (count, first..last line)
- experimental/serverStatus: x3 L5..L27
- window/workDoneProgress/create: x2 L6..L15
- workspace/semanticTokens/refresh: x1 L23
- workspace/inlayHint/refresh: x1 L24
- workspace/diagnostic/refresh: x1 L25

## out: progress tokens (title, begin line, end line, reports)
- rustAnalyzer/Fetching 'Fetching': begins ['L7', 'L16'], ends ['L13', 'L22'], 8 reports

## out: responses
- L2 response to L1 initialize
- L31 response to L30 textDocument/hover
- L33 response to L32 textDocument/documentSymbol
- L35 response to L34 textDocument/definition
- L37 response to L36 shutdown

## notable messages
- L5 serverStatus {'health': 'ok', 'quiescent': False, 'message': None}
- L14 serverStatus {'health': 'error', 'quiescent': False, 'message': 'Failed to load workspaces.'}
- L27 serverStatus {'health': 'error', 'quiescent': True, 'message': 'Failed to load workspaces.'}

## failure/absence notes (checked against the lines above)
- As no-cargo plus serverStatus: health ok/quiescent false, then health error 'Failed to load workspaces.' quiescent false, then error + quiescent true; no showMessage is sent when the client declares serverStatusNotification (see notable messages).

---

# contract: no-cargo  (34 lines; last line L34: dir=in exit)

## in (client to server), in order
- L1 initialize#1
- L3 initialized
- L4 textDocument/didOpen
- L7 response to server request id=0
- L17 response to server request id=1
- L25 response to server request id=2
- L26 response to server request id=3
- L27 response to server request id=4
- L28 textDocument/hover#2
- L30 textDocument/documentSymbol#3
- L32 shutdown#4
- L34 exit

## out: notifications and server requests (count, first..last line)
- window/workDoneProgress/create: x2 L5..L14
- window/showMessage: x1 L13
- workspace/semanticTokens/refresh: x1 L22
- workspace/inlayHint/refresh: x1 L23
- workspace/diagnostic/refresh: x1 L24

## out: progress tokens (title, begin line, end line, reports)
- rustAnalyzer/Fetching 'Fetching': begins ['L6', 'L15'], ends ['L12', 'L21'], 8 reports

## out: responses
- L2 response to L1 initialize
- L29 response to L28 textDocument/hover
- L31 response to L30 textDocument/documentSymbol
- L33 response to L32 shutdown

## notable messages
- L13 showMessage type=1: 'Failed to load workspaces.'

## failure/absence notes (checked against the lines above)
- Fails: showMessage type 1 'Failed to load workspaces.' (once). NEVER arrives: logMessage, a second status/showMessage, cachePriming/flycheck progress, an error response to any request (hover is null, documentSymbol answers from syntax alone), a server exit. Fetching ends (the only token) and nothing signals 'no workspace' except that showMessage; stderr (not in the recording) has the ERROR lines.

---

# contract: old-toolchain  (267 lines; last line L267: dir=in exit)

## in (client to server), in order
- L1 initialize#1
- L3 initialized
- L4 textDocument/didOpen
- L8 response to server request id=0
- L30 response to server request id=1
- L33 response to server request id=2
- L39 response to server request id=3
- L44 response to server request id=4
- L87 response to server request id=5
- L91 response to server request id=6
- L106 response to server request id=7
- L110 response to server request id=8
- L115 response to server request id=9
- L118 response to server request id=10
- L123 response to server request id=11
- L128 response to server request id=12
- L155 response to server request id=13
- L165 response to server request id=14
- L166 response to server request id=15
- L167 response to server request id=16
- L170 response to server request id=17
- L254 response to server request id=18
- L262 response to server request id=19
- L263 textDocument/hover#2
- L265 shutdown#3
- L267 exit

## out: notifications and server requests (count, first..last line)
- window/workDoneProgress/create: x14 L5..L252
- window/showMessage: x2 L28..L35
- client/registerCapability: x2 L29..L114
- workspace/semanticTokens/refresh: x1 L162
- workspace/inlayHint/refresh: x1 L163
- workspace/diagnostic/refresh: x2 L164..L261

## out: progress tokens (title, begin line, end line, reports)
- rustAnalyzer/Fetching 'Fetching': begins ['L6', 'L42', 'L89', 'L153'], ends ['L27', 'L84', 'L103', 'L161'], 37 reports
- rustAnalyzer/Building CrateGraph 'Building CrateGraph': begins ['L32', 'L105', 'L117'], ends ['L34', 'L107', 'L119'], 0 reports
- rustAnalyzer/Roots Scanned 'Roots Scanned': begins ['L37', 'L121'], ends ['L79', 'L151'], 58 reports
- rustAnalyzer/Building compile-time-deps 'Building compile-time-deps': begins ['L86'], ends ['L113'], 7 reports
- rustAnalyzer/Loading proc-macros 'Loading proc-macros': begins ['L109', 'L126'], ends ['L111', 'L129'], 1 reports
- rustAnalyzer/cachePriming 'Indexing': begins ['L169'], ends ['L251'], 80 reports
- rust-analyzer/flycheck/0 'cargo check': begins ['L253'], ends ['L260'], 5 reports

## out: responses
- L2 response to L1 initialize
- L264 response to L263 textDocument/hover
- L266 response to L265 shutdown

## notable messages
- L28 showMessage type=2: 'Workspace `${PROJECT}/Cargo.toml` is using an outdated toolchain version `1.92.0` but rust-analyzer only supports `1.94.0` and higher.\nConsider using the rust-a'
- L35 showMessage type=2: 'Workspace `${PROJECT}/Cargo.toml` is using an outdated toolchain version `1.92.0` but rust-analyzer only supports `1.94.0` and higher.\nConsider using the rust-a'

## failure/absence notes (checked against the lines above)
- Two identical showMessage warnings (type 2); load otherwise normal.

---

# contract: rename-and-code-action  (206 lines; last line L206: dir=in exit)

## in (client to server), in order
- L1 initialize#1
- L3 initialized
- L4 textDocument/didOpen
- L5 textDocument/didOpen
- L9 response to server request id=0
- L17 response to server request id=1
- L20 response to server request id=2
- L27 response to server request id=3
- L28 response to server request id=4
- L66 response to server request id=5
- L69 response to server request id=6
- L73 response to server request id=7
- L78 response to server request id=8
- L90 response to server request id=9
- L100 response to server request id=10
- L105 response to server request id=11
- L107 response to server request id=12
- L108 response to server request id=13
- L109 response to server request id=14
- L114 response to server request id=15
- L119 response to server request id=16
- L120 response to server request id=17
- L121 response to server request id=18
- L124 response to server request id=19
- L190 response to server request id=20
- L193 response to server request id=21
- L194 textDocument/prepareRename#2
- L196 textDocument/rename#3
- L198 textDocument/diagnostic#4
- L200 textDocument/codeAction#5
- L202 codeAction/resolve#6
- L204 shutdown#7
- L206 exit

## out: notifications and server requests (count, first..last line)
- window/workDoneProgress/create: x13 L6..L188
- client/registerCapability: x2 L16..L65
- workspace/semanticTokens/refresh: x2 L102..L116
- workspace/inlayHint/refresh: x2 L103..L117
- workspace/diagnostic/refresh: x3 L104..L192

## out: progress tokens (title, begin line, end line, reports)
- rustAnalyzer/Fetching 'Fetching': begins ['L7', 'L89'], ends ['L15', 'L97'], 12 reports
- rustAnalyzer/Building CrateGraph 'Building CrateGraph': begins ['L19', 'L68', 'L99'], ends ['L21', 'L70', 'L101'], 0 reports
- rustAnalyzer/Building compile-time-deps 'Building compile-time-deps': begins ['L23'], ends ['L36'], 0 reports
- rustAnalyzer/Roots Scanned 'Roots Scanned': begins ['L25', 'L76'], ends ['L64', 'L87'], 44 reports
- rustAnalyzer/Loading proc-macros 'Loading proc-macros': begins ['L72', 'L110'], ends ['L74', 'L111'], 0 reports
- rustAnalyzer/cachePriming 'Indexing': begins ['L113', 'L123'], ends ['L115', 'L187'], 62 reports
- rust-analyzer/flycheck/0 'cargo check': begins ['L189'], ends ['L191'], 0 reports

## out: responses
- L2 response to L1 initialize
- L195 response to L194 textDocument/prepareRename
- L197 response to L196 textDocument/rename
- L199 response to L198 textDocument/diagnostic
- L201 response to L200 textDocument/codeAction
- L203 response to L202 codeAction/resolve
- L205 response to L204 shutdown

## notable messages

---

# contract: workspace-folders  (630 lines; last line L630: dir=in exit)

## in (client to server), in order
- L1 initialize#1
- L3 initialized
- L7 response to server request id=0
- L12 response to server request id=1
- L13 response to server request id=2
- L14 response to server request id=3
- L16 textDocument/didOpen
- L23 response to server request id=4
- L24 response to server request id=5
- L25 response to server request id=6
- L26 response to server request id=7
- L27 textDocument/hover#2
- L29 workspace/didChangeWorkspaceFolders
- L34 response to server request id=8
- L42 response to server request id=9
- L45 response to server request id=10
- L50 response to server request id=11
- L54 response to server request id=12
- L93 response to server request id=13
- L96 response to server request id=14
- L101 response to server request id=15
- L105 response to server request id=16
- L128 response to server request id=17
- L137 response to server request id=18
- L142 response to server request id=19
- L143 response to server request id=20
- L144 response to server request id=21
- L147 response to server request id=22
- L151 response to server request id=23
- L156 response to server request id=24
- L157 response to server request id=25
- L158 response to server request id=26
- L161 response to server request id=27
- L229 response to server request id=28
- L232 response to server request id=29
- L233 textDocument/hover#3
- L235 textDocument/didOpen
- L239 response to server request id=30
- L248 response to server request id=31
- L249 response to server request id=32
- L251 response to server request id=33
- L254 response to server request id=34
- L297 response to server request id=35
- L300 response to server request id=36
- L301 textDocument/hover#4
- L303 workspace/didChangeWorkspaceFolders
- L307 response to server request id=37
- L323 response to server request id=38
- L324 response to server request id=39
- L325 response to server request id=40
- L327 response to server request id=41
- L331 response to server request id=42
- L344 response to server request id=43
- L347 response to server request id=44
- L352 response to server request id=45
- L356 response to server request id=46
- L364 response to server request id=47
- L365 response to server request id=48
- L389 response to server request id=49
- L405 response to server request id=50
- L406 response to server request id=51
- L407 response to server request id=52
- L410 response to server request id=53
- L456 response to server request id=54
- L459 response to server request id=55
- L462 response to server request id=56
- L465 response to server request id=57
- L466 textDocument/hover#5
- L468 textDocument/hover#6
- L470 workspace/didChangeWorkspaceFolders
- L474 response to server request id=58
- L484 response to server request id=59
- L485 response to server request id=60
- L486 response to server request id=61
- L489 response to server request id=62
- L492 response to server request id=63
- L515 response to server request id=64
- L518 response to server request id=65
- L523 response to server request id=66
- L527 response to server request id=67
- L533 response to server request id=68
- L534 response to server request id=69
- L539 response to server request id=70
- L576 response to server request id=71
- L577 response to server request id=72
- L578 response to server request id=73
- L581 response to server request id=74
- L620 response to server request id=75
- L623 response to server request id=76
- L624 textDocument/hover#7
- L626 textDocument/hover#8
- L628 shutdown#9
- L630 exit

## out: notifications and server requests (count, first..last line)
- window/showMessage: x3 L4..L30
- window/workDoneProgress/create: x39 L5..L618
- workspace/semanticTokens/refresh: x9 L9..L573
- workspace/inlayHint/refresh: x9 L10..L574
- workspace/diagnostic/refresh: x16 L11..L622
- client/registerCapability: x4 L41..L514

## out: progress tokens (title, begin line, end line, reports)
- rustAnalyzer/Fetching 'Fetching': begins ['L6', 'L18', 'L32', 'L126', 'L237', 'L305', 'L387', 'L472'], ends ['L8', 'L19', 'L40', 'L134', 'L245', 'L319', 'L401', 'L480'], 48 reports
- rustAnalyzer/Building CrateGraph 'Building CrateGraph': begins ['L44', 'L95', 'L136', 'L346', 'L517'], ends ['L46', 'L97', 'L138', 'L348', 'L519'], 0 reports
- rustAnalyzer/Roots Scanned 'Roots Scanned': begins ['L48', 'L99', 'L350', 'L521'], ends ['L91', 'L124', 'L385', 'L572'], 114 reports
- rustAnalyzer/Building compile-time-deps 'Building compile-time-deps': begins ['L53', 'L328', 'L488'], ends ['L63', 'L342', 'L513'], 0 reports
- rustAnalyzer/Loading proc-macros 'Loading proc-macros': begins ['L104', 'L146', 'L355', 'L526'], ends ['L106', 'L148', 'L357', 'L528'], 0 reports
- rustAnalyzer/cachePriming 'Indexing': begins ['L150', 'L160', 'L253', 'L330', 'L409', 'L491', 'L580'], ends ['L152', 'L226', 'L294', 'L341', 'L453', 'L512', 'L617'], 208 reports
- rust-analyzer/flycheck/0 'cargo check': begins ['L228', 'L296', 'L361', 'L455', 'L530', 'L619'], ends ['L230', 'L298', 'L362', 'L460', 'L531', 'L621'], 0 reports
- rust-analyzer/flycheck/1 'cargo check': begins ['L458', 'L535'], ends ['L463', 'L536'], 0 reports

## out: responses
- L2 response to L1 initialize
- L28 response to L27 textDocument/hover
- L234 response to L233 textDocument/hover
- L302 response to L301 textDocument/hover
- L467 response to L466 textDocument/hover
- L469 response to L468 textDocument/hover
- L625 response to L624 textDocument/hover
- L627 response to L626 textDocument/hover
- L629 response to L628 shutdown

## notable messages
- L4 showMessage type=2: 'Failed to discover workspace.\nConsider adding the `Cargo.toml` of the workspace to the [`linkedProjects`](https://rust-analyzer.github.io/book/configuration.htm'
- L15 showMessage type=1: 'Failed to discover workspace.\nConsider adding the `Cargo.toml` of the workspace to the [`linkedProjects`](https://rust-analyzer.github.io/book/configuration.htm'
- L30 showMessage type=1: 'Failed to load workspaces.'

## failure/absence notes (checked against the lines above)
- ROOTS_ONLY with no root and no folders: three showMessages: L4 warning and L15 error 'Failed to discover workspace', then L30 error 'Failed to load workspaces.' (the empty start is an error state, not a quiet one); each didChangeWorkspaceFolders is answered by a full reload of all workspaces (Fetching again); removing a folder unloads it (hover null after).

---

# contract: roots-only-status  (411 lines; last line L411: dir=in exit)

## in (client to server), in order
- L1 initialize#1
- L3 initialized
- L7 response to server request id=0
- L12 response to server request id=1
- L13 response to server request id=2
- L14 response to server request id=3
- L16 workspace/didChangeWorkspaceFolders
- L17 textDocument/didOpen
- L22 response to server request id=4
- L30 response to server request id=5
- L33 response to server request id=6
- L42 response to server request id=7
- L43 response to server request id=8
- L65 response to server request id=9
- L112 response to server request id=10
- L115 response to server request id=11
- L120 response to server request id=12
- L124 response to server request id=13
- L141 response to server request id=14
- L150 response to server request id=15
- L155 response to server request id=16
- L157 response to server request id=17
- L158 response to server request id=18
- L159 response to server request id=19
- L164 response to server request id=20
- L169 response to server request id=21
- L170 response to server request id=22
- L171 response to server request id=23
- L174 response to server request id=24
- L241 response to server request id=25
- L246 response to server request id=26
- L247 textDocument/hover#2
- L249 workspace/didChangeConfiguration
- L251 response to server request id=27
- L252 textDocument/didSave
- L255 response to server request id=28
- L260 response to server request id=29
- L261 workspace/didChangeWatchedFiles
- L266 response to server request id=30
- L276 response to server request id=31
- L277 response to server request id=32
- L278 response to server request id=33
- L283 response to server request id=34
- L284 response to server request id=35
- L306 response to server request id=36
- L309 response to server request id=37
- L314 response to server request id=38
- L318 response to server request id=39
- L326 response to server request id=40
- L327 response to server request id=41
- L361 response to server request id=42
- L362 response to server request id=43
- L363 response to server request id=44
- L366 response to server request id=45
- L403 response to server request id=46
- L408 response to server request id=47
- L409 shutdown#3
- L411 exit

## out: notifications and server requests (count, first..last line)
- experimental/serverStatus: x7 L4..L400
- window/workDoneProgress/create: x25 L5..L401
- workspace/semanticTokens/refresh: x5 L9..L358
- workspace/inlayHint/refresh: x5 L10..L359
- workspace/diagnostic/refresh: x9 L11..L407
- client/registerCapability: x3 L29..L305
- workspace/configuration: x1 L250

## out: progress tokens (title, begin line, end line, reports)
- rustAnalyzer/Fetching 'Fetching': begins ['L6', 'L20', 'L37', 'L139', 'L264'], ends ['L8', 'L28', 'L62', 'L147', 'L272'], 24 reports
- rustAnalyzer/Building CrateGraph 'Building CrateGraph': begins ['L32', 'L114', 'L149', 'L308'], ends ['L34', 'L116', 'L151', 'L310'], 0 reports
- rustAnalyzer/Roots Scanned 'Roots Scanned': begins ['L40', 'L118', 'L312'], ends ['L110', 'L137', 'L357'], 103 reports
- rustAnalyzer/Building compile-time-deps 'Building compile-time-deps': begins ['L64', 'L280'], ends ['L70', 'L304'], 0 reports
- rustAnalyzer/Loading proc-macros 'Loading proc-macros': begins ['L123', 'L160', 'L317'], ends ['L125', 'L161', 'L319'], 0 reports
- rustAnalyzer/cachePriming 'Indexing': begins ['L163', 'L173', 'L282', 'L365'], ends ['L165', 'L237', 'L303', 'L399'], 112 reports
- rust-analyzer/flycheck/0 'cargo clippy': begins ['L240', 'L254', 'L323', 'L402'], ends ['L244', 'L258', 'L324', 'L406'], 6 reports

## out: responses
- L2 response to L1 initialize
- L248 response to L247 textDocument/hover
- L410 response to L409 shutdown

## notable messages
- L4 serverStatus {'health': 'warning', 'quiescent': True, 'message': 'Failed to discover workspace.\nConsider adding the `Cargo.toml` of the workspace to the [`linkedProjects`](https://rust-analyzer.github.io/book/configuration.html#linkedProjects) setting.'}
- L15 serverStatus {'health': 'error', 'quiescent': True, 'message': 'Failed to discover workspace.\nConsider adding the `Cargo.toml` of the workspace to the [`linkedProjects`](https://rust-analyzer.github.io/book/configuration.html#linkedProjects) setting.\n\nFailed to load workspaces.'}
- L18 serverStatus {'health': 'error', 'quiescent': False, 'message': 'Failed to load workspaces.'}
- L35 serverStatus {'health': 'ok', 'quiescent': False, 'message': None}
- L238 serverStatus {'health': 'ok', 'quiescent': True, 'message': None}
- L262 serverStatus {'health': 'ok', 'quiescent': False, 'message': None}
- L400 serverStatus {'health': 'ok', 'quiescent': True, 'message': None}

## failure/absence notes (checked against the lines above)
- Thoreau's start: no root, no folders, cwd an empty folder: L4 warning and L15 error 'Failed to discover workspace' as serverStatus (no showMessage when the status is declared), quiescent true.
- The folder's load after didChangeWorkspaceFolders (L16): L18 error/false 'Failed to load workspaces.', L35 ok/false, L238 ok/true; the check runs after the status turned quiescent (flycheck begin L240).
- No workspace/configuration at the start; didChangeConfiguration (L249) is answered by one workspace/configuration for the section 'rust-analyzer' (L250), whose answer (L251) the next save uses: the check after L252 is 'cargo clippy' (L254). The flycheck title above is the last one; L240 was 'cargo check'.
- didChangeWatchedFiles of Cargo.toml (L261): L262 ok/false, reload, L400 ok/true.
- The check builds in ${PROJECT}/target/rust-analyzer (cargo.targetDir true; seen on disk, not in the traffic); the cwd stayed empty.

---

# contract: check-beside-build  (263 lines; last line L263: dir=in exit)

## in (client to server), in order
- L1 initialize#1
- L3 initialized
- L10 response to server request id=0
- L11 response to server request id=1
- L12 response to server request id=2
- L14 response to server request id=3
- L16 workspace/didChangeWorkspaceFolders
- L17 textDocument/didOpen
- L22 response to server request id=4
- L30 response to server request id=5
- L33 response to server request id=6
- L39 response to server request id=7
- L43 response to server request id=8
- L83 response to server request id=9
- L93 response to server request id=10
- L96 response to server request id=11
- L101 response to server request id=12
- L105 response to server request id=13
- L137 response to server request id=14
- L147 response to server request id=15
- L148 response to server request id=16
- L150 response to server request id=17
- L152 response to server request id=18
- L239 response to server request id=19
- L244 response to server request id=20
- L245 textDocument/didChange
- L246 textDocument/didSave
- L250 response to server request id=21
- L251 response to server request id=22
- L252 response to server request id=23
- L255 response to server request id=24
- L260 response to server request id=25
- L261 shutdown#2
- L263 exit

## out: notifications and server requests (count, first..last line)
- experimental/serverStatus: x5 L4..L236
- window/workDoneProgress/create: x13 L5..L253
- workspace/semanticTokens/refresh: x3 L8..L247
- workspace/inlayHint/refresh: x3 L9..L248
- workspace/diagnostic/refresh: x5 L13..L259
- client/registerCapability: x2 L29..L92

## out: progress tokens (title, begin line, end line, reports)
- rustAnalyzer/Fetching 'Fetching': begins ['L6', 'L20', 'L37', 'L135'], ends ['L7', 'L28', 'L80', 'L143'], 18 reports
- rustAnalyzer/Building CrateGraph 'Building CrateGraph': begins ['L32', 'L95'], ends ['L34', 'L97'], 0 reports
- rustAnalyzer/Roots Scanned 'Roots Scanned': begins ['L41', 'L103'], ends ['L75', 'L133'], 58 reports
- rustAnalyzer/Building compile-time-deps 'Building compile-time-deps': begins ['L82'], ends ['L91'], 7 reports
- rustAnalyzer/Loading proc-macros 'Loading proc-macros': begins ['L99'], ends ['L107'], 1 reports
- rustAnalyzer/cachePriming 'Indexing': begins ['L151'], ends ['L235'], 82 reports
- rust-analyzer/flycheck/0 'cargo check': begins ['L238', 'L254'], ends ['L242', 'L258'], 4 reports

## out: responses
- L2 response to L1 initialize
- L262 response to L261 shutdown

## notable messages
- L4 serverStatus {'health': 'warning', 'quiescent': True, 'message': 'Failed to discover workspace.\nConsider adding the `Cargo.toml` of the workspace to the [`linkedProjects`](https://rust-analyzer.github.io/book/configuration.html#linkedProjects) setting.'}
- L15 serverStatus {'health': 'error', 'quiescent': True, 'message': 'Failed to discover workspace.\nConsider adding the `Cargo.toml` of the workspace to the [`linkedProjects`](https://rust-analyzer.github.io/book/configuration.html#linkedProjects) setting.\n\nFailed to load workspaces.'}
- L18 serverStatus {'health': 'error', 'quiescent': False, 'message': 'Failed to load workspaces.'}
- L35 serverStatus {'health': 'ok', 'quiescent': False, 'message': None}
- L236 serverStatus {'health': 'ok', 'quiescent': True, 'message': None}

## failure/absence notes (checked against the lines above)
- Thoreau's options (cargo.targetDir true) in folders mode on the project slow (build.rs sleeps 25 s): the user's cargo build runs in target/debug and holds its lock while main.rs is saved (L246); without the option the spike's check waited for that lock; the check begins at L254 and ends at L258, 37 ms later, while the user's build still holds its lock (it ended about 21 s later).

---
