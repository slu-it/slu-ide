# JSON and YAML editing: ideas being built

The JSON and YAML editors show highlighted source beside a foldable preview that updates on save
([json-preview.md](../features/json-preview.md), [yaml-preview.md](../features/yaml-preview.md)), with Copy Formatted
and a parse error in the preview after a save. Round 1 added live errors and warnings with quick fixes and F2
([json-yaml-checks.md](../features/json-yaml-checks.md), [ADR 0196](../adr/0196-in-process-diagnostics-sources.md)).
This page lists the ideas still open. It is the tracker for the rounds that build them one after the other: each round becomes a feature
and is removed from this page when it is done.

## 2. Path at the caret and Copy Path

- The path of the value at the caret in the status line or a breadcrumb, from the same paths the preview uses for
  its folds (JSON Pointer; YAML `/0/spec/containers/1`).
- **Copy Path** in several notations: `/spec/containers/1/image`, `$.spec.containers[1].image`,
  `spec.containers[1].image`, for jq, kubectl, Helm and Spring.
- Open questions: where it shows, which notation is the default, keys that need quoting (`$["a.b"]`).

## 3. Reformat, minify and sort keys in the source

- **Reformat File** (indentation from `.editorconfig`), **Minify** (JSON) and **Sort Keys** as editor actions in one
  undo step, on the logic of Copy Formatted and the Converting tool ([converting.md](../features/converting.md)).
- Open questions: comments in JSONC and YAML (Copy Formatted drops them, a source action must not), reformatting a
  selection only, sorting recursively or one level.

## 4. JSON Schema: completion, hover docs, validation

- Schemas matched from SchemaStore by file name (`package.json`, `tsconfig.json`, `.gitlab-ci.yml`, OpenAPI,
  Kubernetes, `renovate.json`), from a `$schema` key and from `# yaml-language-server: $schema=…` comments.
- Completion of keys and enum values, hover docs from `description`, validation as diagnostics. Also for the files
  with views of their own (GitHub Actions workflows, compose files), which have no completion today.
- Two ways: the JSON and YAML language servers through the LSP client (most features, needs Node), or an own engine
  in Kotlin on a JVM JSON Schema validator, like the `.http` completion
  ([ADR 0195](../adr/0195-http-file-completion.md)); leaning to the own engine.
- Open questions: schema download and caching (hosts to allow, offline), which drafts, Kubernetes schemas by
  `apiVersion`/`kind`, user mappings of files to schemas.

## 5. YAML anchors as symbols

- Go to definition from `*alias` to `&anchor`, find usages, rename.
- A hover on an alias shows the value it stands for.
- A **Show Resolved** mode of the preview that expands aliases and `<<` merges (the preview never expands them, which
  stays the safe default).
- Open questions: limits for the resolved view (YAML bombs), anchors across `---` documents (they do not cross).

## 6. Navigating big files

- File structure and go to symbol for keys ([ADR 0149](../adr/0149-rename-file-structure-go-to-symbol.md)).
- Multi-document YAML outlined by `kind/metadata.name`, so a long Kubernetes manifest becomes navigable.
- A filter box in the preview (JSONPath or a jq subset) that narrows a big file to the part of interest.
- Open questions: which query language, whether the filter result can be copied, behaviour past the 100 000-node
  limit.

## 7. Editing helpers

- Click in the preview jumps to the source line.
- A live preview while typing (debounced), as an option.
- **Paste as YAML / Paste as JSON**: pasted JSON in a YAML file (and the other way) is offered for conversion, on the
  Converting tool.
- YAML Enter: after `key:` the next line is indented, after `- item` the list continues.
- An escaped JSON string inside a value opens unescaped for editing and is written back escaped; a hover decodes
  values that look like a JWT or Base64.
- Semantic compare: a JSON/YAML diff that ignores key order and formatting, beside git's compare.
- Spring Boot `application.yml`: completion and hovers from `spring-configuration-metadata.json`.

## Left out of round 1 (live checks)

- **Silencing a warning:** a setting per warning kind (Settings → Editor → JSON & YAML) or an inline
  `# thoreau: ignore` comment in YAML. Parse errors are never silenced.
- **JSON5 checks:** `.json5` has no checks; it needs a scanner of its own (unquoted keys, single quotes, hex, `NaN`).
- **Several parse errors at once:** the parser stops at the first error (except per line in JSON Lines); error
  recovery would show the next ones too.
- **More YAML 1.1 readings:** `0_755` (octal 493), `0b101` (5), `1_000` (1000) and `+0x1F` (31) are numbers in 1.1
  and strings in 1.2; only the four traps of round 1 are flagged.
- **YAML key identity by resolved value:** `!!int 1` and a plain `1`, or `true` and `True`, are one key for YAML but
  are not reported as duplicates; a quoted key with a non-string tag (`!!int "1"`) counts as a string.
- **The YAML preview on `json-yaml`:** `YamlProblem` copies the preview's error wording (`YamlTree.describe`); the
  preview could read through `json-yaml` instead.
