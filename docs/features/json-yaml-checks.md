# Live checks in JSON and YAML editors

**Modules:** `json-yaml` (`JsonChecks`, `YamlChecks`, `jsonDialectOf`, `isYamlFile`) and `editor-intelligence` (the
display, [code-intelligence.md](code-intelligence.md)); `json-yaml-editor`
(`dev.sluide.editors.jsonyaml.sources.JsonYamlDiagnostics`) maps the findings and its `JsonYamlContribution`
registers the two sources; decision in
[ADR 0196](../adr/0196-in-process-diagnostics-sources.md)

A mistake in a JSON or YAML file shows as you type, and so does text that parses but is probably not what you meant
(a repeated key, `no` read as false, `22:22` read as 1342). The previews still show their own error after a save
([json-preview.md](json-preview.md), [yaml-preview.md](yaml-preview.md)).

## Where it applies
Every editor of such a file, wherever it opens: the source of the JSON and YAML previews, the Compose view's and the
GitHub Actions workflow view's source, the HTTP client's environment file editors.
- **JSON:** `.json`, `.jsonc`, `.geojson`, `.tfstate`, `.babelrc`, `.jshintrc`, `Pipfile.lock`, `.tf.json` and
  `.tfvars.json`, and JSON Lines (`.jsonl`, `.ndjson`), where each non-blank line is checked as a strict JSON value of
  its own. Not JSON5.
- **YAML:** `.yml` and `.yaml`.
- **Known JSONC files** get no `comment` or `trailing-comma` warnings: `.jsonc`, `tsconfig*.json`, `jsconfig*.json`,
  `.vscode/*.json`, `devcontainer.json`, `.devcontainer.json`, `.babelrc`, `.jshintrc`, `.eslintrc.json`. A rename
  within the editor (say `a.json` to `a.jsonc`) checks again with the new name.

## When it runs
In the background, against a copy of the text: once when the editor opens, then `max(300 ms, 200 ms per MiB)` after
the last change. There is no size limit; a big file is checked later, not skipped. A change during a check cancels it,
and a result for older text is dropped. While a check is pending, the shown underlines follow your edits. At most 1000
findings per file.

## The parse error
The first syntax error is an error at its exact place, worded as in the preview without the "Line N, column M:"
prefix (for example "The object opened on line 3 is not closed"). It cannot be silenced. Findings in the text before
the error stay; after it nothing is checked (several parse errors at once are not shown), except in JSON Lines,
where every line is parsed on its own and gets its own error.

## Findings
| Code | Format | Severity | When | Message | Fix |
|---|---|---|---|---|---|
| `duplicate-key` | JSON | warning | a key repeated in the same object; every occurrence after the first is marked | `Duplicate key "name": most readers keep only the last value.` | none |
| `duplicate-key` | YAML | error | the same scalar key twice in one mapping (quoted and string keys by value, plain null, boolean, integer and float keys by kind and text as written, so `1` and `"1"` differ and `true` and `True` or `1` and `0x1` are not reported; `<<`, alias and complex keys are skipped; a tagged key: `!!str` and `!` by its value, other tags by tag and value) | `Duplicate key "name": YAML does not allow it, and kubectl and go-yaml refuse the file.` | none |
| `big-integer` | JSON | warning | an integer (no fraction, no exponent) whose double value is not exactly the written integer | `12345678901234567890 is beyond 2^53: JavaScript reads it as 12345678901234567000.` | none |
| `comment` | JSON, not JSONC | warning | `//` or `/* */` in a JSON file that is not a known JSONC file (also `.geojson`, `.tfstate`, `Pipfile.lock`, `.jsonl`, `.ndjson`) | `Comments are not allowed in JSON. Rename the file to .jsonc if the tool that reads it accepts them.` | none |
| `trailing-comma` | JSON, not JSONC | warning | a comma before `}` or `]` | `Trailing commas are not allowed in JSON.` | Remove trailing comma |
| `yaml11-boolean` | YAML | warning | a plain (unquoted) value, never a key, that is yes/no/on/off in lowercase, Capitalized or UPPERCASE (not `y`/`n`, not `yEs`) | `no is the boolean false in YAML 1.1 (PyYAML, SnakeYAML, Spring Boot) but the string "no" in YAML 1.2.` | Quote value |
| `yaml11-octal` | YAML | warning | plain value `[-+]?0[0-7]+` (not where both versions read the same: `00` to `07`, `-07`) or `0o[0-7]+` | `0755 is the octal number 493 in YAML 1.1 but 755 in YAML 1.2.` / `0o755 is 493 in YAML 1.2 but the string "0o755" in YAML 1.1.` | Quote value |
| `yaml11-base60` | YAML | warning | plain value `[-+]?[1-9][0-9_]*(:[0-5]?[0-9])+` (an integer) or `[-+]?[0-9][0-9_]*(:[0-5]?[0-9])+\.[0-9_]*` (a float: it may start with 0 and needs the `.`; `08:30` is a string in 1.1) | `22:22 is the number 1342 in YAML 1.1 (base 60) but the string "22:22" in YAML 1.2.` | Quote value |
| `version-float` | YAML | warning | plain value with two or more fraction digits ending in 0 (`3.10`, not `2.0`) | `3.10 is the number 3.1. Quote it if it is a version.` | Quote value |
| `undefined-alias` | YAML | error | `*x` with no `&x` earlier in the same document | `No anchor &x before this alias in the document.` | none |
| `unused-anchor` | YAML | warning | `&x` that no alias of its binding group uses; a `<<: *x` and an alias key count as uses; on `&x` | `Anchor &x is never used.` | none |
| `redefined-anchor` | YAML | warning | `&x` defined again in the same document, at the second and each later definition; on `&x` | `&x is defined again; aliases below use this one.` | none |

- The `yaml11-*` warnings apply only to plain scalars in value position, including sequence items. A document that
  starts with a `%YAML 1.2` directive has none of them; `version-float` stays, as it is about the number read in
  every version.
- The traps skip tagged values and values over 100 characters.
- Documents of a multi-document file are checked each on its own (anchors do not carry over).
- The two anchor warnings come from `YamlAnchors`' index (an alias binds to the nearest earlier anchor of its name in
  its document). They are left out while the text has a syntax error, and they only use the room the 1000-finding cap
  leaves: other findings are never pushed out. A redefined anchor that nothing uses gets both warnings. Go to
  Definition, usages and Rename of anchors: [yaml-anchors.md](yaml-anchors.md).

## Display and quick fixes
- **Display:** the diagnostics look of [code-intelligence.md](code-intelligence.md): a red wavy underline for errors,
  amber for warnings, an icon in the gutter with the messages as tooltip, and a hover section on mouse rest or F1 whose
  dim source line reads `JSON · duplicate-key` or `YAML · yaml11-boolean`.
- **Quick fixes:** **Alt+Enter** (or Show Quick Fixes in the context menu) at a finding lists its fixes, **Quote
  value** (wraps the plain value in double quotes) and **Remove trailing comma**; Enter applies one as one undo step.
  A fix is offered only while the text is unchanged since the check; otherwise a message at the caret says "The text
  changed. Ask for the quick fixes again."; before the first check of a newly opened file it says "The file is still
  being checked. Try again in a moment."
- **Schema warnings:** when a JSON Schema applies to the file, its findings follow the checks above as warnings with
  the code `schema: <name>` (hover: `YAML · schema: GitHub Workflow`), only while the text has no syntax error and is
  at most 5 MiB; a missing required key offers the fix **Add required keys**. JSON Lines files get none. Which schema
  applies, the status item, choosing and downloading: [json-yaml-schemas.md](json-yaml-schemas.md).
- **Next / Previous Problem:** F2 and Shift+F2 move between the problems of the file
  ([code-intelligence.md](code-intelligence.md#diagnostics-quick-fixes-and-semantic-highlighting));
  without any, the message reads "No problems shown in this file".

## What is not there
Silencing a warning (a setting or an inline comment), checks for JSON5, and several parse errors at once. They are on
[the ideas page](../ideas/json-yaml-editing.md).
