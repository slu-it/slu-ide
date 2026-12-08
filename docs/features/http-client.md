# HTTP Client

**Module:** `modules/http-client` (package `dev.sluide.httpclient`). Decisions: [ADR 0025](../adr/0025-http-client.md)
(format, variables), [ADR 0026](../adr/0026-http-client-window-session.md) (window session, view),
[ADR 0027](../adr/0027-http-client-sending.md) (sending), [ADR 0028](../adr/0028-http-client-secrets.md) (secrets),
[ADR 0056](../adr/0056-http-client-setup-from-the-explorer.md) (setup),
[ADR 0116](../adr/0116-curl-and-http-requests.md) (cURL).

Requests are written in `.http` (or `.rest`) files, in the format of IntelliJ's HTTP client, and run from the editor.

## Setting up a folder

**New HTTP Client Setup** in the file explorer's context menu (on a folder, on the empty area for the opened folder, or
on a file for its folder) creates `http-client.env.json` with an environment `local` with `host` =
`https://example.com`, an empty `local` in `http-client.private.env.json`, a `.gitignore` line for the private file and
`example.http` with `GET {{host}}`, and opens `example.http`. Files that exist are left as they are and a note names
them; an existing `.gitignore` gets the line unless it lists the private file already.

## Writing requests
```http
@base = {{host}}/v1

### Get users
# @name getUsers
# @timeout 10 s
GET {{base}}/users?limit=10
Accept: application/json

### Create a user
POST {{base}}/users
Content-Type: application/json
Authorization: Bearer {{$auth.token("api")}}

{
  "name": "Ada",
  "id": "{{$uuid}}"
}

### Upload
PUT {{base}}/avatar
Content-Type: image/png

< ./avatar.png
```
- `###` separates requests; the text after it names the request (so does `# @name`). `#` and `//` start comments.
- The request line is `METHOD URL` with an optional `HTTP/1.1` or `HTTP/2`; without a method it is a GET. Long URLs
  continue on indented lines (`    &page=2`). Headers follow, then a blank line and the body.
- Bodies: text, `< path` to send a file (relative to the `.http` file; `<@ path` works too), url-encoded forms (line
  breaks before `&` are removed) and `multipart/form-data` split on the boundary of the `Content-Type`.
- Tags before the request line: `# @no-redirect`, `# @no-cookie-jar`, `# @timeout 30 s` (whole exchange, default 60 s),
  `# @connection-timeout 5 s` (`ms`, `s`, `m`; a plain number is seconds).
- `Authorization: Basic user password` (or `user:password`) is encoded for you; `Authorization: Digest user password`
  answers the server's Digest challenge.
- Shortcut+/ (or Shortcut+Shift+7) comments lines out with `#` (and back in).
- Completion (Ctrl+Space, Ctrl on macOS too; it opens by itself while typing and after `{{`, `$`, `.`, `-`, `/`):
  - after `{{`: the file's `@variables`, the variable names of all environments (detail: the environments defining
    them), the `$` variables with their arguments, `$env.` followed by the operating system's variable names, and
    `$auth.token("id")` / `$auth.idToken("id")` for the auth ids of every environment; values are never shown. A name
    that both the file and an environment define is one item, listing the environments and then `@ variable`. Taking
    a name adds `}}`, unless `}}` follows; a `$` variable that needs an argument (`$random.alphabetic`) adds `(`
    instead, to type the argument;
  - methods at the start of a request line and `HTTP/1.1`, `HTTP/2` after the URL;
  - header names in the header block (common ones and those used in the file) and values of well-known headers
    (`Content-Type`, `Accept`, `Authorization`, `Accept-Encoding`, `Cache-Control`, `Connection`);
  - tags after `# @`.

  Ideas left for later (underlined unresolved variables, a hover, going to a definition):
  [http-client-editing-later.md](../ideas/http-client-editing-later.md).
- Highlighting: methods and versions as keywords, URLs as strings, header names as properties, `{{variables}}`, tags and
  `@variables` as annotations, bodies by their `Content-Type` (JSON, XML, HTML), scripts as JavaScript.

## Variables and environments
- `{{name}}` is looked up in this order: dynamic variables, the chosen environment, then `@name = value` lines of the
  file. `{{obj.key}}` reads into objects of the environment.
- Dynamic variables: `{{$uuid}}`, `{{$timestamp}}`, `{{$isoTimestamp}}`, `{{$randomInt}}`,
  `{{$random.integer(1, 10)}}`, `{{$random.float()}}`, `{{$random.alphabetic(8)}}`, `{{$random.alphanumeric(8)}}`,
  `{{$random.hexadecimal(8)}}`, `{{$random.email}}`, `{{$env.HOME}}` (operating system environment).
- Environments come from `http-client.env.json` and, for secrets, `http-client.private.env.json`, each the nearest one
  from the file's folder up to the project folder. Private values win over public ones, key by key:
  ```json
  // http-client.env.json
  {
    "dev": {
      "host": "https://dev.example.com",
      "Security": {"Auth": {"api": {
        "Type": "OAuth2", "Grant Type": "Client Credentials",
        "Token URL": "{{host}}/oauth/token", "Client ID": "sluide", "Scope": "users"
      }}}
    },
    "local": {"host": "http://localhost:8080"}
  }
  // http-client.private.env.json
  {
    "dev": {
      "Security": {"Auth": {"api": {"Client Secret": "s3cret"}}},
      "SSLConfiguration": {"clientCertificate": "certs/client.pem", "clientCertificateKey": "certs/client.key",
                           "hasCertificatePassphrase": true, "verifyHostCertificate": true}
    }
  }
  ```
- Choose the environment in the view's toolbar, after the [Soft Wrap](soft-wrap.md) button ("No environment" first); the choice is remembered per file in the
  window, and follows the file when it is renamed. The files are read again (in the background) on each run and when
  the list opens. Problems in them, and a private file that git would commit (not ignored), are shown in a warning row
  above the editor; the git check needs the window's folder to be the repository root and is repeated whenever the
  git status changes.
- The environment files open beside a form of both files merged, one column per environment, with a lock per value
  for the file it goes in: [http-client-env-editor.md](http-client-env-editor.md).
- An unresolved variable stops the run before anything is sent, naming all missing variables. In body files, missing
  variables are sent as written, with a note.

## Auth
- OAuth2 Client Credentials and Password grants from `Security.Auth.<id>`, used with `{{$auth.token("id")}}` (or
  `{{$auth.idToken("id")}}`). Tokens are acquired when first needed (unless `"Acquire Automatically": false`), kept in
  memory for the window, refreshed shortly before they expire. The Auth menu acquires or clears the token of each
  configuration of the chosen environment, or clears all; the result shows in a group of its own after the toolbar
  buttons, at a fixed width with an ellipsis, and the whole text in its tooltip ([ADR
  0207](../adr/0207-toolbar-groups.md)); the toolbar is one group each for Soft Wrap, Run and Cancel, the environment
  controls, and that result.
- Client certificates (`SSLConfiguration`, private file only): PEM, PKCS#12 or DER; a passphrase is asked for once per
  window. Keys: RSA, EC, Ed25519, Ed448 and DSA as PKCS#8 (PEM `BEGIN PRIVATE KEY` or DER), also in the encrypted
  PKCS#8 form (`BEGIN ENCRYPTED PRIVATE KEY`), RSA as PKCS#1 (`BEGIN RSA PRIVATE KEY`, not encrypted), and any of them
  in a PKCS#12 file; an EC key in SEC1 form (`BEGIN EC PRIVATE KEY`) must be converted with `openssl pkcs8 -topk8`.
  Passphrases are zeroed in memory once the keys are loaded. `"verifyHostCertificate": false` trusts any server certificate for that environment.
- **Save passphrase** in the passphrase dialog (off by default) saves the passphrase encrypted, so it is not asked for
  again after the window closes or the app restarts ([secrets.md](secrets.md)). It is stored in
  `~/.sluide/shared.json` for the pair of certificate and key files, and only once a request worked with it; if saving
  fails, a message says why and the passphrase stays in memory for the window. The box starts checked when a
  passphrase is saved (one that can no longer be decrypted counts as none and is removed). When nothing can be saved
  it is disabled with the reason (e.g. "needs secret-tool"), and a saved passphrase is then kept as it is; otherwise
  unchecking it removes the saved one. A saved passphrase that the key rejects is not tried again in that window: the
  dialog opens instead, and the saved one is replaced when the new one is saved. Saved passphrases are listed by key
  file on Settings → Secrets, where they can be removed.

## Running and the response
- Run the request at the caret with **Run** or Shortcut+Enter in the text (Ctrl+Enter, Cmd+Enter on macOS), or any
  request with the run icon beside its request line. Unsaved changes are sent as they are. **Cancel** stops a running
  request; running again replaces the running one. A caret in a `###` part without a request (only `@variables` or
  comments) runs nothing and says so.
- The response pane opens below the editor on the first run: the status (green 2xx, blue 3xx, orange 4xx, red 5xx and
  failures), time, size, HTTP version and final URL; notes (dropped headers, skipped scripts, token requests, Digest
  answers, truncation); and the tabs **Body** (Pretty or Raw; JSON and XML pretty-printed up to 1 MiB, highlighted by
  `Content-Type`; binary bodies as a summary), **Headers** and **Request** (as sent; credentials of `Authorization`,
  cookie values, headers like `X-Api-Key` or `X-Auth-Token`, and OAuth2 tokens anywhere in it are masked). Long bodies
  are shown in part, with a note.
  Failures (unresolved variables, refused connections, timeouts) take the place of the body.
- Cookies are kept per window (Clear Cookies forgets them); redirects are followed unless `@no-redirect`.

## cURL
Decisions: [ADR 0116](../adr/0116-curl-and-http-requests.md).
- **Copy as cURL** in the editor's context menu copies the request at the clicked line as a POSIX `curl` command, with
  its variables resolved against the chosen environment, the file's `@variables` and the dynamic variables;
  `{{$auth.token(…)}}` and variables without a value stay as written (the message names the latter and what the
  command leaves out), body files get absolute paths, and `-k` is added when the environment's `SSLConfiguration`
  turns off `verifyHostCertificate`. If the request uses values of `http-client.private.env.json`, a dialog asks
  whether to include them or keep them as `{{name}}` (Cancel copies nothing and is the default).
- **Paste cURL as Request** (enabled when the clipboard holds a `curl` command) inserts the command(s) as requests
  after the request at the clicked line, separated by `###`, as one undoable edit. A body line that a `.http` file
  would read as syntax (`< file`, `###`, `> {% … %}`) is refused with a message naming the line.
- The **Converting** tool (Tools → Converting) converts between cURL (POSIX, cmd or PowerShell: read from all three,
  the Shell option picks the output) and HTTP requests, keeping `{{variables}}` as written. What has no counterpart is
  listed below the result: `-k` (configure TLS in the environment's `SSLConfiguration`), curl without `-L` (written as
  `# @no-redirect`), `@variables`, scripts and options like `--proxy`.
- Pasted commands are read as users paste them, not strictly as the shells would: a leading `$ ` is a prompt, a
  backslash followed by CR LF continues a line, a bare CR splits words, `$'\xNN'` gives a code point (not a byte),
  `&` is text in PowerShell and `;` is text in cmd. Written `-F` values that curl would read differently (a leading
  `"`, `@`, `<` or `(`, blanks at either end, or a `;`) use `--form-string`, and file names with `;`, `,`, `"` or
  blanks at either end are quoted.

## Not supported
JavaScript handlers and pre-request scripts (`> {% … %}`, `< {% … %}`; skipped with a note), `>>` saving responses,
`import`/`run`, response history, running all requests, WebSocket, GraphQL and gRPC requests,
`$shared` environments, `.env` files, Authorization Code/Device/Implicit grants, Kerberos/NTLM and AWS auth, proxy
settings of our own (the JDK's system properties apply).
