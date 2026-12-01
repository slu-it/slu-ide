# One parse for the JSON and YAML previews and the `json-yaml` library

Not decided. [ADR 0203](../adr/0203-editor-modules-per-file-type.md) listed it as out of scope and as a follow-up
("Outcome"); [json-yaml-editing.md](json-yaml-editing.md) names the YAML half under "The YAML preview on `json-yaml`".

## What exists
Two parsers of the same files sit side by side:
- `json-yaml` (the foundation library) parses with its own scanner and SnakeYAML's events into its trees (`JsonValue`,
  `JsonTreeBuilder`, `YamlTreeBuilder`, `NodeTable`) for the checks, key paths, format, sort and anchors.
- `json-yaml-editor`'s previews (`json/JsonTree.kt`, `yaml/YamlTree.kt`, `YamlResolve.kt`, `YamlLayout.kt`) parse again
  with Jackson's streaming parser and SnakeYAML for the rendered tree, the Resolved view and the preview's errors.
  The module depends on both libraries (`jackson.databind`, `snakeyaml`) only for this.

So a file is parsed twice with different tolerances (comments and trailing commas, YAML 1.1 readings, duplicate keys),
the error wording exists twice (`YamlProblem` copies `YamlTree.describe`), and the preview can show a tree for text
that the checks flag, or the other way round.

## The idea
Build the previews' trees from `json-yaml`'s (they carry offsets already, which the preview's scroll sync and Copy
Path need) and drop Jackson and SnakeYAML from `json-yaml-editor`. The Resolved view (anchors, aliases, merge keys)
needs `json-yaml`'s anchor walk to expose the resolved values.

## Open
- Whether `json-yaml`'s trees keep scalar values faithfully enough for the rendering (numbers, long strings, binary,
  timestamps) or the preview needs a value layer on top.
- The size caps and the 100 000-node limit of the preview against the library's own limits.
- The tests: the preview's parse tests would move or shrink to the library's.
