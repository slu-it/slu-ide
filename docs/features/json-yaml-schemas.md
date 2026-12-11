# JSON Schema in JSON and YAML editors

Decision, bundle, matching rules and engine: [ADR 0200](../adr/0200-json-schema-bundle-download-matching.md). Round 4
of [the tracker](../ideas/json-yaml-editing.md).

**Module:** the schema UI (`JsonSchemas`, the sources, the status item, the chooser, Open Schema, Update Downloaded
Schemas) is in `json-yaml-editor` (`dev.sluide.editors.jsonyaml.schema`) on the `json-schema` engine; `ide` only
calls `SchemaUpdates` from the Code menu and `JsonYamlContribution.forgetSchemaChoices` when the explorer
moves or deletes files.

## Where it applies
- JSON, JSONC and YAML files (`.json`, `.jsonc`, `.yml`, `.yaml` and the other names the JSON viewers open), in every
  editor that shows them: a plain tab, the source of a preview, Compose, workflows, `http-client.env.json`. Other
  files (a `.txt` with JSON in it) get nothing, even with a schema chosen.
- Four things use the schema: warnings (see the diagnostics), completion, hover and the status item. They all ask the
  same function, so they always agree on which schema a file has.
- Nothing is read or fetched in the background. A text over 5 MiB is not checked against a schema, gets no
  completion or hover from it, and its status says "(not checked: file too large)".

## Which schema applies
The first match wins; one function decides for all four features (`SchemaMatcher`, `JsonSchemas.schemasFor`):
1. **The choice for the file**: Choose Schema…, No Schema (no schema at all), see below.
2. **`$schema`** of the JSON root, or in YAML the modeline `# yaml-language-server: $schema=<value>` before the first
   content (a modeline at the top applies to every document that has none of its own; one right after `---` to that
   document). The key wins over the modeline. A value is an `https://` address (a bundled schema if the bundle holds
   it, else the downloaded one, else the banner offers the download) or a path relative to the file, read from disk
   and only inside the project folder (or the file's own folder outside any project); no network. Meta-schema
   addresses as `$schema` of a schema file validate the file as a schema. Everything else is ignored and the next rule
   decides: an address with credentials (`https://user:pass@host/...`), an `http://` address (it works only for an
   address the bundle holds, such as the meta-schemas), an absolute path, `file:`, `data:` and any other scheme,
   backslashes, control characters, values that are too long, and an address with a pointer fragment
   (`...schema.json#/definitions/x`; a bare `#` at the end is fine).
3. **Kubernetes**, by `apiVersion` and `kind` of each YAML document (a manifest with `---` documents has one schema
   per document).
4. **The SchemaStore catalog**, by the `fileMatch` globs against the file's path (`package.json`,
   `.github/workflows/*.yml`, `docker-compose*.yml`, ...). Entries whose address points into a file (a fragment: the
   Ansible tasks file and playbook, app-definition.yaml) are left out: they match no file and are not offered in
   Choose Schema….

## The bundle
Offline, pinned to one SchemaStore commit: the common schemas (package.json, tsconfig/jsconfig, ESLint, Prettier,
Babel, Lerna, Turborepo, Deno, GitHub workflow, action, dependabot, issue forms, funding and discussion forms, GitLab
CI, CircleCI, Azure Pipelines, docker-compose, devcontainer, Helm Chart, kustomization, mkdocs, pre-commit, pnpm
workspace, Claude Code settings, commitlint, stylelint), the JSON Schema meta-schemas (draft-04 to 2020-12) and 26
Kubernetes kinds of one version (Deployment, StatefulSet, DaemonSet, Pod, Service, ConfigMap, Secret, Ingress, Job,
CronJob, Role, ClusterRole, NetworkPolicy, HorizontalPodAutoscaler and more), plus the whole SchemaStore catalog of
1619 names so that the others can be matched and offered. The exact list and sizes are in the ADR and the bundle's
`manifest.json`; the bundle is updated with the app (the `update-external-artifacts` skill).

## Completion and hover
- **Completion** works in partly typed, invalid text. In key position it offers the schema's properties (through
  `$ref`, `allOf`, `anyOf`/`oneOf`, `if`/`then`/`else`) without the keys already there, deprecated ones last; the
  detail is the type and the documentation pane shows the description. Inserting writes `"key": ` (JSON) or `key: `
  (YAML), with the scalar default behind it when the schema has one. In value position it offers `enum` and `const`
  values, `true` and `false` for booleans, `null`. Triggers: typing a word character, Ctrl+Space, and `"` in JSON.
- **Hover** (mouse or F1) on a key or a value shows the title, the description, type, default, the first 20 allowed
  values and "Schema: <name>", below the diagnostics' section where a diagnostic is there too. Nothing without a
  schema.

## Warnings and Add required keys
A finding of the schema is a warning at the offending value (the key for an unknown key, the opening of the object
for missing keys), with the code `schema: <name>`, only while the text has no syntax error and is at most 5 MiB, at
most 1000 of them. Messages are ours: `Expected a number, found a string.`, `Missing required keys: "a", "b".`,
`Unknown key "x".`. A missing-required warning offers the quick fix **Add required keys** (Alt+Enter): all missing keys
with placeholders (the default, the first enum value, else `""`, `0`, `false`, `{}`, `[]`, `null` by type), as one undo
step. See [json-yaml-checks.md](json-yaml-checks.md).

## The status item and its menu
On the right of the status line below the text, before the metrics (the source zone, ADR 0213): `Schema: GitHub Workflow` (the catalog name,
`Deployment (apps/v1)`, or the schema file's name), `+N` when the documents of a YAML file have more than one,
`Schema: none` after No Schema. Hidden when no schema applies and none is chosen. The tooltip lists each schema with
where it comes from (bundled, downloaded, local file, not downloaded). A click opens a menu:
- **Choose Schema…** opens a search popup at the editor with the schemas that can be read now: the catalog entries
  that are bundled or downloaded (right-hand text `bundled` or `downloaded`), then the Kubernetes kinds
  (`Kubernetes`), each group sorted by name ignoring case. Typing filters by a case-insensitive part of the name;
  Up/Down, Enter or a double-click takes one, Escape closes; with no match it says "No schemas". The current choice is
  selected first. A schema that is not downloaded is not listed: it is reached by its banner or a `$schema`.
- **Open Schema** (one entry per schema, `Open Schema: <name>`, for a multi-document YAML file), for the schemas that
  can be read now (none for one that is not downloaded). A schema file the document names opens itself, in a normal
  tab: it is your file. A bundled or downloaded schema is written to a copy under `~/.sluide/schema-copies/` (the
  schema's name with every character outside `A-Za-z0-9._-` replaced by `_`, at most 80 characters, plus `.json`; a
  copy of the same name is replaced without asking, the folder is the app's) and that copy opens in a tab, read-only,
  with the banner "A copy of the JSON Schema for <name>. Read-only." An open tab of the copy is selected and reads the
  file again.
- **No Schema** turns schemas off for the file. **Use Automatic** (only after a choice) goes back to the matching
  rules.

## The banner and Download
A schema known by address but not here (a catalog entry that is not bundled, a remote `$schema`) shows a quiet banner
above the text: "The JSON Schema for <name> is on <host>." with **Download** and **No Schema**. The banner names the
host only, never the address. Download fetches the schema and its remote `$ref`s in that click: https only, 10 s and
5 MiB per file, at most 50 files, into `~/.sluide/schemas/`; while it runs the banner says so, a failure shows its
message (the host only) with **Retry**; on success every open editor that has the schema reads it. Nothing else ever
fetches (ADR 0200, `docs/safety.md` Network).

## Code → Update Downloaded Schemas
At the end of the Code menu, after a separator, no key. It fetches every downloaded schema again, as a background row
"Updating downloaded JSON Schemas" with a cancel, and then shows the result in a dialog ("Updated 2 downloaded
schemas.", the hosts that failed, or "There are no downloaded schemas to update."). A schema that cannot be fetched
keeps its old files; cancelling keeps all old files. The item is disabled while an update runs in the window. When it
ends, the open editors of every window read their schemas again. Bundled schemas change with the app only.

## Choices kept per file
- A choice (a schema, or none) is stored as plain text in the project's data under `~/.sluide/projects` (the file's
  entry, field `jsonSchema`: `{"id": ...}` or `{"none": true}`); Use Automatic removes it. It follows the file when
  the explorer moves or renames it, and a delete drops it, like other per-file data. The choice of a file is read from
  the project data once and then remembered; the explorer's moves and deletes make it read again.
- A file outside any open project keeps its choice for the run of the app only (nothing is written, not even to
  `shared.json`).
- The deepest project folder of the open windows that holds the file counts.
- A choice made in one window updates the same file in other windows. A choice for a schema the catalog does not know
  (another app version) counts as none and is left in the file.

## Limits
The 5 MiB text limit is above. Texts nest at most 200 deep. A schema may take at most 50 million evaluation steps and
a `pattern` 200 ms; what runs out passes (ADR 0200 lists them).

## Known limits
- YAML merge keys (`<<`) and aliases are not expanded: what they bring is neither validated nor offered, and a `<<`
  object is not held to its required keys.
- No hover in invalid text (hover needs the tree); completion works there.
- No completion after a syntax error above the caret in YAML.
- Editors that are not tabs of the editor area (embedded in a view) are not refreshed when a download or an update
  ends; only the open tabs are.
- One Kubernetes version (v1.37), 26 kinds of the common built-in resources.
- No CRDs: a custom resource gets no schema unless a `$schema` or a chosen schema says so.
- A schema chosen from the list must be bundled or downloaded; a not downloaded one is reached by its banner.

## Not included
User globs that map files to schemas, other Kubernetes versions and CRDs, schema-aware Sort Keys, go to the
definition of a key in its schema, "Open Schema at this key", JSON5, schema for JSON Lines, expanding merge keys and
aliases for validation, and refreshing schemas automatically. They are on
[the ideas page](../ideas/json-yaml-editing.md).
