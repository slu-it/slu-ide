# JSON and YAML editing: ideas being built

The JSON and YAML editors show highlighted source beside a foldable preview that updates on save
([json-preview.md](../features/json-preview.md), [yaml-preview.md](../features/yaml-preview.md)), with Copy Formatted
and a parse error in the preview after a save. Round 1 added live errors and warnings with quick fixes and F2
([json-yaml-checks.md](../features/json-yaml-checks.md), [ADR 0196](../adr/0196-in-process-diagnostics-sources.md)),
round 2 the key path at the caret with Copy and Go to ([json-yaml-paths.md](../features/json-yaml-paths.md),
[ADR 0197](../adr/0197-key-paths-at-the-caret.md)), round 3 Reformat, Minify and Sort Keys in the source
([json-yaml-format.md](../features/json-yaml-format.md), [ADR 0198](../adr/0198-format-sources.md)) and editors that
survive very long lines ([ADR 0199](../adr/0199-long-lines.md)), round 4 JSON Schema completion, hover docs and
validation ([json-yaml-schemas.md](../features/json-yaml-schemas.md),
[ADR 0200](../adr/0200-json-schema-bundle-download-matching.md)), round 5 YAML anchors as symbols and the preview's
Resolved mode ([yaml-anchors.md](../features/yaml-anchors.md), [ADR 0201](../adr/0201-in-process-symbol-sources.md)).
This page lists the ideas still open. It is the tracker for the rounds that build them one after the other: each round becomes a feature
and is removed from this page when it is done.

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

## Left out of round 2 (key paths)

- **Wildcards and filters in Go to:** `$..name`, `[*]`, `?(...)`, jq pipes; Go to takes names and indexes only.
- **Copying the value itself** at the caret (as JSON, as YAML), beside Copy … Path.
- **Breadcrumbs for other languages:** the `KeyPathSource` seam could show LSP `documentSymbol` paths in Python,
  TypeScript or Java editors.
- **The document or line in copies:** `doc 2` / `line 3` are shown but never copied; a notation that addresses them
  (yq `select(documentIndex == 1)`, a JSON Lines line number) could be offered.
- **Keyboard access to the preview's copy menu:** the context-menu key opens nothing in the preview.
- **A comment between `-` and its value** (`- # c` then the value on the next line) and explicit entries (`? - a`)
  keep the value start as the item's start in the index and the preview.

## Left out of round 3 (reformat, minify, sort keys)

- **Reformat on save**, as an option per language.
- **Language-server formatting behind Reformat File** (`textDocument/formatting`), through the same format-source seam.
- **Copy Formatted on the new formatter**, keeping comments, instead of the preview's Jackson writer.
- **Minify and flow style for YAML.**
- **Reformat of JSON5.**
- **Schema-aware key order** for Sort Keys (the schema's property order instead of the alphabet).
- **Long lines:** colour and find highlights past the first 2000 tokens of a line, and soft wrap of lines over 20,000
  characters ([ADR 0199](../adr/0199-long-lines.md)).

## Left out of round 4 (JSON Schema)

- **User mappings of files to schemas** (globs in settings or project data), beyond the per-file choice.
- **Kubernetes:** CRDs, other Kubernetes versions than the bundled one, and kinds outside the bundled set.
- **More bundled schemas:** OpenAPI, Swagger, Renovate, Biome, Bitbucket Pipelines and Serverless were dropped from
  the bundle (their hosts refused the vendoring fetch); they still match from the catalog and download on a click.
- **Go to the schema definition** of a key, or Open Schema at the key (schema-aware Sort Keys: round 3's list).
- **Merge keys and aliases expanded** for validation, completion and hover (`<<` is only exempt from unknown-key and
  required errors).
- **Hover in invalid text**, and YAML completion after a syntax error above the caret.
- **Schemas that are a part of a file:** catalog entries and `$schema` values with a pointer fragment
  (`…#/definitions/tasks`: Ansible Tasks File, Ansible Playbook, app-definition.yaml) are left out.
- **JSON5**, and schemas for **JSON Lines** (per line).
- **Automatic refresh** of downloaded schemas (only Code → Update Downloaded Schemas refreshes), and `$dynamicRef`.
- **Completion niceties:** a comma added after a JSON member inserted by completion; the catalog name for a bundled
  schema reached through an alias address (it shows the file name, e.g. `prettierrc.json`); a clearer hover type for
  `oneOf` of a boolean and an enum (it says `enum`).
- **Refresh of embedded editors** that are not tabs (a Compose view's source) after a download, and dropping the
  cached schema choices of a project removed from the recent list.

## Left out of round 5 (YAML anchors)

- **Anchors in File Structure** (Shortcut+F12 listing the anchors of a YAML file), and a "Remove anchor" quick fix on
  the unused-anchor warning.
- **A resolved-value hover** (the alias's value with its own aliases and merges expanded).
- **Navigation after a syntax error:** the index stops at the first error, so places after it get no definition, usages
  or rename.
- **Resolved preview keys by value:** `0x1F`/`31`, `yes`/`true` and equal collection keys count as different keys in a
  merge, unlike SnakeYAML.
- **Fold paths in the JSON (and XML) preview:** a long key over many folds makes the page as large as the written YAML
  view's was before its page cap; the same cap would bound it.
- **Cancellation:** the anchor index for hover and completion cannot be cancelled on a cache miss (up to 5 MiB).
