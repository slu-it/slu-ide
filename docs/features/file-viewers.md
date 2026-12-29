# File Viewers

**Modules:** `modules/editors/editor-core` (package `dev.sluide.editors.core` and its sub-packages `code`, `diff`, `zoom`,
`library`, `settings`, `highlight`: the extension point, the code views and diffs, the highlighting base and the lexer-based
languages) and `modules/editors/simple-editors` (package `dev.sluide.editors.simple`: the language viewers in `.languages`,
`.env` in `.env`, the ignore files in `.ignore`, with `IgnoreRuleEffects` in the root package; it depends on
editor-core with `api`), [ADR 0055](../adr/0055-sub-packages-within-modules.md),
[ADR 0203](../adr/0203-editor-modules-per-file-type.md). Class names below are those of editor-core unless they are
language viewers, `.env` or ignore files (those are simple-editors'). The Bicep viewers, graph and highlighter are in `bicep-editor`
(`modules/editors/bicep-editor`, package `dev.sluide.editors.bicep`).

The JSON, JSON5, JSON Lines and YAML viewers (with the JSON and YAML previews) are in `json-yaml-editor`
(`modules/editors/json-yaml-editor`, package `dev.sluide.editors.jsonyaml`); their rows below stay as the list of
languages. The XML, PEM, CSV and cookie-jar viewers are in `xml-editor`, `pem-editor` and `table-editor`
(`modules/editors/`, packages `dev.sluide.editors.xml`, `.pem`, `.table`). The HTML preview is in `html-editor`
(`modules/editors/html-editor`, package `dev.sluide.editors.html`), the SVG preview and the image viewer in
`image-editor` (`modules/editors/image-editor`, package `dev.sluide.editors.image`). The other WebView previews
(Markdown and notebooks) are not in this module: Markdown and MDX are in `markdown-editor`
(`modules/editors/markdown-editor`, package `dev.sluide.editors.markdown`), notebooks in `notebook-editor`; they sit
on the
preview base `editor-preview` ([previews.md](previews.md), [ADR 0069](../adr/0069-previews-module.md)) and use only
the root package of editor-core as API, listed at the end. editor-core keeps the code views, the lexer-based
highlighters and diffs; simple-editors the language viewers, .env and the ignore files.

- `FileViewer` is the extension point: `canOpen(file)` decides cheaply whether the viewer can show a file, and
  `open(file)` creates a `FileView` for it. `openSourceOnly(file)` creates the view for an open the user did not ask for (an
  agent's over Thoreau MCP, ADR 0220), which loads nothing remote until the user acts in it: by default `open(file)`;
  previews start in Source and render nothing (`PreviewFileViewer`); `null` means the file opens as plain text
  (`FileViewers.openSourceOnly`), as compose files do. A viewer whose view reaches the network or runs a tool on open
  without the project trust check must override it; the trust-gated ones (Gradle, Cargo, language servers) do not, a
  known limit of ADR 0220. A `FileView` has the JavaFX `node` and `reload()`, which re-reads the file
  and keeps the scroll position and caret; the editor calls it when the file changes on disk. It never throws away
  unsaved changes. Views in which the file can be edited are `EditableFileView`s with `dirty` and `save()`
  ([text-editing.md](text-editing.md)): code views, plain text and the previews' source. Images and diffs are read-only.
  `EditableFileView.showChanges(diff)` marks the lines changed against an original in the gutter of the code view
  (`Gutter`; code views implement the public column hook `GutterColumns`, e.g. for run icons; a column has a fixed width, so rows without a node stay
  aligned;
  [git-diff.md](git-diff.md)). `focusText()` gives the focus to the content at once (a code view's text, a
  preview's source unless the preview shows alone), e.g. back from a diff; `focus()` is what the editor calls when the
  view's tab is shown: the main content by [ADR 0050](../adr/0050-focus-when-a-file-tab-is-shown.md) (the preview
  while it shows alone or a diagram zooms in Split), at once or as soon as it is in a scene (`FocusWhenShown`). Code
  views, previews and images never take it after `dispose()`; the default `focus()` cannot drop a pending request.
  `dispose()` is called once when the view is no longer shown (its tab closed, or a diff view shown over the editor
  was hidden again); previews and the image view stop their `WebView` page there, other views do nothing.
  `moved(to)` lets a view follow its file to a new path (a rename in the explorer): code views and previews read and
  save it there from now on, keeping text, unsaved changes, caret and undo history, take the indentation again for
  the new path, and previews render it again from there; other views return `false` by default, and the editor opens the file anew.
  `closeWarning` (default `null`) says why closing the view's tab from the UI should be confirmed first, e.g. while
  a view runs a build; the editor asks with it when the tab closes and, with the other warnings, when the window
  closes.
  `activity` (`ViewActivity`: `NONE` by default, `RUNNING`, `FAILED`; changes on the FX thread) is shown as a marker on
  the view's tab; the view itself sets it back, e.g. from `FAILED` to `NONE` when its tab is shown again
  ([editor-tabs.md](editor-tabs.md)).
- `FileViewers` asks every specific `FileViewer` bean whether it can open a file. Of those that agree it takes the one
  whose name match is strongest (`NameMatch`): the file's path (a `PathFileViewer`, e.g. YAML files in
  `.github/workflows`, which takes part only at its paths), an exact file name (or a `NamedFileViewer`'s name pattern,
  e.g. compose files), then the extension, then a code viewer's name pattern (or a `NamedFileViewer`'s weak name
  pattern, e.g. `Dockerfile.<x>`); viewers
  other than `CodeFileViewer`s (previews, images, `.http`) count as extension matches, and Spring's bean order only
  decides between equals. So `Dockerfile.md` is Markdown, `Caddyfile.json` and `.env.json` are JSON,
  `Dockerfile.dev` is a Dockerfile and `Dockerfile.dockerignore` an ignore file, whatever the order of the viewers.
  `DefaultTextFileViewer` is always asked last ([ADR 0004](../adr/0004-file-viewer-selection.md),
  [ADR 0029](../adr/0029-file-name-and-shebang-matching.md), [ADR 0074](../adr/0074-path-matched-file-viewers.md)). Returns `null` if no viewer agrees. Before the
  fallback, a text file without an extension that no viewer opens by name goes to the first viewer opening the
  interpreter of its shebang (`ShebangViewer`, implemented by every `CodeFileViewer` and by viewers of other modules
  such as the shell scripts' ([shell-scripts.md](shell-scripts.md))), see below.
- `DefaultTextFileViewer` shows any text file as plain text in an editable `CodeView` without highlighting. A file is text if its
  first 8 KiB contain no NUL byte and are valid UTF-8 or, if not, contain no control bytes other than tab, line
  breaks, form feed and escape, as Windows-1252 text ([ADR 0098](../adr/0098-windows-1252-fallback.md);
  `isTextFile`); empty files are text, files over 10 MiB are not.
- Code viewers extend `CodeFileViewer(extensions, highlighter, comment, names, namePatterns, interpreters)` and show
  text files with syntax highlighting and line numbers in an editable `CodeView`. Which files they open is decided by
  `FileMatch`, all case-insensitive: a file extension, an exact file name (`names`, e.g. `dockerfile`, `.bashrc`), or a
  `Regex` matching the whole name (`namePatterns`, e.g. `caddyfile\..+`); `canOpen` looks at nothing else. Of several
  viewers matching a name, `FileViewers` prefers path, then exact name, extension and pattern (above). A file without
  an extension that no viewer opens this way is also opened by the first viewer whose `interpreters` include the one
  its shebang names: `#!/bin/bash`, `#! /bin/sh`, `#!/usr/bin/env node`, `#!/usr/bin/env -S python3 -u`
  (options of `env`, including the argument of `-u`/`--unset`, `-C`/`--chdir` and `-P`, and `NAME=value` are skipped).
  So a name always beats a shebang: a file listed in one viewer's `names` opens there even if its shebang names
  another viewer's interpreter. The interpreter matches with and without its version, so `python3.12` counts as
  `python3.12`, `python3` and `python`, and `python2` as `python`. The launcher `uv run`, with any options
  (`#!/usr/bin/env -S uv run --script` for PEP 723 scripts), counts as `python`; no other launcher is recognised.
  A file with an extension is never matched by its shebang, and a name with a leading dot like `.bashrc` counts as
  having one, so dotfiles go into `names`. `FileViewers` reads the file's 8 KiB text sample once for all viewers and
  takes the shebang from its first line. A code view renders a RichTextFX `CodeArea`, colours the tokens from a `SyntaxHighlighter`
  (`RSyntaxHighlighter` = RSyntaxTextArea lexers, [ADR 0005](../adr/0005-syntax-highlighting.md)) and is styled by
  `syntax.css`; its banners (file changed or deleted on disk, generated file) and find bar by `code-view.css`. Small
  formats without a lexer (ignore files, `.git-blame-ignore-revs`, SSH config, Caddyfiles, Mermaid, PlantUML, cookie jars, PEM)
  are line rules on the plain lexer, which itself is never run (it styles nothing and takes quadratic time on long
  lines full of backslashes). Larger languages without a lexer (Bicep in `bicep-editor`; TOML in `editor-core` as `CoreHighlighters.toml`, since
  the Cargo view highlights `Cargo.toml` too; KQL, HCL and GraphQL in `kql-editor`, `hcl-editor` and `graphql-editor`;
  AsciiDoc in `asciidoc-editor`) have their own tokenizers (`BicepHighlighter`,
  `TomlHighlighter`, `KqlHighlighter`, `HclHighlighter`, `GraphQlHighlighter`, `AsciidocHighlighter`;
  [ADR 0031](../adr/0031-own-tokenizers.md)): one linear pass over the whole text, never flagging errors. Line
  rules and lexer spans are combined in near-linear time, and lines with many tokens (minified files) or raw strings
  are lexed in near-linear time ([ADR 0099](../adr/0099-linear-lexing-of-long-lines.md)), so
  large files and long lines stay fast (`HighlightingPerformanceTest`, and the `<Name>PerformanceTest` of a type module, both with `assertFast` from editor-core's test fixtures). A very long line is coloured only for its first
  2000 tokens: every line keeps at most 2000 style spans, after all layers (find matches, masks, error marks,
  overlays), and the rest of the line is plain except for the masks of secrets, since RichTextFX lays out the spans
  of a line in quadratic time ([ADR 0199](../adr/0199-long-lines.md), `code/LongLines.kt`). Edited text is highlighted again in
  the background once typing pauses ([ADR 0020](../adr/0020-editing-and-saving-files.md)). Token classes: `keyword`, `type`, `builtin`, `string`, `number`, `comment`, `annotation`, `property`, `tag`, `attribute`, `operator`.
  The viewer's `comment` parameter (a `CommentSyntax`) says how Shortcut+/ comments out lines; preview viewers take
  one for their source too ([text-editing.md](text-editing.md)).
- Highlighted languages, with the corrections for outdated lexers (configured by family in `highlight`:
  `WebLanguages`, `ScriptLanguages`, `ConfigLanguages`, `CoreMarkupLanguages` in `editor-core`; Markdown and MDX are
  `MarkdownLanguages` in `markdown-editor`; `RSyntaxHighlighter`'s companion
  delegates to them):

  | Viewer | Files | Corrections to the lexer |
  |--------|------------|--------------------------|
  | `PythonFileViewer` (module `python-editor`) | `.py`, `.pyw`, `.pyi`; shebang `python`, `python3` | `async`/`await`/`nonlocal` keywords, `print`/`exec` builtins, string prefixes like `f` belong to the string |
  | `RubyFileViewer` | `.rb`, `.rake`, `.gemspec`, `.ru`; `Gemfile`, `Rakefile`, `Vagrantfile`, `Podfile`, `Brewfile`, `Fastfile`, `Guardfile`; shebang `ruby` | symbols (`:name`) and variables (`@x`, `@@x`, `$x`) as `annotation`, hash keys and keyword arguments (`name:`) as `property`, `%i[…]` as string (`%w[…]` and the others come from the lexer). Known gaps: heredocs are lexed as code (a `#{…}` in one looks like a comment), `/regex/` literals are operators, `#{…}` is not set apart inside a string |
  | `PhpFileViewer` | `.php`, `.phtml`; shebang `php` | HTML around `<?php … ?>` and `<?= … ?>` from the lexer; `$var` as `annotation`; attributes `#[Route('/')]` as `annotation` instead of a `#` comment (a lexer mask hides it from the lexer; inside comments and strings it stays as it is), and code after it on the same line is lexed as code; the name after `->`, `?->` and `::` (`$table->string()`, `$r->match()`) as `property`, not a keyword or type; PHP 8 `enum`, `readonly`, `match`, `fn`, `trait`, `yield` keywords and type names (`string`, `int`, `mixed`, `never`) as types. Known gaps: attributes over several lines show as comments, the member rule also styles `p::before` in embedded CSS and `a->b` in HTML text, heredocs are lexed as code |
  | `PerlFileViewer` | `.pl`, `.pm`; shebang `perl` | `$x`, `@list`, `%hash` as `annotation`, `my`/`our`/`use`/`package` as keywords, `q()`/`qq{}`/`qw[]`/`qr<>`/`qx()` as strings, format specifiers in strings (`%d`, `%-5s`, `%.2f`) as strings instead of hashes, shebang as comment, POD as comment. Known gaps: text after `__END__` is lexed as code, `\@list` references and `s///` are not styled, an `@` inside a string counts as a variable, a hash named like a specifier (`%s`, `%d`) is a string |
  | `LuaFileViewer` | `.lua`; shebang `lua` | `goto` keyword, attributes `<const>`/`<close>` as `annotation`, labels `::name::` as `type`, shebang as comment; long strings and comments over several lines come from the lexer |
  | `ClojureFileViewer` | `.clj`, `.cljs`, `.cljc`, `.edn` | keywords `:kw`, `::kw` as `annotation`, `nil` and `defn-`, `defprotocol`, `try` and the like as keywords, `println` and friends as builtins. Known gaps: `#_` forms, `@deref`, `'quote` and syntax-quote characters are not styled |
  | `LispFileViewer` | `.lisp`, `.lsp`, `.el`, `.scm`, `.ss`, `.rkt` (not `.cl`: OpenCL kernels use it) | one lexer for Common Lisp, Emacs Lisp, Scheme and Racket; `define`, `setq`, `begin` and the like as keywords, `:key` as `annotation`, `#t`, `#f` and `#lang` as keywords. Known gaps: the keyword and builtin lists are the union of the dialects, so a word only one has (`list` as builtin in Scheme, `match` in Common Lisp) is styled in all; the lexer splits `set!` and `let*` |
  | `TclFileViewer` | `.tcl`; shebang `tclsh`, `wish` | `$var`, `${var}`, `$arr(key)`, `$::ns::var` as `annotation`, also in double-quoted strings (`stringStyles`, which keeps the rest of the string); `namespace`, `variable`, `try`, `eq`, `ne` keywords. Known gap: `[command]` substitution inside a string is not styled |
  | `BatchFileViewer` | `.bat`, `.cmd` (so `gradlew.bat` too) | `::` and `REM` in any case as comments; `%VAR%`, `%~dp0`, `%1`, `%%i`, `!VAR!` as `annotation`, `%%~nxf` included, also in quotes (`stringStyles`), where nothing else is styled; labels `:name` and the target of `goto`/`call` as `type`; `setlocal`, `else`, `defined` and the like as keywords and `title`, `findstr`, `timeout`, `robocopy` and the like as builtins in any case. Known gap: the arguments of `echo` are styled like code (`echo not found`) |
  | `KotlinFileViewer` | `.kt`, `.kts` (not `build.gradle.kts`, see [gradle.md](gradle.md)) | `package` keyword; multi-line raw strings (`"""…"""`). Known gap: ranges like `1..2` show as two numbers |
  | `GroovyFileViewer` | `.groovy`, `.gradle` (Gradle's Groovy DSL; not `build.gradle`, see [gradle.md](gradle.md)), `Jenkinsfile`, `Jenkinsfile.*` | `trait`/`var`/`record` keywords. Known gaps: dollar-slashy strings (`$/…/$`) are not recognised; `${…}` in a GString stays unstyled code |
  | `JavaFileViewer` (module `java-editor`, see [java.md](java.md)) | `.java` | none needed (text blocks, records, sealed types work) |
  | `CFileViewer` | `.c` (`.h` headers open as C++, whose lexer reads C as well and also knows `class`, `namespace` and `template`) | C11/C23 keywords (`true`, `false`, `nullptr`, `constexpr`, `static_assert`, `alignas`, `typeof`, `_Generic`, `_Atomic`…) and types (`bool`, `uint8_t`…); the `'` of digit separators (`1'000`) is hidden from the lexer, which took it for a character literal |
  | `CppFileViewer` | `.cpp`, `.cc`, `.cxx`, `.c++`, `.h`, `.hpp`, `.hh`, `.hxx`, `.ino` | keywords since C++11/20 (`constexpr`, `consteval`, `constinit`, `nullptr`, `concept`, `requires`, `co_await`/`co_yield`/`co_return`, `override`, `final`, `noexcept`, `decltype`); `std::` containers, strings and smart pointers are types; digit separators as in C. Known gap: raw strings (`R"x(…)x"`) are lexed as ordinary strings |
  | `CSharpFileViewer` | `.cs`, `.csx`, `.cake` | contextual keywords (`required`, `var`, `async`, `await`, `nameof`, `when`, `with`, `global`, `scoped`, `not`/`and`/`or`; `file` and `record` only before a type declaration; `get`, `set` and `init` only when `;`, `{` or `=>` follows and no `=`, `,` or `(` comes before); raw strings (`"""…"""`); the `$`/`@` of interpolated and verbatim strings belong to the string; attributes on their own line (`[Serializable]`, `[Obsolete("x")]`) are `annotation`. Known gaps: `{…}` in interpolated strings stays string; `get`/`set`/`init` as a name after other operators (`return init;`) is styled |
  | `GoFileViewer` | `.go` | `any`/`comparable`/`error` types, `iota`; raw strings in backticks over several lines (the lexer reports the backtick as an error token, which `rawStringDelimiter` takes as the string start; Unicode identifiers like `π` stay plain) |
  | `GoModFileViewer` | `go.mod`, `go.work` | no lexer: line rules style the directives (`module`, `go`, `require`, `replace`, `exclude`, `retract`, `toolchain`, `use`, `godebug`) at a line start as `keyword`, versions (`v1.2.3`, `1.22`, `go1.22.1`) as `number`, `=>` as `operator` and `//` comments. Comments are `//` only (no block) |
  | `RustFileViewer` (module `rust-editor`) | `.rs` | lifetimes and labels (`'a`, `'static`) are hidden from the lexer, which took `'a …'` for a character literal, and are `type`; `async`/`await`/`try` keywords, `Self`/`String`/`Vec`/`Option`/`Result`/`Box` types; attributes (`#[derive(Debug)]`, `#![allow(…)]`) are `annotation`; macro calls (`println!`, `vec!`) `builtin`, `macro_rules!` keyword. Known gaps: raw strings (`r#"…"#`) over several lines; only the start and the closing `]` of an attribute with a string in it are `annotation` |
  | `DFileViewer` | `.d` | none needed. Known gap: gcc's `*.d` dependency files open as D |
  | `ScalaFileViewer` | `.scala`, `.sc`; shebang `scala`, `scala-cli` | Scala 3 keywords (`given`, `using`, `enum`, `extension`, `then`, `export`, `opaque`, `derives`, `transparent`, `inline`), common types; `s`/`f`/`raw` of interpolated strings belong to the string; `"""` strings over several lines. Known gaps: `$x`/`${…}` stays string; `using`, `then` and `inline` are styled wherever they appear |
  | `DartFileViewer` | `.dart` | Dart 3 keywords (`sealed`, `mixin`, `late`, `required`, `when`, `await`, `async`, `enum`, `extension`, `as`, `with`…; `base` only before `class` or `mixin`), `Future`/`Stream`/`dynamic` types; the `r` of `r'…'` belongs to the string |
  | `VisualBasicFileViewer` | `.vb`, `.vbs` | `Async`/`Await`/`Iterator`/`Yield` in any case; `REM` comments at the start of a statement, also with a `'` or `"` in them (hidden from the lexer by a mask). Known gap: `:REM` inside a string blanks the rest of that line for the lexer |
  | `PascalFileViewer` | `.pas`, `.dpr`, `.lpr` (not `.pp`: Puppet manifests use it) | the lexer knows lower case keywords only, so keywords and types are given in lower case, upper case and capitalized (`Begin`, `INTEGER`); `$1F` hexadecimal numbers, but not the `$A` of a directive like `{$A+}`. Other mixed spellings (`BeGiN`) stay plain |
  | `FortranFileViewer` | `.f`, `.for`, `.f77`, `.f90`, `.f95`, `.f03`, `.f08` | `intent`/`pointer`/`type`… keywords in any case (`in`/`out`/`inout` only inside `intent(…)`, `block` only as a statement, also named (`blk: block`, `end block blk`), `target` only as `, target ::`), numbers (`1.5d0`, `2.0_dp`), `.and.`/`.not.` operators. Known gaps: fixed-form comments (`C` or `*` in the first column); `target` in `f(a, target, b)` is styled |
  | `AssemblerFileViewer` | `.asm`, `.s`, `.S` | x86 (NASM, MASM, GAS Intel syntax): registers `builtin`, labels `type`, hexadecimal numbers (`0x1F`, `1Fh`, `$1F`). Known gap: the `#` comments of AT&T syntax |
  | `VhdlFileViewer` | `.vhd`, `.vhdl` | `unsigned`/`signed`/`string`/`time` types, `falling_edge`, in any case |
  | `JavaScriptFileViewer` (module `typescript-editor`) | `.js`, `.mjs`, `.cjs`; shebang `node`, `deno`, `bun` | `from`/`undefined` keywords; `${…}` in template literals stays unstyled code |
  | `TypeScriptFileViewer` (module `typescript-editor`) | `.ts`, `.mts`, `.cts` | keywords such as `type`, `readonly`, `as`, `keyof`, `satisfies`; types `unknown`, `never`, `object`, `symbol`, `bigint`; decorators |
  | `JsxFileViewer` (module `typescript-editor`) | `.jsx` | as JavaScript; line rules add JSX tags (`tag`: `<Name` and its `>`/`/>` when the tag is complete on its line or its attributes continue on the next lines, `</Name>`, fragments, a `>`/`/>` alone on a line) and attributes with a value (`attribute`). Code like `a <b && c > d` or `b="x"` stays code, and strings are never restyled. Known gaps: text between tags is lexed as code (e.g. `for` shows as a keyword); boolean attributes are unstyled |
  | `TsxFileViewer` (module `typescript-editor`) | `.tsx` | as TypeScript plus JSX like `JsxFileViewer`; generics (`useState<T>(`, `<T>(x: T) => T`, `<T,>`) are no tags. Known gap (also in `.ts`): after `= <` the lexer reads E4X markup to the end of the line, so the rest of a generic arrow function's line is unstyled |
  | `JsonFileViewer` (source side of the preview, [json-preview.md](json-preview.md)) | `.json`, `.jsonc`, `.geojson`, `.tfstate`, `.babelrc`, `.jshintrc` (dotfile names count as extensions); `Pipfile.lock` | keys as `property`; `//` comments allowed (`/* */` are not recognised by the highlighting; the preview accepts both) |
  | `XmlFileViewer` (source side of the preview, [xml-preview.md](xml-preview.md)) | `.xml`, `.xsd`, `.xsl`, `.xslt`, `.fxml`, `.iml` (IntelliJ modules), `.plist`, `.csproj`, `.fsproj`, `.vbproj`, `.props`, `.targets`, `.xaml`, `.resx`, `.nuspec`, `.wsdl`; `.config` only when the text starts with `<` (after a BOM and blanks; commit diffs go by name only, so `.config` files show there as plain text) | none needed; DTDs/processing instructions styled as `annotation`, entities as `number`, CDATA as `string` |
  | `YamlFileViewer` (source side of the preview, [yaml-preview.md](yaml-preview.md)) | `.yaml`, `.yml` | the lexer only knows comments and quoted strings; line rules add keys (`property`), numbers, `true`/`false`/`null`/`~`, anchors/aliases/tags (`annotation`) and `---`/`...`. Known gap: block scalar content (after `\|`/`>`) is not shown as string |
  | `HtmlFileViewer` (source side of the preview, [previews.md](previews.md)) | `.html`, `.htm`, `.xhtml` | none needed; `<!DOCTYPE>` as `annotation`, entities as `number`, embedded `<script>` and `<style>` highlighted as JavaScript and CSS |
  | `ProtobufFileViewer` | `.proto` | strings are masked from the lexer, which runs a string to the last `"` of a line, and styled by a rule (so `reserved "A", "B";` and a trailing `// "c"` comment are right); `edition = …` (only before `=`), `map<…>` (`type`), `stream` in an rpc's parentheses, `extensions` and `group` as contextual keywords, so fields named like them stay plain; scalar types `type`, field numbers `number`. Known gaps (the lexer's): a field named like a keyword (`string service = 1;`, `string to = 2;`) shows the keyword; a lone `"` in a block comment, followed on the same line by `*/` and a string, keeps the comment open until the next `*/`; `'x']; // 'y'` is merged by the lexer (single quotes are not masked)
  | `LatexFileViewer` | `.tex`, `.sty`, `.ltx`; `.cls` only when the text looks like LaTeX (starts with `%` or `\`, or has `\ProvidesClass`/`\NeedsTeXFormat`; Apex and VBA use `.cls` too, and commit diffs by name show it plain) | commands `keyword` (also `\@ifundefined`), the name in `\begin{…}`/`\end{…}` `type`, `%` comments but not `\%`, math (`$…$`, `$$…$$`, `\(…\)`, `\[…\]`; an unclosed `\(` or `\[` runs to the line end, `\\[2pt]` is no math) `string`, `\verb\|…\|` `string` (a mask hides its `%` from the lexer, and a `$` in it starts no math). Known gaps: math over several lines; a `%` in a `verbatim` environment starts a comment |
  | `HandlebarsFileViewer` | `.hbs`, `.handlebars`, `.mustache` | HTML plus line rules: `{{#if}}`, `{{/if}}`, `{{^}}` `keyword` (`else` comes from the lexer), `{{> partial}}` (`keyword` and `type`), `{{`/`}}`/`{{{`/`~` `operator`, `@index` `annotation`, `this` `keyword`, angle-bracket components (`<Ui::Card`) `tag`; `{{! }}` and `{{!-- --}}` comments from the lexer. Known gaps: a mustache over several lines; custom helper names stay plain |
  | `JspFileViewer` | `.jsp`, `.jspf`, `.tag` | Java in `<% %>`, `<%= %>`, `<%! %>` from the lexer, `<%-- --%>` comments; `<%@ page` directives `annotation`, `<c:forEach>`/`<jsp:include>` taglib tags `tag`, `${…}`/`#{…}` `annotation` (an unclosed one runs to the line end; not inside attribute values). Known gap: EL over several lines |
  | `DtdFileViewer` | `.dtd`, `.ent` | the lexer's tag styles are replaced by line rules styled like an inline DTD in XML: quoted values `string`, `<!ELEMENT`, `<!ATTLIST`, `<!ENTITY`, `<!NOTATION`, `<![INCLUDE[` and `<?xml?>` `annotation`; `#PCDATA`, `#REQUIRED`, `#IMPLIED`, `#FIXED`, `EMPTY`/`ANY` (after an element name), `SYSTEM`/`PUBLIC` `keyword`; attribute types (`CDATA`, `ID`, …, before a default) `type`; `%pe;` and `&#169;` references outside quotes `number`. Known gaps: a quoted value over several lines, attribute type at a line end, `EMPTY` on a line after the element name |
  | `HtaccessFileViewer` | `.htaccess` (also `foo.htaccess`) | the first word of a line `builtin` (also directives the lexer does not know, like `php_value`), `<IfModule>` sections `tag` with plain arguments, `%{HTTP_HOST}`, `%1`, `$1` `annotation`, quoted values `string`; regex arguments and flags plain. Known gaps: a continuation line shows its first word as a directive; variables in quotes stay `string` |
  | `SingleFileComponentFileViewer` | `.vue`, `.svelte` | as HTML; tag names the lexer does not know (`<template>`, components like `<MyCard>`) are made `tag` by the same whole-tag rules as JSX. Known gaps: `<script lang="ts">` is lexed as JavaScript; template expressions (`{{ … }}`, `{…}`, `{#if}`) are plain text |
  | `MdxFileViewer` | `.mdx` | headings and bold as `keyword`, emphasis as `type`, inline code as `string`, links and images as `attribute`, inline HTML as markup with component names as `tag`, `import`/`export` lines as `keyword`; fenced code with a known language highlighted as that language (`FencedCodeHighlighter`), other fences `string`; front matter at the start highlighted as YAML or TOML, its marker lines as `annotation` |
  | `CssFileViewer` | `.css` | uses the LESS lexer (handles nesting and units better); at-rules (`@media`, `@supports`, `@layer`, …) as `keyword`; custom properties (`--gap`) and `#id`s as `annotation`. Selectors are `type`, properties and pseudo-classes `keyword`. Known gap: some nested selectors show as `keyword` |
  | `ScssFileViewer` | `.scss` | as CSS; `@mixin`/`@include`/`@use` (lexed as LESS variables) as `keyword`; `$variables`, also inside `#{…}`, as `annotation` |
  | `LessFileViewer` | `.less` | as CSS; `@variables` as `annotation`, known CSS at-rules stay `keyword` |
  | `SassFileViewer` | `.sass` | indented syntax; without braces the lexer styles every word as `type`, so that is dropped and line rules add properties (`keyword`), `=mixin`/`+mixin`, `$variables` and selector lines (`type`). Known gaps: a property without a space after the colon (`margin:0`) and continuation lines of multi-line values look like selectors; `url(//…)` starts a comment |
  | `SqlFileViewer` | `.sql` | keywords of current dialects (`LIMIT`, `OFFSET`, `RETURNING`, `TRUE`, `IF`, window clauses, …), common data types as `type` and functions (`COUNT`, `coalesce`) as `builtin`, each in upper and lower case; the `.` of `a.id` as `operator`. Known gap: mixed case (`Limit`) only for words the lexer knows (`Select`) |
  | `ShellFileViewer` | the startup files `.bashrc`, `.bash_profile`, `.zshrc`, `.zprofile`, `.profile` (scripts to run, `.sh`, `.bash`, `.zsh`, `.ksh` and shebangs `sh`, `bash`, `zsh`, `dash`, `ksh`, are `ShellScriptFileViewer`'s with the same highlighting, [shell-scripts.md](shell-scripts.md)) | variables (`$NAME`, `${1:-x}`, the `NAME` of `NAME=`) as `annotation`, also in strings; the shebang as `comment`; `function` keyword; `local`, `declare`, `source`, … builtins. Known gap: here-document content is lexed as code |
  | `PowerShellFileViewer` | `.ps1`, `.psm1`, `.psd1`; shebang `pwsh` | variables (`$name`, `$env:PATH`, `${x}`) outside strings as `annotation`; `$true`/`$false`/`$null` keywords in any case; `[string]`, `[int[]]` as `type`, `[CmdletBinding()]` as `annotation`, indexes (`$arr[i]`) plain. Known gap: here-string content is lexed as code |
  | `DockerfileBuildViewer` (module `docker`, with the Build view, [dockerfile.md](dockerfile.md)) | `Dockerfile`, `Containerfile`, `Dockerfile.*` (not `*.dockerignore`; a weak pattern, below extensions), `*.Dockerfile` | highlighter `CoreHighlighters.dockerfile`: `HEALTHCHECK`, `SHELL` and the `AS` of a build stage (when `AS name` ends the line) as `keyword`; `$VAR`/`${VAR}` outside strings as `annotation`. Known gap: heredocs (`RUN <<EOF`) are plain |
  | `MakefileFileViewer` | `Makefile`, `GNUmakefile`, `.mk` | targets (also `%.o:`) as `type`; `include`, `export`, `override`, `vpath`, … keywords; `$(VAR)`, `${VAR}` and `$@`, `$<`, `$^`, … as `annotation`. Indented with tabs unless `.editorconfig` or the text say otherwise ([text-editing.md](text-editing.md)) |
  | `IniFileViewer` | `.ini` | sections as `type`; keys as `property` (before the first `=` that is no `>=`, `<=`, `!=`, `~=`, `==`, or before a `:` on lines without `=`); `;` and `#` comments. Shortcut+/ with `;`. Known gap: a `#` or `;` inside a value starts a comment |
  | `ConfigFileViewer` | `.cfg`, `.conf`, `.npmrc`, `.editorconfig`, `.gitconfig`, `.gitmodules` | as INI; Shortcut+/ with `#`. nginx-style `.conf` files are read as INI too |
  | `PropertiesFileViewer` | `.properties` (also `gradle.properties`, `gradle-wrapper.properties`) | the lexer's keys (reserved words) become `property`, values (strings) plain; `=` and `:` as `operator`; `${placeholder}` as `annotation`; `#` and `!` comments; the lexer knows continued values (a line after one ending in `\`), which stay plain. Shortcut+/ with `#`. Known gaps: with a blank as separator (`key value`) the value is shown like a key; an escaped separator in a key (`a\=b`) ends it |
  | `Json5FileViewer` | `.json5` | the JSON lexer, no preview; Shortcut+/ with `//`. Known gap: unquoted keys and single-quoted strings are not recognised |
  | `JsonLinesFileViewer` | `.jsonl`, `.ndjson` | the JSON lexer, no preview (the preview parses one value); no comments |
  | `CodeownersFileViewer` | `CODEOWNERS` | no lexer; line rules: `#` comments (also after the owners), unescaped `**`, `*`, `?` in the pattern (first word) as `operator`, `@user`, `@org/team` and e-mail addresses as `annotation` |
  | `GitattributesFileViewer` | `.gitattributes`, `*.gitattributes` | no lexer; line rules: `#` comment lines, wildcards in the pattern as `operator`, attributes after it as `property`, a leading `-` or `!` as `keyword`, the value of `eol=lf` plain. Known gap: an indented pattern without attributes after it shows as an attribute |
  | `MailmapFileViewer` | `.mailmap` | no lexer; line rules: `#` comment lines, `<e-mail>` as `string`. Known gap: a trailing `#` comment is not recognised |
  | `IgnoreFileViewer` | `.gitignore`, `.dockerignore`, `.npmignore`, `.prettierignore`, `.eslintignore`, `.helmignore` (by extension, so `Python.gitignore` too) | no lexer; line rules: `#` comments at the start of a line, a leading `!` as `keyword`, unescaped `**`, `*`, `?` as `operator`; a file opened as exactly `.gitignore` gets gutter dots for the lines that have an effect (`GitignoreDots`, added in `extend`; [gitignore-line-effects.md](gitignore-line-effects.md)) |
  | `GitBlameIgnoreRevsFileViewer` | `.git-blame-ignore-revs` | no lexer; line rules: `#` comments, commit hashes (7 to 64 hex digits) as `number` |
  | `SshConfigFileViewer` | `sshd_config`, `ssh_config` | no lexer; line rules: `#` comment lines, the first word (the option) as `keyword`, what `Host`/`Match` apply to as `type` |
  | `CaddyfileFileViewer` | `Caddyfile`, `Caddyfile.*`, `.caddyfile` | no lexer; line rules: `#` comments, site addresses and snippets (unindented lines opening a block) as `type`, quoted and backtick strings, directives as `keyword`, `@matchers` and `{placeholders}` as `annotation`. Known gaps: a site address without a block shows as a directive; placeholders inside quotes stay string |
  | `TomlFileViewer` (`modules/editors/toml-editor`, `dev.sluide.editors.toml`) | `.toml` (not `Cargo.toml`, see [cargo.md](cargo.md)); `Pipfile`, `uv.lock`, `poetry.lock`, `pdm.lock`, `Cargo.lock` | no lexer; own tokenizer `CoreHighlighters.toml` in editor-core, shared with the Cargo view (TOML 1.0): `#` comments; whole `[table]`/`[[array]]` headers as `type`; keys (bare, quoted, dotted as one span) as `property` at a line start or after `{`/`,` in inline tables; basic, literal and multi-line strings; integers (`_`, `0x`/`0o`/`0b`), floats, `inf`/`nan`, dates and times (also with a space) as `number`; `true`/`false` as `keyword`. Inline tables may span lines (TOML 1.1). Unclosed brackets do not restyle the rest: at a line start a key with `=` ends open arrays (in an inline table it is the next key), a line that is only a header whose path cannot be a value ends all brackets; a mismatched closer closes down to its opener or is skipped. Known gaps: a value-like header alone on a line in an unclosed array (`[5]`) stays in the array; odd words in values (`123abc`, `0xG1`) show as numbers; an unterminated `"""` makes the rest of the file a string |
  | `BicepFileViewer` (`modules/editors/bicep-editor`, `dev.sluide.editors.bicep`; preview, [previews.md](previews.md)) | `.bicep` | no lexer; own tokenizer `BicepHighlighter`: `//` and `/* */` comments; `'…'` strings with escapes and `${…}` interpolations (`${` and `}` as `operator`, the expression as code, also nested), `'''…'''` without; keywords (`param`, `var`, `resource`, `module`, `output`, `existing`, `if`, `for`, …); `string`, `int`, `bool`, `object`, `array` and the name after `type` as `type`; decorators (`@description`, `@sys.description`) as `annotation`; object keys (also quoted, also after a decorator) as `property`; calls as `builtin`; words after `.`, `?.`, `.?` and `::` are members, never keywords; numbers; the operators `?? ?. .? ! == != =~ !~ && \|\| ? : =>`. Known gaps: user-defined type names are `type` only where declared; escapes are not styled on their own |
  | `BicepParamFileViewer` (`bicep-editor`) | `.bicepparam` | as Bicep, without preview |
  | `TerraformFileViewer` (`modules/editors/hcl-editor`, `dev.sluide.editors.hcl`) | `.tf`, `.tfvars`, `.hcl` (also `.pkr.hcl`, `.terraform.lock.hcl`), `.nomad`; `.tf.json` and `.tfvars.json` stay JSON | no lexer; own tokenizer `HclHighlighter`: `#`, `//` and `/* */` comments (toggling uses `//`); the first word of a block header (`resource "a" "b" {`, `lifecycle {`) as `keyword`, its labels (quoted or bare) as `type`; attribute names before `=` and object keys (`a = 1`, `"b" = 2`, `c: 3`) as `property`; strings and heredocs (`<<EOF`, `<<-EOF`, up to the line holding only the marker) with `${…}` and `%{…}` (delimiters as `operator`, the inside as code, nested; `$${` and `%%{` stay string; `for`/`in`/`if`/`else`/`endfor`/`endif` inside `%{…}` as `keyword`); numbers; `true`/`false`/`null` and `for`/`in`/`if` inside brackets as `keyword`; calls (also `provider::ns::fn`) as `builtin`, as are the roots `var`, `local`, `module`, `data`, `each`, `count`, `self`, `path`, `terraform` before a `.`; words after `.` are members, never keywords; the operators `== != < > <= >= && \|\| ! + - * / % ? : => ...`. Unclosed brackets do not restyle the rest: at a line start a block header ends open brackets, objects and interpolations up to the enclosing block, and an `identifier =` line ends open `(`, `[` and the `${` of quoted strings; unterminated strings end with their line, heredocs, block comments and `${` with the text. Known gaps: an unclosed `{` of an object stays open until a block header (further `name = 1` lines go on as keys); a block header split over lines (`resource "a"\n{`, invalid HCL) loses its header styles; a quoted key with an interpolation (`"${a}" = 1`) is string |
  | `KqlFileViewer` (`modules/editors/kql-editor`, `dev.sluide.editors.kql`) | `.kql`, `.csl` | no lexer; own tokenizer `KqlHighlighter`: `//` comments; strings `'…'`/`"…"` with escapes, verbatim `@'…'`, obfuscated `h'…'`/`h@"…"`, ```` ```…``` ```` over several lines; `\|`, `<\|` and comparisons (`== != <> < > <= >= =~ !~`) as `operator`; tabular operators after `\|` as `keyword`; where a statement begins (start of the text, `;`, `<\|`, `{`, `let x =`, a `(` that is no call, a blank line) only the operators a query begins with (`print`, `range`, `union`, `search`, `find`, `datatable`, `externaldata`, `evaluate`) and `set`, `declare`, `alias`, `pattern`, `restrict`, unless `(` follows directly (a call, except for `datatable`/`externaldata`) or one of `),;=<>!/%.]\|` (a column); hyphenated operators (`project-away`, `mv-expand`, `graph-to-table`) as one keyword anywhere, by their known names (other `a-b` stays plain); `let`, `by`, `and`, … and string operators, also `!has`, `in~`, `!in~`, `!between` and the `_cs` variants, each one keyword; `from`/`to`/`step`/`default` within `range` and `make-series`; types of literals and declarations (`datetime(`, `x: long`, `typeof(long)`) as `type` and the value of `datetime(…)`, `timespan(…)`, `guid(…)` as `number`; numbers, hex and timespans (`1d`, `2hrs`, `30min`, `1.5d`, any case) as `number`; calls as `builtin`; management commands (`.show`, `.create-or-alter`) as `annotation` where a statement begins or first on a line after a `}`. Known gaps: join kinds, render types, `hint.*`, `$left`/`$right` are plain; a command right under a query without a separator is not styled |
  | `GraphQlFileViewer` (`modules/editors/graphql-editor`, `dev.sluide.editors.graphql`) | `.graphql`, `.gql`, `.graphqls` | no lexer; own tokenizer `GraphQlHighlighter`: `#` comments; strings `"…"` with escapes and block strings `"""…"""` (descriptions) as `string`; words are keywords only where the grammar allows them: `query`, `mutation`, `subscription`, `fragment`, `type`, `interface`, `union`, `enum`, `input`, `scalar`, `schema`, `extend`, `directive` where a definition begins, `implements` and `repeatable` in a definition head, `on` in `fragment F on T`, `... on T` and `directive @d on …`, `true`/`false`/`null` as values, so a field named `type`, `query`, `input` or `on` stays `property`; `type` for the name after a definition keyword, every name in a type position (after `:` in a definition, variable definition or definition arguments, up to a default's `=`; after `on`, `implements`, `&`, a union's `=` and `\|`; also in `[Type!]!`) and directive locations; `property` for names before `:` (arguments, input and object fields, aliases) and for every name in a selection set (an alias and its field are both properties) and for definition fields before `(`; `@directive` and `$variable` as `annotation`; numbers as `number`; `...`, `!`, `\|`, `&`, `=` as `operator`. Typos: a definition keyword at column 0 followed by a name, `{` or `@` clears all open brackets and contexts and starts a new definition (so an unclosed `{` or `(` does not restyle what follows); indented definitions begin only at the start or after a closing `}`; `}` closes up to the nearest brace, a stray `)` or `]` is ignored. Known gaps: enum values (in values and in `enum` bodies), operation, fragment and fragment-spread names are plain; an indented definition keyword after a brace-less definition (`scalar A` then ` type B`) is a name; a selection-set field named like a definition keyword at column 0 and followed by a name, `{` or `@` starts a definition |
  | `EnvFileViewer` ([env-files.md](env-files.md)) | `.env`, `.env.*`, `*.env` | keys as `property`, values as `string` (the lexer's numbers and `true`/`false` stay `number` and `keyword`), `export` as `keyword`; a comment starts at a `#` after a blank only, so `a#b` is a value. Values are masked |

- `ImageFileViewer` shows image files (png, jpg, gif, webp, bmp, ico up to 50 MB), although they are binary
  ([previews.md](previews.md)). It reads and base64-encodes the whole file on the JavaFX thread.
- `MediaFileViewer` (module `media`) plays audio (mp3, wav, aif, aiff, m4a) and video (mp4, m4v) files of any size;
  its view keeps playing in the background and shows the activity marker ([media-player.md](media-player.md)).
- Images and the SVG, Mermaid, PlantUML and Bicep previews zoom: toolbar, Shortcut + `+`/`-`/`0`/`9`, Shortcut+wheel, pinch
  (`ZoomControls`, [previews.md](previews.md), [ADR 0033](../adr/0033-zooming-images-and-diagrams.md)). Every other
  preview zooms as a document, without Fit ([ADR 0083](../adr/0083-zooming-document-previews.md)).
- Preview viewers (`PreviewFileViewer`) show highlighted, editable source beside a rendered `WebView`, with a Source /
  Split / Preview toolbar and the source's status line below the whole view ([status-line.md](status-line.md)); the
  preview renders the editor's text while live preview is on, else the saved text
  ([live-preview.md](live-preview.md)): Markdown ([markdown-preview.md](markdown-preview.md)), AsciiDoc
  (`AsciidocFileViewer`, `.adoc`, `.asciidoc`, [asciidoc-preview.md](asciidoc-preview.md)) and
  HTML, SVG, CSV/TSV, cookie jars (`CookiesFileViewer`, `.cookies`), notebooks, Mermaid (`MermaidFileViewer`, `.mmd`,
  `.mermaid`), PlantUML (`PlantUmlFileViewer`, `.puml`, `.plantuml`, `.pu`, `.iuml`, [plantuml.md](plantuml.md)),
  JSON (`JsonFileViewer`, `.json`, `.jsonc`, `.geojson`, `.tfstate`, `.babelrc`, `.jshintrc`,
  `Pipfile.lock`, [json-preview.md](json-preview.md)), XML (`XmlFileViewer`, `.xml`, `.xsd`, `.xsl`, `.xslt`, `.fxml`, `.iml`,
  `.plist`, .NET project files, `.xaml`, `.resx`, `.nuspec`, `.wsdl`, `.config` with XML text,
  [xml-preview.md](xml-preview.md)),
  YAML (`YamlFileViewer`, `.yml`, `.yaml`, [yaml-preview.md](yaml-preview.md); compose files go to the Compose view,
  [docker-compose.md](docker-compose.md)),
  PEM certificates and keys (`PemFileViewer`, `.pem`, `.crt`, `.cer`, `.key`, only with PEM text) and
  the resource graph of Bicep files (`BicepFileViewer`, `.bicep`) in [previews.md](previews.md). Their diffs are highlighted like their source.
  A preview that answers `Preview.outline` with headings (Markdown, AsciiDoc) gets a table-of-contents button in the toolbar.
- Every code view wraps long lines while the user-wide **Soft Wrap** switch is on (toolbar button, context menu,
  Shortcut+Alt+Z; [soft-wrap.md](soft-wrap.md), [ADR 0130](../adr/0130-soft-wrap.md)).
- `EnvFileViewer` is a `CodeFileViewer` whose `extend` hook adds `EnvValueMasks`: **Show values** as a trailing
  toolbar item (on the right, Soft Wrap on the left) and the values masked as an overlay layer of the class
  `ExtensibleCodeEditor.MASKED`, set again on every change of the text ([env-files.md](env-files.md),
  [ADR 0030](../adr/0030-masking-env-values.md)). Like the `.gitignore` dots, it uses only the public editor API.
- `MarkdownFileViewer` (`.md`, `.markdown`) is no code viewer: it shows the Markdown source, highlighted like the
  code views, beside a rendered preview ([markdown-preview.md](markdown-preview.md)). Fenced code in the source is
  highlighted as its language by `FencedCodeHighlighter` when it names a known one (` ```ts `, `~~~python`). Front matter at the start (YAML or TOML) is highlighted as that language, its marker
  lines as annotations.
- Diff views: `FileViewers.openDiff(file, TextDiff)` shows a file side by side with an original version (left) in a
  `DiffFileView`: two read-only RichTextFX code areas with titles from the `TextDiff`, the same highlighting as the
  file's code viewer (plain for `DefaultTextFileViewer`; other viewers get no diff, `null`). `LineChange`s are
  `REMOVED` (grey, left only), `MODIFIED` (blue, both sides) or `ADDED` (green, right only), coloured on the line and
  its number (`diff-*` classes in `syntax.css`). Filler rows keep both sides aligned, line numbers are the real ones,
  and both sides scroll together. `show(diff)` re-reads the file with a new diff, `jumpToChangeAt(line)` jumps to the
  change at a line of the file, and while `onBack` is set, an Edit button and Escape go back. While `onSwap` is set,
  a Swap Sides button (right side, before the change navigation) calls it. Used for git diffs on demand
  ([git-diff.md](git-diff.md)).
- Views set no font of their own: they inherit the editor font that `EditorArea` sets on their node
  ([settings.md](settings.md)). `syntax.css` makes the RichTextFX code area inherit it too, since RichTextFX's own
  stylesheet sets a monospace family on `.code-area`.
- A `FileView` can open other files and web pages through its `host` (`FileViewHost`: `openFile`, `openWebPage`),
  which whoever shows the view sets; the editor area does ([editor-tabs.md](editor-tabs.md)). Views that open nothing
  ignore it. The previews use it for links; HTML previews also take the files they may use from its `projectFolder`.
  `openFile(file, line)` (0-based) opens a file at a line: views with a caret implement `FileView.showLine` (code views
  as Go to Line does, previews in their source); the workflow graph's boxes use it. Code views show the line at the
  top unless it is fully in view (`JumpScroll`, also for Go to Line, Shortcut+G): a line cut at an edge counts as not
  shown ("line" is the paragraph: with soft wrap, one whose lower rows are cut is not shown), a view not yet laid
  out (a tab just opened) scrolls once it is, near the end of the text the scroll stops short.
  `openFile(file, line, column)` goes to a column too (UTF-16 units, [ADR 0141](../adr/0141-editor-api-for-language-features.md)) through
  `FileView.showPosition` (by default `showLine`): code views, previews and the Gradle, Cargo, shell script, Dockerfile and
  Compose views put the caret there.
  `FileView.revealRange(TextRange)` selects a stretch of the text and shows its first line without ever taking the
  focus (0-based, UTF-16 columns, kept within the text; nothing by default): code views, previews and the JShell,
  Gradle, Cargo, shell script, Dockerfile and Compose views implement it, showing a hidden source beside their second
  side, as does the view of an encrypted file while unlocked. `EditorArea.openFileOnSide` uses it
  ([editor-tabs.md](editor-tabs.md)).
  `windowService(type)` gives the service the window registered under exactly `type` (`WindowServices`), e.g. the
  HTTP client's session, or `null` ([ADR 0026](../adr/0026-http-client-window-session.md),
  [ADR 0070](../adr/0070-window-services.md)). `save(file)` saves the open file's editor text as File → Save does
  (the host shows errors): `true` when the file on disk holds the editor's text (saved now, or nothing was unsaved,
  or the view is not editable); `false` by default, when the file is not open or saving failed.
- For viewers of other modules, the root package `dev.sluide.editors.core` is the API:
  - `CodeEditors.open(file, highlighter, lineComment, blockComment, ownStatusLine = true)` (`CodeEditors.kt`) creates
    the editable code view as a `CodeEditor` (with `ownStatusLine = false` the embedding view places
    `CodeEditor.statusLine` itself and sets `statusLineCaretShown`, as the previews do below the whole view; ADR 0213): `EditableFileView` and `GutterColumns` with `text`, `textProperty`, `onTextChanged` (every
    edit, without building the text), `caretLine`, `caretLineProperty`, `moveCaretTo`, `savedText`,
    `savedTextProperty` (what a preview renders), `topLine` (-1 while no line is shown), `onShownLinesChanged`
    (scrolling, resizing, shown again, a shown line edited), `showLineAtTop` and `applyEditsInPlace(edits)`
    (`applyEdits` of the extension API without keeping the caret in view: caret, selection and scroll stay, e.g. for a
    preview's task box click, ADR 0214). `CodeEditors.display()` creates a
    read-only highlighted `CodeDisplay` (texts over 1 MiB stay plain). `CodeEditors.text(text, highlighter,
    lineComment, blockComment)` creates a file-less `TextEditor` (`node`, `text`, `textProperty`, `focus`) for fields of
    dialogs and tools: wrapped lines, no gutter, the editing keys, plain-text undo and background highlighting of code
    views. `replaceText` sets a new text as one undo step (caret offset and top line kept), setting `highlighter`
    highlights again at once, `select(offset)` selects a character, scrolls to it and focuses, `markError(offset)`
    underlines a character in red over its highlighting until `markError(null)` or the next edit (the Converting
    tool's sides, [converting.md](converting.md)). `selection`, `caretOffset`, `caretOffsetProperty` and
    `caretScreenBounds()` (null while not shown) read the caret for placing a popup, `replace(start, end, text)`
    replaces a range as one undo step with the caret after it and `selectRange(start, end)` selects and scrolls,
    neither taking the focus (the Databases consoles). `editable = false` makes it read-only, `overlay(ranges)`
    adds style classes (`StyledRange`) over the highlighting and the error mark, restyling only the changed span
    (an edit or `replaceText` clears it), `reveal(start, end)` scrolls a range into view without moving the caret. Its
    font is inherited from its `node`: the caller binds the node's style to `FontSettings.font(FontArea.EDITOR)` (`FontSpec::toCss`) if it should have the editor font.
  - The shared file preview (`FilePreview.kt`, [ADR 0184](../adr/0184-preview-of-places-in-caret-lists.md)), e.g. under
    a result list: `FilePreview(highlighter, texts, editorFont, onPress)` shows a file's text, loaded through
    `PreviewTexts` (answering on the FX thread, `null` for no text), in a read-only editor that never takes the focus;
    `show(file, place)` marks and scrolls to the `PreviewPlace` (`StyledRange` marks, a range to reveal) asked against
    the loaded text, `cancel()` drops loads on their way, `clear()` also empties it. Stale answers are
    dropped, a file is loaded once while it stays shown, every mouse press is consumed and goes to `onPress`.
    `revealAround(text, line, context = 5)` is a 0-based line's range with up to `context` lines around it.
  - Content-backed views (`FileContent.kt`): a `CodeView` reads and saves its file's bytes only through a
    `FileContent` (`read()`, `write(bytes)`, `confidential`), by default `DiskContent(file)` (`Files.readAllBytes`,
    `Files.write` in place, following a move). `CodeEditors.open(..., content)` and a `ContentFileViewer`
    (`opensContent(name)`, `open(file, content)`) take content from elsewhere, e.g. a decrypted file: the `file` given
    is then a virtual path that decides type, highlighting and `.editorconfig` (its folder's), and is never read,
    written, watched or checked for existence; a moved view keeps that content. Encoding, line endings and changes
    (`DiskChange`, on `reload()`) work on the content's bytes as on a file's; `adopted()` tells the content when the
    view takes its last read as the saved state without writing (a reload, the conflict banner's Reload, a change
    whose text it already counts as saved; not Keep mine). `DefaultTextFileViewer` is the
    `ContentFileViewer` for `.txt` names; of the previews, only the Markdown, JSON and YAML viewers are one (by
    extension; the others, e.g. HTML, read the shown path themselves). `FileViewers.contentViewerFor(name)` picks the
    one for a name, by the name alone: of the content viewers that `opensContent(name)` (a `PathFileViewer` only if its
    path matches) the one `viewerFor` ranks first, else `DefaultTextFileViewer` if it opens the name, else `null`.
    Content that is `confidential` gets no `CodeEditorExtension` unless the
    extension sets `attachesToConfidential` (only the Markdown and AsciiDoc
    word count's `WordCountExtension` does: its counter shows in the status line's words metric and reveals nothing). `FileView.wipe()` clears what a view holds of its
    content before it is disposed (no-op by default); code views and `CodeEditor.wipe()` empty the text, forget the
    undo history, make the saved text empty (clean, no change markers) and clear the find bar's query and matches.
    `FileView.tabMenuItems` (items for the tab's context menu, none by default) and `FileView.lockMarkerText` (the
    tooltip of the tab's lock icon, `LIBRARY_CODE_LOCK_TEXT` "Library code, read-only" by default) let a view adapt
    its tab.
  - `CodeEditorExtensions` (`CodeEditorExtensions.kt`) is a window service that extends every code editor of the
    window, whichever view embeds it ([ADR 0108](../adr/0108-code-editor-extensions-and-context-menu.md)). Each
    `CodeEditorExtension` added to it gets `extend(editor)` once per code view, on the FX thread, when the view first
    gets a host whose window has the service; later hosts change nothing, and editors without a host (`CodeEditors.text`
    in dialogs) are never extended. The `ExtensibleCodeEditor` it gets has the gutter columns, the `file` (following
    moves), `lineCount`, `lineText(line)`, `shownLines` with `onShownLinesChanged`, and `addContextMenuItems` for the
    code editor's context menu (asked each time it shows, for the caret's `EditorMenuTarget`, line and column; shown
    after the editing items and a separator, [text-editing.md](text-editing.md); a provider that throws is logged). The
    `AutoCloseable` it returns, if any, is closed when the view is disposed; an extension that throws is logged and the
    others still run. The Coloring tool uses it for the color swatches in the gutter and the "Open in Coloring" menu
    item ([coloring.md](coloring.md)).
    The editor also lets an extension see the text and add features of its own (each of these has a default in the
    interface, so test fakes implement only what they use):
    - `plainText` (a file without a language viewer, no highlighting), `text` (built on each call, so not per
      keystroke), `caretOffset`, `selection`, and `onTextChanged` for every change of the text, a reload included:
      once for changes made together (Replace All, `applyEdits`, undoing them), after all are applied and the overlay
      layers and `onTextChange` listeners took them, so a consumer that recomputes from the whole text does so once.
    - `addToolbarItems(nodes)`: the items go to `CodeEditor.toolbarItems` (read-only, in the order added) until their
      handle is closed. A view of its own (`CodeFileViewer`s and `DefaultTextFileViewer`) always shows a row at the
      very top, above the find bar: Soft Wrap first, then the items (`.code-editor-toolbar`, styled with the other
      views' toolbars in `view-toolbar.css`). `addToolbarItems(nodes, trailing = true)` puts the items at the row's
      right end instead (after the trailing ones added before; the `.env` files' Show values). An embedded editor
      (`CodeEditors.open`) shows no row: the embedding view places all items, trailing ones included, in its own
      toolbar, after `CodeEditor.softWrapButton`.
    - `addBanner(node)` shows a banner above the text, below the find bar and the view's own banners, until closed.
    - `addStatusItem(node, zone = StatusZone.SOURCE)` shows an item in the editor's status line (ADR 0213) until
      closed (closing twice is harmless): `PLACE` items sit on the left after the caret position (the key path crumbs),
      `SOURCE` items on the right before the metrics (a schema, a project); the add order holds within a zone. A file
      editor's line always shows (it has the core metrics); a line without metrics shows only while it has items.
    - `setWordCounter(counter)` counts the words of the editor's text with `counter` (a `WordCounter`, called off the
      FX thread with the text and the selection) for the status line's words item until the handle is closed; the
      counter set last wins, closing restores the one before, else the default (plain text: `WordRules`; else none,
      and no words item).
    - `addPreviewMenuItems(items)` adds items for a node of the rendered view of the editor's text (a preview): `items`
      is asked `(offset, current)` when the user right-clicks a node there: `offset` is the UTF-16 offset in the page's
      text where the node starts (its key for a member, else its value), `current` says that text is the editor's
      `text`, so the offset fits it (ADR 0209). Closing the handle removes it (closing twice is harmless). A preview
      asks `CodeEditor.previewMenuItems(offset, current)`.
    - `lock()` makes the text read-only until every lock is closed (closing one twice is harmless): typing, pasting,
      `replaceText` and the find bar's Replace and Replace All change nothing and `canReplaceText` is false, while
      caret, selection, copy, find and scrolling work. Saving still works, and a change on disk still reloads the text.
      Unlike a file shown read-only for its encoding, a lock shows no banner.
    - `readOnlyLock()` is a lock that also makes Save do nothing and sets the view's `FileView.readOnlyMarked` (a
      lock icon in its tab) until every such lock is closed; library code uses it ([library-code.md](library-code.md)).
      Views that embed a code view (the previews, shell scripts, Gradle, Dockerfile, Compose) show the embedded
      view's `readOnlyMarked`.
    - `overlay(layer, ranges)` shows `StyledRange`s as a named layer over highlighting and find matches, replacing
      that layer's previous ranges (an empty list clears it); layers stay through background highlighting and find
      updates, and any change of the text (an edit, a reload) clears them, unless they follow edits (below). Ranges
      are clamped to the text and overlapping ones add both classes (styled in one pass over the spans and the ranges, so
      30,000 ranges over a 1.7 MB text take well under a second, not minutes); the class names must differ from the
      highlighter's and the find bar's. The class `ExtensibleCodeEditor.MASKED` (`masked`) hides the characters of its
      ranges behind a solid bar (`syntax.css`), also over find matches and on the part of a line too long for all its
      styles ([ADR 0199](../adr/0199-long-lines.md)); the text stays, so copy, find and save use it (the `.env`
      values, [ADR 0030](../adr/0030-masking-env-values.md)). The view that embeds an editor (`CodeEditors.open`) can follow the layers with
      `CodeEditor.addOverlayListener { layer, ranges -> }`: it is called on the FX thread after every change of a
      layer's ranges, with the clamped ranges, none when the layer was cleared (also by an edit or a reload), and a
      following layer's moved ranges; the Markdown preview mirrors them into the rendered page
      ([ADR 0166](../adr/0166-read-aloud-highlight-in-markdown-preview.md)).
    - `reveal(start, end)` scrolls a range into view without moving the caret or the selection and without focusing
      (as `TextEditor.reveal`), `addEventFilter(type, filter)` adds an event filter on the text area until
      unsubscribed.
    - `addActivity(activity)` shows the activity on the view's tab (`FileView.activity`) while subscribed: RUNNING if
      any added one is, else FAILED if any is, else NONE. An embedded editor's `activity` shows on no tab by itself:
      as with `toolbarItems`, the embedding view shows it in its own `activity`, combined with what it does itself.
    - `addStylesheet(url)` adds a stylesheet to the editor's text area (e.g. for the classes of an overlay) until its
      handle is closed.
    - For language features ([ADR 0141](../adr/0141-editor-api-for-language-features.md)), all on the FX thread:
      - `host`, the `FileViewHost` the editor was extended with (known while extending; before, the view's last host,
        also of a window without `CodeEditorExtensions`), and `hostProperty`, which tells when it is set: a viewer's
        `extend` hook runs before the editor has a host and follows it to reach the window's services (the
        `.gitignore` dots' `IgnoreRuleEffects`).
      - `onTextChange` gets every change as a `TextChange(start, removed, inserted)` (UTF-16 offsets), in order and
        synchronously, from every source (typing, editing keys, undo/redo, reload and `replaceText` with only the
        differing range, find and replace, `applyEdits`); applied in order to a copy they rebuild the text. Changes
        made together (Replace All, `applyEdits`, undoing them) arrive after all are applied, so inside the callback
        `text`, `caretOffset`, `positionOf` and `offsetOf` already reflect the whole batch: a consumer computes ranges
        on its own copy of the text, applying the deltas in order. Changes that change nothing are left out; changing
        the text from inside the callback re-enters it (use `Platform.runLater`).
      - `caretOffsetProperty`, `moveCaret(offset)` (clamped, scrolled into view, without taking the focus),
        `offsetAt(mouseEvent)` (the character under the mouse; `null` over the gutter or past a line's end),
        `screenBounds(start, end = start)` (a range or a caret, `null` while not shown or scrolled away),
        `positionOf(offset)` and `offsetOf(TextPosition)` (0-based line, UTF-16 column; `TextPosition.of` in
        `text-editing` is the inverse of `offsetIn`).
      - `addKeyBinding(keys, action)`: an event filter on the text area, so it comes before the editor's keys and
        RichTextFX's while the area has the focus; the press, and the key typed it makes (Alt+J, Option chords), are
        consumed only when `action` returns `true`; an action that throws is logged and counts as not handled
        (`CONTROL_DOWN` for a literal Ctrl, `SHORTCUT_DOWN` for Ctrl/Cmd). All bindings are one filter, before those
        of `addEventFilter`; `addKeyBinding(keys, first = true, action)` comes before every binding without, whenever
        added: the popups' keys ([ADR 0206](../adr/0206-markdown-editing-helpers.md)).
      - `applyEdits(edits)`: `OffsetEdit(start, end, text)`s in the current text, any order, not overlapping, applied
        as one undo step, their line breaks turned into `\n`; caret and selection move with the text, the caret kept in
        view. `false` and nothing changed while locked or read-only. `applyEdits(edits, selection)` then selects
        `selection` (offsets after the edits); undo gives back the selection before, redo the one after.
      - `addPasteHandler(PasteHandler)`: asked in order before the editor's own paste (Shortcut+V, Shift+Insert, the
        Paste key, the menu's Paste) while editable; `canPasteWithoutText()` enables the menu's Paste without text on
        the clipboard. `addFileDropHandler { files, offset -> }`: the view's `fileDrop` (`FileDropTarget`, screen
        coordinates) takes files over the text while a handler is added and the text is editable, with an insertion
        caret, and focuses the editor after a taken drop. `editableProperty` is `canApplyEdits` as it changes.
      - `dirty`, `onSaved(listener)` after each successful save, `savedTextProperty` (the text as last read or saved,
        changing on save, reload and Keep mine over a change on disk) and `setTextCursor(cursor)` (`null` for the
        text cursor).
      - `selectionProperty` (the `selection` as it changes), `isFindMatch(range)` (whether a range is one of the
        matches of the open find bar, e.g. the selection after going to a match) and `textFocusOwnerProperty`
        (whether the text area is its scene's focus owner: the focus within the window, also while another app has
        the keyboard).
        The `.env` masks reveal the caret's line and a selected match with them.
      - `overlay(layer, ranges, followEdits = true)`: a layer that follows edits; ranges entirely before an edit stay,
        those entirely after it move with the text, those overlapping or touching it are dropped for the owner to set
        again. Background highlighting keeps the moved ranges.
  - Viewers that show files as text implement `SourceFileViewer` (`sourceHighlighter`) to get change markers and
    highlighted diffs. Viewers for extensions implement `ExtensionFileViewer` (`fileExtensions`, lower case, no dot)
    and viewers for exact names `NamedFileViewer` (`fileNames`), so that `FileViewers` also picks them by the name
    alone, e.g. for a commit's version of a file; `fileNamePatterns` (whole-name, case-insensitive regexes) count
    like exact names, for families such as `docker-compose.<env>.yml` (`ComposeFileViewer`,
    [ADR 0119](../adr/0119-compose-files.md)), so keep them narrow; `weakFileNamePatterns` rank like a code viewer's
    name patterns, below the viewers for an extension (and below the viewer's own `fileExtensions`), for broad families
    such as `dockerfile\..+`, which leaves `Dockerfile.md` to Markdown (`DockerfileBuildViewer`,
    [dockerfile.md](dockerfile.md)). Viewers for a location
    implement `PathFileViewer` (`matchesPath`, helper `isInFolders(file, ".github", "workflows")`): they beat every name match but take part only
    at their paths, looked at without the disk, also for a diff's relative name; the type of file stays with
    `canOpen`/`fileExtensions` ([ADR 0074](../adr/0074-path-matched-file-viewers.md)). Viewers that also open
    extensionless scripts by their shebang implement `ShebangViewer` (`opensInterpreter(interpreter)`, asked only when
    no viewer opens the file by name); `interpreterMatches(interpreter, interpreters)` matches as code viewers do,
    case-insensitive and with or without the version (`ksh93` as `ksh`, `python3.12` as `python3` and `python`).
  - Viewers whose views can run their file (e.g. shell scripts) implement `RunnableFileViewer`, and their views
    `RunnableFileView` (`run()`, FX thread: shows the output and runs the file, asking first what it needs to ask);
    the window offers Run in the explorer for the files such a viewer opens, which opens the file's tab and calls
    `run()` (`WindowScriptRuns` in `ide`, [ADR 0089](../adr/0089-running-shell-scripts.md)).
  - Highlighters: `CoreHighlighters` for a fixed language (`CoreHighlighters.json`, `kotlin`, `shell`, …), the injected
    `SyntaxHighlighters` registry for a language known by id (`forLanguage("markdown")`, a fence's or an HTTP
    body's), and the public `fenceLanguage(info)` and `frontMatter(text)` for code fences and front matter; see
    "Highlighters by language" below. Code that is no bean receives the registry or a `(String) -> SyntaxHighlighter?`
    lookup from the bean that builds it, never a static holder.
    `SyntaxHighlighter`, `HighlightSpan` and `TokenStyle` are public.
  - `SourceSplit(source, other, otherLabel, buttonStyleClass, initial)` puts a source beside another side in a
    horizontal `SplitPane` (`node`), switched by the toggle buttons Source, Split and `otherLabel` (`modeButtons`, not
    focus traversable) or the `mode` property (`SplitMode.SOURCE`, `SPLIT`, `OTHER`; Split by default). Clicking the
    selected button keeps it selected, the divider (0.5 at first) is kept while one side is hidden, and both sides may
    get narrower than their content. Moving the previews and the visual `.env` editor of the HTTP client onto it is
    planned.
  - `FocusWhenShown` focuses a view's node at once or once it is in a scene
    ([ADR 0050](../adr/0050-focus-when-a-file-tab-is-shown.md)); `isTextFile` and `readTextSample` tell text files
    and give their first 8 KB.
  - `HttpFileViewer` (`.http`, `.rest`, module `http-client`) uses them ([http-client.md](http-client.md)).
- `CodeFileViewer` is public API across modules ([ADR 0203](../adr/0203-editor-modules-per-file-type.md)): a viewer
  in another module subclasses it through its protected constructor. It is a `SourceFileViewer` (`sourceHighlighter`)
  and exposes `comment`, `defaultIndent` (read also by tests) and `nameMatch(file)`, the `NameMatch` (`FileMatch`)
  `FileViewers` ranks by. The protected `extend(editor)` hook runs once inside `open`, right after the view is built
  and before the tab sets its host (`editor.host` is still the no-host default; do not capture it) and before the
  window's `CodeEditorExtension`s extend the view: what it adds (toolbar items, layers) comes first and its handle
  closes before theirs. It also runs for views that never get a host (dialogs) and for confidential content, where
  the window's extensions do not attach. The editor is the same `ExtensibleCodeEditor` they get; the returned handle
  is closed once when the view is disposed. If `extend` throws, `open` disposes the view and rethrows. Subclasses that
  override `open` to build another view do not get the hook. `EnvFileViewer` (`EnvValueMasks`) and `IgnoreFileViewer`
  (`GitignoreDots`, for a file opened as `.gitignore`) add their behaviour this way, on the public API only, so that
  they can move to another module unchanged. `LineEdit.between(old, new)` (public) tells how the lines of a saved text
  moved in the edited one, for marks of saved lines that follow edits (the `.gitignore` dots in big files).
- To add a viewer, implement `FileViewer` as a `@Component` in any module below `dev.sluide`. For a language with an
  RSyntaxTextArea lexer, add its highlighter to the family file in `highlight` (`WebLanguages.kt`, `ScriptLanguages.kt`,
  `CompiledLanguages.kt`, `ConfigLanguages.kt` or `CoreMarkupLanguages.kt`, all in `editor-core`) with a one-line delegation in
  `RSyntaxHighlighter`'s companion, extend `CodeFileViewer` like `PythonFileViewer` does, and add a row to
  `CodeFileViewersTest` (in `ide`, with the other all-viewer tests) and a `<Language>HighlightingTest`. A larger
  language without a lexer gets its own `SyntaxHighlighter` object instead
  ([ADR 0031](../adr/0031-own-tokenizers.md), rules there), plus cases in its module's `<Name>PerformanceTest` (`assertFast` and `lines` from editor-core's test fixtures; `CoreHighlightingPerformanceTest` in editor-core for the lexer-based languages, `EnvPerformanceTest` in simple-editors). Add its names
  to its `LanguageHighlighters` bean and to the id list of the ide's `AllHighlightersTest` (below): that list decides
  which fenced code (` ```py `) in Markdown and which notebook languages are highlighted. It knows `java`; `c`; `cpp` `c++` `cxx` `h`
  `hpp`; `csharp` `cs` `c#`; `go` `golang`; `gomod` `go.mod` `go.work`; `rust` `rs`; `d`; `scala`; `dart`; `vb` `vbnet`
  `vbscript`; `pascal` `delphi` `pas`; `fortran` `f90`; `asm` `nasm` `x86asm`; `vhdl`; `kotlin` `kt` `kts`; `groovy`
  `gradle`; `python` `py`; `ruby` `rb`; `php`; `perl` `pl`; `lua`; `clojure` `clj` `edn`; `lisp` `elisp` `emacs-lisp`
  `scheme` `racket`; `tcl`; `batch` `bat` `cmd` `batchfile` `dosbatch`; `javascript` `js` `mjs` `cjs`; `jsx`;
  `typescript` `ts`; `tsx`; `json` `jsonc`; `xml` `svg`; `html`; `protobuf` `proto`; `latex` `tex`; `handlebars` `hbs`
  `mustache`; `jsp`; `dtd`; `htaccess` `apacheconf`; `vue` `svelte`; `yaml` `yml`; `css`; `scss`; `sass`; `less`;
  `markdown` `md`; `mdx`; `sql`; `kql` `kusto` `csl`; `graphql` `gql`; `bash` `sh` `shell` `zsh` `ksh`; `powershell`
  `ps1` `pwsh`; `dockerfile` `docker` `containerfile`; `makefile` `make` `mk`; `ini` `cfg` `conf` `editorconfig`
  `gitconfig`; `properties`; `json5` `jsonl` `ndjson`; `codeowners`; `gitattributes`; `mailmap`; `gitignore`;
  `ssh-config` `sshconfig` `ssh_config` `sshd_config`; `caddyfile` `caddy`; `mermaid` `mmd`; `plantuml` `puml`; `bicep` `bicepparam`; `hcl`
  `terraform` `tf` `tfvars`; `dotenv` `env`; `toml`.
- Not yet implemented: encodings other than UTF-8 and Windows-1252, and views of binary files other than images
  and audio or video (`.xlsx`, `.pptx`, SQLite).

## Highlighters by language

Code that knows a language only by its name (a Markdown code fence, a notebook cell, an HTTP body's type) looks its
highlighter up in the `SyntaxHighlighters` bean (`forLanguage(id)`: case-insensitive over the canonical names and
aliases, the same shared instance on every call, `null` for an unknown language; `fenceLanguage(info)` gives a fence's
language). Code that highlights a file asks `FileViewers.highlighterFor` instead, which picks by the file name as the
viewers do.

- The registry is built once from every `LanguageHighlighters` bean: each module contributes one, listing its
  `LanguageHighlighter(ids, highlighter)` entries (ids lower case, the first the canonical name). An id that two
  entries claim, in one module or in two, fails the construction with an `IllegalStateException` naming the id and
  both beans' classes, so the application context does not start. `ids` lists every id and alias, for diagnostics and
  tests.
- `CoreHighlighters` holds the shared highlighters of the one-line RSyntaxTextArea languages (`json`, `yaml`, `xml`,
  `html`, `kotlin`, `groovy`, `shell`, `dockerfile`, `sql`, `cookies`, `pem`, …), for code that always highlights the
  same language; `CoreLanguageHighlighters` contributes them under their fence names. Bicep, KQL, HCL, GraphQL, TOML,
  Mermaid and Markdown/MDX are contributed by beans of their own, in their editor modules (`BicepHighlighters`, …,
  `MarkdownHighlighters` in `markdown-editor`).
- Markdown and MDX (`markdown-editor`) highlight fenced code and front matter through the registry, looked up on the first fence or front matter (the
  registry is built from `MarkdownHighlighters` too), so a fence may be in any module's language, Markdown included.
- The ide's `AllHighlightersTest` pins the registry's full id set over all modules' beans (a sorted literal list: a new
  language is added there); `LanguageHighlightersTest` pins a sample id per bean with its highlighter (Markdown's `MarkdownHighlightersTest`
  in `markdown-editor` pins the alias, that Markdown and MDX highlight their fences, and that their fences reach a
  language only another bean contributes). The static `Highlighters` object, `RSyntaxHighlighter.forLanguage` and
  `MarkupLanguages.forLanguage` (now `MarkdownLanguages`, internal to `markdown-editor`) are gone; outside this module, Markdown, MDX, Mermaid, PlantUML and Bicep are reached
  through the registry only.
