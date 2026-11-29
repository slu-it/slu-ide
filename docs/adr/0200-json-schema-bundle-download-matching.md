# 0200. JSON Schema from our own engine: bundle, explicit download, matching, sources

- Status: accepted; see [0196](0196-in-process-diagnostics-sources.md), [0145](0145-code-intelligence-module.md), [0079](0079-yaml-preview.md), [0047](0047-module-dependencies-and-shared-modules.md)
- Date: 2026-11-29

## Context
Round 4 of the JSON/YAML editing tracker brings JSON Schema to the JSON and YAML editors: completion of keys and
values, hover documentation and validation as diagnostics, also in the files with views of their own (workflows,
compose). Three questions had to be settled before the code: where the schemas come from without a background
fetch, which schema applies to a file, and which engine reads them. A spike measured the engines on SchemaStore's
and the Kubernetes schemas (package.json, GitHub workflow, docker-compose, Deployment, tsconfig) in this sandbox.

## Decision
### The module
`modules/json-schema` is a plain library (no Spring bean, no JavaFX) in the family of `json-yaml`. It has no
dependency on `json-yaml`: the matcher takes plain per-document hints (`DocumentHints`: the `$schema` value,
`apiVersion`, `kind`), so the editors' modules fill them from their own trees. Root package: the API (`SchemaRef`,
`SchemaCatalog`, `SchemaMatcher`, `SchemaStore`, `DownloadResult`); `bundle/`, `match/` and `store/` are internal.

### The bundle (offline, pinned)
- **What:** about 60 files from SchemaStore (the common ones: package.json, tsconfig/jsconfig, eslintrc, prettierrc,
  babelrc, lerna, turbo, deno, GitHub workflow/action/dependabot/issue forms/funding/discussion, GitLab CI, CircleCI,
  Azure Pipelines, docker-compose, devcontainer, Helm Chart, kustomization, mkdocs, pre-commit, pnpm workspace, Claude
  Code settings, commitlint, stylelint), the JSON Schema meta-schemas (draft-04 to 2020-12, with their vocabularies),
  26 Kubernetes kinds of one version (yannh/kubernetes-json-schema, `-standalone-strict`, v1.37.3) and the pinned
  SchemaStore `catalog.json` with all 1622 entries (bundled or not: a not bundled one is offered for download).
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
   modeline. A value that is unusable
   is ignored and the next rule decides.
3. Kubernetes, by `apiVersion` + `kind` of the document.
4. The catalog's `fileMatch` globs on the path: `*`, `**`, `?`, classes, `{a,b}`, `!(x)` and a `!` in front of a whole
   pattern (a list matches when a pattern does and no `!` pattern does). A pattern matches from the start of the path
   or right after a `/` and must reach the end of the path, so `package.json` and `.github/workflows/*.yml` match at
   any depth; a leading `/` makes it match from the start only. It is matched against the absolute path,
   so a file inside and outside a project match the same way (the project root plays no part). Catalog order settles
   ties; the matcher is linear in pattern and path (memoised), so no catalog pattern or path takes long.

What a `$schema` or modeline value may name: `https://` (a bundled alias, else the cache, else a ref to download that
carries the address), `http://` only when the bundle holds that address (the meta-schema URLs), a relative path (a
regular
file of at most 5 MiB whose real path, symlinks resolved, lies inside the project folder, or inside the file's own
folder when there is no project; `..` that stays inside is fine, one that leaves, a link out, an absolute path or a
system file such as `/proc/self/environ` gives nothing; no network), and nothing else. Case variants of the scheme,
`//host`, backslashes, escapes in the host, user info, non-ASCII or control characters, ports out of range,
`file:`, `data:`, `javascript:`, absolute paths and over-long values are ignored: only a plain lower-case `https://`
URL with an ASCII host ever becomes a fetchable address.

### The network: one exception, a click
Fetching is an explicit action (ADR 0043, 0076) and this is a decided exception **only in the sense that the click is
the
explicit action**: nothing fetches on open, on a file change or in the background. `SchemaStore.download(ref,
cancelled)` is the only entry point, called from the banner's Download button; `updateAll` (Code, Update Downloaded
Schemas) refetches what was downloaded, also on a click only. A download fetches the schema and its remote `$ref`s in
one go: https only (a redirect to http is refused), 10 s per file, 5 MiB per file counted on what arrives, at most 50
files, a redirect limit of 5, no credentials in addresses, staged in a folder and moved into `~/.sluide/schemas/` in
one commit (`index.json`: URL, file, fetch time, sha256, replaced atomically; files named by their sha256 and checked
on every read). On any failure nothing is kept; `updateAll` keeps the old files of what fails. Messages name the host
only, never the address (credentials, `docs/safety.md`). `docs/safety.md` gets a line in its Network section.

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
node iteratively (an `ALIAS` becomes a null node and every error at that place is dropped afterwards, so it "validates
as anything" without failing `required`; a number we cannot read, `.inf`, is treated the same), runs the compiled schema
(cached per `SchemaRef.id` in the store's compiler, 32 at most, least recently used out first, thread-safe) and maps
what is left to `SchemaFinding`s: ranges by the value's offsets (a key for an unknown property, the first character of
the object for missing keys, one finding per object listing them), messages in our words for type, required, enum,
const, unknown keys, min/max, lengths, counts and `pattern`, the library's message cut at 200 characters otherwise,
never the library's text for an enum (its message embeds the whole list: ours shows ten values and "…"). The library
reports every failed branch, so the errors are filtered by exact rules, in this order:

1. **`oneOf`/`anyOf`**, deepest groups first. Per application of the keyword, the branch that got furthest stays: the
   one whose deepest error is at the deepest instance location (an unknown key counts one step below its object),
   then the one with the fewest errors; its errors replace the head's. When the best two are equal on both counts, the
   branch errors go and one summary stands at the value, "Does not match any of the allowed forms". `oneOf` reports a
   head error of its own, `anyOf` does not: its applications are told apart by the instance location the evaluation
   path leads to (`properties`, `items` and the like are one step, combinators and `$ref` none).
2. **`unevaluatedProperties`/`unevaluatedItems`** are dropped when any other error lies below that object or array:
   the failing sibling made the library forget the keys it had evaluated (compose-spec reports valid keys that way).
   The cost: a real unknown key beside such a failure shows once the other mistake is fixed.
3. **Repeats**: one error per instance location, keyword and key.

Limits: 50 million evaluation steps (a 5 MB text of plain objects validates in about 0.1 s warm; the library has no
cancel hook, so the step budget bounds how long a cancel waits and `cancelled` is asked before the work, after the
tree and after the check), evaluation depth 1000 (a recursive schema costs two per nesting level, so the 200 levels a
text may nest fit; a `$ref` loop ends here with `ValidationLimitExceededException`, the `StackOverflowError` is
caught as well), each `pattern` match 200 ms through a `CharSequence` that reads the clock every 4096 reads (a pattern
that runs out passes from then on and is logged once, without pattern or text; a pattern the JDK cannot compile
passes), at most 1000 findings (the first in the text). A schema the library cannot load or run (a part that is
neither bundled nor cached, a loop, a budget) gives no findings. Remote loading is off in the registry; a `$ref` to a
file or a web address is never read.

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
