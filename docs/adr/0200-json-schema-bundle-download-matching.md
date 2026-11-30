# 0200. JSON Schema from our own engine: bundle, explicit download, matching, sources

- Status: accepted; see [0196](0196-in-process-diagnostics-sources.md), [0145](0145-code-intelligence-module.md), [0079](0079-yaml-preview.md), [0047](0047-module-dependencies-and-shared-modules.md); amended by [0203](0203-editor-modules-per-file-type.md)
- Date: 2026-11-29

## Context
Round 4 of the JSON/YAML editing tracker brings JSON Schema to the JSON and YAML editors: completion of keys and
values, hover documentation and validation as diagnostics, also in the files with views of their own (workflows,
compose). Three questions had to be settled before the code: where the schemas come from without a background
fetch, which schema applies to a file, and which engine reads them. A spike measured the engines on SchemaStore's
and the Kubernetes schemas (package.json, GitHub workflow, docker-compose, Deployment, tsconfig) in this sandbox.

## Decision
### The module
`modules/json-schema` is a plain library (no Spring bean, no JavaFX) in the family of `json-yaml`, and depends on it
(`implementation`): validation, completion and hover read json-yaml's value tree (`JsonDocument`, `JsonValue`), its
completion places and `PathSegment`, and `DocumentHints.of(JsonDocument)` fills the matcher's plain per-document hints
(`DocumentHints`: the `$schema` value, `apiVersion`, `kind`) from a tree; the editors fill them from `RootHints` when
there is no tree. Root package: the API (`SchemaRef`, `SchemaCatalog`, `SchemaMatcher`, `SchemaStore`,
`DownloadResult`, the validation, completion, hover and required-fix entry points); `bundle/`, `match/`, `store/`,
`validate/`, `walk/` and `regex/` are internal.

### The bundle (offline, pinned)
- **What:** about 60 files from SchemaStore (the common ones: package.json, tsconfig/jsconfig, eslintrc, prettierrc,
  babelrc, lerna, turbo, deno, GitHub workflow/action/dependabot/issue forms/funding/discussion, GitLab CI, CircleCI,
  Azure Pipelines, docker-compose, devcontainer, Helm Chart, kustomization, mkdocs, pre-commit, pnpm workspace, Claude
  Code settings, commitlint, stylelint), the JSON Schema meta-schemas (draft-04 to 2020-12, with their vocabularies),
  26 Kubernetes kinds of one version (yannh/kubernetes-json-schema, `-standalone-strict`, v1.37.3) and the pinned
  SchemaStore `catalog.json` with 1622 entries, of which the 1619 that name a whole file are read (bundled or not: a
  not bundled one is offered for download).
  Sizes: 4.2 MiB of plain schemas (budget 15 MiB), 5.6 MiB Kubernetes (plain files: far below the size at which a zip
  would pay), 0.55 MiB catalog.
- **Closed under `$ref`.** networknt fails a whole schema on one unresolvable ref, so the build fetches the whole
  `$ref` closure of every schema and records every address a file answers to (`json.schemastore.org` and
  `www.schemastore.org`, each with and without `.json`, the GitHub raw address at master and at the pinned commit, the
  schema's own `$id`, `http://` and `https://` meta-schema spellings). The two SchemaStore hosts are one address for
  every lookup and for the cache key, so a download under one serves both. The `$ref` scan skips the values of
  `enum`, `const`, `default` and `examples` (data), but not a property or definition that is merely named like one.
  A schema whose closure cannot be fetched is dropped and listed in the manifest (`dropped`). From this sandbox that
  is OpenAPI 3.x and Swagger 2.0 (`spec.openapis.org`, 403), Renovate
  (`docs.renovatebot.com`), Biome, Bitbucket Pipelines and the Serverless Framework schema (`aws.amazon.com`): they
  stay in the catalog and are offered for download; rebuilding where those hosts answer bundles them.
- **Pins.** `bundle/update-bundle.py` (run with `python3 -I`, rerunnable by the `update-external-artifacts` skill)
  reads `bundle/pins.txt`: one commit per repository (SchemaStore at `5e3e906`, the yannh repository, compose-go,
  gitlab-foss, azure-pipelines-vscode, devcontainers/spec, deno, turborepo, circleci-yaml-language-server,
  lalcebo/json-schema), the Kubernetes version, and the sha256 of the networknt jar the meta-schemas come from. Every
  GitHub and GitLab address is rewritten to its pinned commit, `curl -L` over https only; a ref to plain http that is
  not a bundled alias drops the schema. `manifest.json` records sha256 and bytes of every file, the draft, the
  catalog names and `fileMatch` globs, Kubernetes `apiVersion` and `kind`; a file fetched again at the same pin must
  have the same sha256. `BundleIntegrityTest` checks every file against the manifest and that every `$ref` resolves
  inside the bundle.
- **Kubernetes files** declare `http://json-schema.org/schema#`, which networknt refuses: the manifest says `draft-07`
  for them and the validator's caller sets that as the fallback dialect.

### Which schema applies (first match wins, one function: `SchemaMatcher.match`)
1. The user's choice for the file (a choice of no schema gives none).
2. The `$schema` value of the document, or, in YAML, the modeline `# yaml-language-server: $schema=<value>` that stands
   before the first content of the document (a modeline at the top of the text applies to every document that has none
   of its own, one right after a `---` line to that document; every `---` starts a document, except one that only
   blank lines, comments and directives precede; what follows a `...` is a new document too). The key wins over the
   modeline. A value that is unusable is ignored and the next rule decides. A value with a pointer fragment
   (`https://host/s.json#/definitions/x`) is unusable too: the schema would have to be cut out of the file, which
   is not supported; a bare `#` at the end (`http://json-schema.org/draft-07/schema#`) is no fragment.
3. Kubernetes, by `apiVersion` + `kind` of the document.
4. The catalog's `fileMatch` globs on the path: `*`, `**`, `?`, classes, `{a,b}`, `!(x)` and a `!` in front of a whole
   pattern (a list matches when a pattern does and no `!` pattern does). A pattern matches from the start of the path
   or right after a `/` and must reach the end of the path, so `package.json` and `.github/workflows/*.yml` match at
   any depth; a leading `/` makes it match from the start only. It is matched against the absolute path,
   so a file inside and outside a project match the same way (the project root plays no part). Catalog order settles
   ties; the matcher is linear in pattern and path (memoised), so no catalog pattern or path takes long. A catalog
   entry whose URL has a pointer fragment (Ansible Tasks File, Ansible Playbook, app-definition.yaml) is left out of
   the catalog: it matches no file and Choose Schema… does not offer it, because validation and hover would read the
   whole file under that URL. Pointer support is on the tracker.

Typed text is usually invalid and then has no tree. The editors still get the hints: `RootHints` (json-yaml) reads the
root `$schema` of JSON and the `apiVersion` and `kind` of each YAML document from the text in one tolerant pass, so
completion and the status keep their schema while a key is half typed. A text over 5 MiB gets no hints.

What a `$schema` or modeline value may name: `https://` (a bundled alias, else the cache, else a ref to download that
carries the address), `http://` only when the bundle holds that address (the meta-schema URLs), a relative path (a
regular file of at most 5 MiB whose real path, symlinks resolved, lies inside the project folder, or inside the file's
own folder when the file is outside any project; `..` that stays inside is fine, one that leaves, a link out, an
absolute path or a system file such as `/proc/self/environ` gives nothing; no network), and nothing else. Case variants
of the scheme, `//host`, backslashes, escapes in the host, user info, non-ASCII or control characters, ports out of
range, `file:`, `data:`, `javascript:`, absolute paths and over-long values are ignored: only a plain lower-case
`https://` URL with an ASCII host ever becomes a fetchable address.

### The network: one exception, a click

Fetching is an explicit action (ADR 0043, 0076) and this is a decided exception **only in the sense that the click is
the explicit action**: nothing fetches on open, on a file change or in the background. `SchemaStore.download(ref,
cancelled)` is the only entry point, called from the banner's Download button; `updateAll` (Code, Update Downloaded
Schemas) refetches what was downloaded, also on a click only. A download fetches the schema and its remote `$ref`s in
one go: https only (a redirect to http is refused), 10 s per file, 5 MiB per file counted on what arrives, at most 50
files, a redirect limit of 5, no credentials in addresses, staged in a folder and moved into `~/.sluide/schemas/` in one
commit (`index.json`: URL, file, fetch time, sha256, replaced atomically; files named by their sha256 and checked on
every read). On any failure nothing is kept; `updateAll` keeps the old files of what fails. Messages name the host only,
never the address (credentials, `docs/safety.md`). `docs/safety.md` gets a line in its Network section.

### The engine
`com.networknt:json-schema-validator:3.0.9` (Apache-2.0), run on the project's Jackson 3 and slf4j-api (its other
runtime dependencies are `jackson-dataformat-yaml` and
`com.ethlo.time:itu`), with remote
fetching off and schemas read through `SchemaTexts` (bundle, then cache). The spike measured, on the sandbox, a cold
load of the GitHub workflow schema at 150 ms and a warm validate of a 200-line workflow at about 0.1-0.2 ms, 1 MB of
JSON at 1-3 ms against package.json's schema and 20-40 ms against the worst case it had (a 1 MB array with
`uniqueItems`); `maxEvaluationDepth` and `maxEvaluationSteps` stop `$ref` loops that otherwise end in a
`StackOverflowError`, a regex factory with a deadline bounds `pattern` (the default JDK regex took 13 s on
`^(.*a){25}$`), and its draft support covers 04 to 2020-12. Completion and hover walk the schema in our own code.
P3 owns the dependency; its first use is the validation.

### Validation
`SchemaValidation.validate(store, ref, doc, text, cancelled)` (package `validate/`) turns our value tree into a Jackson
node iteratively (an `ALIAS` becomes a null node; a number we cannot read, `.inf`, is treated the same), runs the
compiled schema and maps what is left to `SchemaFinding`s: ranges by the value's offsets (a key for an unknown
property, the first character of the object for missing keys, one finding per object listing them), messages in our
words in the style of the live checks (a sentence with a period, keys and strings in double quotes: `Unknown key
"replicaz".`, `Missing required keys: "a", "b".`, `Expected a number, found a string.`) for type, required, enum,
const, unknown keys, min/max, lengths, counts and `pattern`, and the library's message, forced to English (the library
follows the JVM's language otherwise), capitalised and cut to 200 characters for the rest. The library's text for an
enum is never used (it embeds the whole list: ours shows ten values and "…"); strings in enum and const are shown
JSON-quoted, so `"1"` and `1` differ. Only the library call is in a `try`: a bug in our filter or mapper throws in the
tests instead of looking like "no findings".

**Compiled schemas** live in the `SchemaCompiler` the `SchemaStore` holds (its values capture the store). An entry is
keyed by the schema's id and the store's generation, a counter that every successful `CacheIndex.commit` raises, so a
download or `updateAll` makes the next validation compile the new text; the parts a compiled schema loads lazily sit
inside the entry, so the same key covers them. A local file adds its modification time and size to the key. At most 32
entries and 64 MiB of schema text (the root and every part it loaded), least recently used out first. A schema the
library refuses, at compile time or when it first runs and finds a part nowhere, is kept as refused under the same key
and not parsed again until that changes; a text that is too much for the budget does not break its schema.

The library reports every failed branch, so the errors are filtered by exact rules, in this order:

1. **`oneOf`/`anyOf`**, deepest groups first. Per application of the keyword, the branch that got furthest stays: the
   one whose deepest error is at the deepest instance location (an unknown key counts one step below its object),
   then the one with the fewest errors; its errors replace the head's. When the best two are equal on both counts, the
   branch errors go and one summary stands at the value, "Does not match any of the allowed forms." `oneOf` reports a
   head error of its own, `anyOf` does not: its applications are told apart by the instance location the evaluation
   path leads to (`properties`, `items` and the like are one step, combinators and `$ref` none), and the summary made
   for one counts as an error of every branch around it before that group is judged. A branch whose errors all lie at
   a place we cannot judge (below) counts as matched: its group goes, head and branch errors.
2. **`unevaluatedProperties`/`unevaluatedItems`** are dropped when any other error, or a place we cannot judge, lies
   below that object or array: the failing sibling made the library forget the keys it had evaluated (compose-spec
   reports valid keys that way). The cost: a real unknown key beside such a failure shows once the other mistake is
   fixed.
3. **Places we cannot judge** are dropped, after 1 and 2: errors at a YAML alias (it "validates as anything" without
   failing `required`), and, in an object of a YAML document with a `<<` merge key, its `required` errors and the
   unknown-key error for `<<` itself (a `<<` key in JSON is an ordinary key: the caller says which it is, `validate(...,
   yaml, ...)`). This is the merge-key limit: merged keys are not expanded, so what a merge may bring is never held
   against the object (anchors and aliases are not expanded either).
4. **Repeats**: one error per instance location, keyword and key.

Limits: 50 million evaluation steps (a 5 MB text of plain objects validates in about 0.1 s warm; the library has no
cancel hook, so the step budget bounds how long a cancel waits, and `cancelled` is asked before the work, after the
tree and after the check), evaluation depth 1000 (a recursive schema costs two per nesting level, so the 200 levels a
text may nest fit; a `$ref` loop ends here with `ValidationLimitExceededException`, the `StackOverflowError` is
caught as well), at most 1000 findings (the first in the text). `pattern` is matched through the regex package's timed
search, shared with the schema walker (a `CharSequence` that reads the clock and the cancel every 4096 reads): each
match gets 200 ms, and a pattern that runs out passes for the life of the compiled schema and is logged once per
process, without pattern or text; the patterns of one validation also share a budget of 1 s, and once it is used up or
the validation is cancelled every pattern passes for the rest of that run (the run reaches the shared regex factory
through a thread-local set around the library call; neither case skips a pattern for good). A pattern the JDK cannot
compile passes. A schema the library cannot load or run gives no findings. Remote loading is off in the registry; a
`$ref` to a file or a web address is never read.

### Completion and hover
The walker (`walk/`, internal) reads the raw schema JSON (Jackson tree), not the validator's model, which the library
does not expose. A `SchemaIndex` per schema (held by the `SchemaStore` in an `IndexCache`, 12 entries, keyed by
`ref.id`, the store's generation and, for a local file, its modification time and size, so a download or update, or an
edit, makes the next call build a new index and a cache hit reads no text) finds `$id` (also nested ones; the draft-04
`id` too, in a resource that is not 2019-09 or 2020-12) and `$anchor` at schema positions only (not inside `enum`,
`const`, `default` or `examples` values), resolves `$ref` by `#/pointer`, anchor, absolute or relative address, loading
other files through `SchemaTexts` only (at most 100 files; never the network; a relative ref in a local schema file is
not followed). `schemasAt(path, instance)` descends through `properties`, `patternProperties`, `additionalProperties`,
`items`/`prefixItems`/`additionalItems` and expands each node through `$ref`, `allOf`, `anyOf`/`oneOf` (union),
`if`/`then`/`else` (all three) and `dependentSchemas`/`dependencies`; a visited set of (node, base), a depth of 64 and
2000 nodes bound it. Draft-07 and older ignore the siblings of a `$ref` for structure (2019-09 and 2020-12 keep them),
but the title, description and default beside it still document the property (the bundled workflow schema puts them
there). With the document's tree a `oneOf`/`anyOf` branch whose string `const`/`enum` discriminator differs from the
instance is left out; if that leaves no branch, all stay. Only what a branch requires counts as its discriminator: the
properties it reaches through `$ref` and `allOf`, never those under `if`/`then`/`else`, a nested `anyOf`/`oneOf` or
`dependentSchemas` (conditions and alternatives, not requirements). While a value is being typed the member of that key
is not a discriminator (`kind: b‸` still offers `a` and `ab`). `additionalItems` applies only beside an `items` array.

Insert rules. KEY: JSON `"key": ` always in full (the replace range of the place covers the typed quote and an
auto-closed one); YAML `key: `. A scalar `default` (string, number, boolean) follows: JSON-encoded, in YAML plain where
it reads back as the same string, double-quoted otherwise (`yes`, `1`, `2020-01-02`, a leading indicator, `: `, ` #`).
An empty-string default is left out for keys as for values. A YAML key whose schema is only an object, or only an array,
and has no scalar default inserts `key:`, a line break, the member indent and two spaces (`- ` added for an array); JSON
inserts `"key": ` only. YAML keys are quoted only when plain would not parse. Inside a YAML flow collection
(`CompletionPlace.flow`) an object or array key inserts `key: ` only (a block line break is invalid there) and keys and
values with `,`, `[`, `]`, `{` or `}` are quoted. Items: properties in schema order, `deprecated` last, detail the types
(`enum` for a limited value). VALUE: `enum`/`const` scalars, `true`/`false` for a boolean type, `null` only for a type
that is nothing else (the Kubernetes `[X, "null"]` types offer none), a scalar default (not `""`) first. Scalar-item
rule: a KEY place whose path ends in an index and that has no keys yet also offers the VALUE items of that index's
schema after the keys (`on: [pu` in a workflow); an empty list item (`- `, a VALUE place) in a block sequence offers the
keys of the item first (their member indent is two columns right of the dash) and then its values; in JSON and in a flow
sequence it offers values only, since no key can start there.

A `description` is plain text: its `<` is escaped (`\<job_id>` must not read as a tag); a `markdownDescription` is kept
as given (the Markdown view drops HTML itself); the hover's bold title is escaped as Markdown.

Hover: the innermost key, value or item at the offset gives bold title (else the key), description, `Type:`, `Default:`,
`Allowed:` (first 20) and `Schema: <name>`; the root needs a title or description. "Add required keys" inserts one line
per missing key (placeholder: default, first enum value, `""`/`0`/`false`/`{}`/`[]`/`null` by the first type) at the end
of the object in its layout: JSON commas, a trailing comma kept, member indentation of the last member (parent plus one
unit for an empty object), comments at the end of the line stay, a one-line object becomes multi-line (every member that
shares a line behind a bare comma moves to a line of its own); YAML block: below the last member at its column; YAML
flow: inside the braces (text with `,[]{}` quoted); an implicit pair of a flow sequence (`[a: 1]`) gets no edits. Line
breaks follow the text. The editor area always holds `\n` (ADR 0020), so the `\n` of completion is never a mismatch
there; the CRLF handling of the required-keys edits matters only for callers outside the editor. Limits: a
`patternProperties` regex gets 30 ms per key through the same timed search and one that runs out matches nothing from
then on, for that index; `$dynamicRef` and `$recursiveRef` are not followed (completion inside the nested schemas of a
2020-12 schema file gives nothing).

### The schema UI in `ide`
- **Choices** are kept by `ProjectSchemaChoices` over `ProjectDataStore.fileData`: the file's field `jsonSchema` holds
  `{"id": "<ref.id>"}` or `{"none": true}`; Use Automatic removes it. A file's choice is read from the store once (it
  scans and parses every project file under its lock, and the sources ask on every edit) and then remembered, also
  "nothing stored"; `set` updates it, and the explorer's moves and deletes call `SchemaChoices.forgetUnder` because the
  store re-keys per-file data then. What was read is remembered per project file (the project of a file changes as
  windows open and close), and a `set` is never overwritten by a slower read. It is read by id among the catalog entries
  and Kubernetes kinds; an unknown id is no choice and stays in the file. The project of a file is the deepest folder
  that a window registered (`addProjectFolder`, closed with the window); a file inside none keeps its choice in memory
  for the run of the app, nothing is written (not `shared.json`). Every window listens for choices and runs the sources
  of that file again, so a choice made in one window shows in the others. A chosen catalog entry that has been
  downloaded since counts as downloaded when the matcher is asked.
- **Choose Schema…** is `showSourceChooser` (code-intelligence, a public entry onto the internal search popup): the
  bundled and downloaded catalog entries, then the Kubernetes kinds; a not downloaded entry is not listed.
- **Open Schema** opens a schema file the document names as it is, and a bundled or downloaded schema as a copy in
  `~/.sluide/schema-copies/` (`SchemaStore.text` is public for this): named by the schema's name with characters
  outside `A-Za-z0-9._-` replaced by `_` (80 at most; an empty name is `schema`), written through a temp file and
  `ATOMIC_MOVE`, replaced without asking since the app owns the folder, opened read-only with a banner
  (`SchemaCopyExtension` locks every file under the folder).
- **Update Downloaded Schemas** (Code menu) runs `JsonSchemas.updateAll` on a virtual thread as a task row with a
  cancel and tells the same listeners as a download, so every window refreshes its open editors; the window shows the
  result's message in a dialog.

## Rejected
- **Language servers** (the YAML and JSON servers of VS Code): Node, a process per window, their own fetching of
  schemas (no control of hosts) and no seam for our hover and completion documentation.
- **Automatic download** (on open, when a schema is missing): a fetch the user did not ask for, to hosts named by the
  file's content; against ADR 0043. Also no automatic refresh.
- **Other engines.** dev.harrel `json-schema` 1.9.1 and json-sKema 0.33.0 were measured by the spike and not chosen.
  json-sKema only knows draft 2020-12 (a draft-04 schema with a boolean `exclusiveMinimum` failed to load), loads
  every ref through a loader of its own and does not let the caller set the regex engine. dev.harrel was as fast
  (warm validate of a workflow 0.18 ms) but, like networknt without limits, ended `$ref` loops in a
  `StackOverflowError`; networknt is the one whose `maxEvaluationDepth`/`maxEvaluationSteps` and regex factory the
  spike used to bound loops and `pattern`.
- **A user glob mapping, CRDs and other Kubernetes versions:** later (the ideas page).

## Consequences
- The editors know the common schemas offline; anything else is one click away and then stays in the cache.
- Updating the bundle is a script run with a diff to review; the pins make a rebuild reproducible and the integrity test
  catches a hand-edited file or a ref that leaves the bundle.
- The app carries about 10 MiB more resources (a fat jar compresses them).
- The matcher has no project root, which keeps it a pure function of the path.
