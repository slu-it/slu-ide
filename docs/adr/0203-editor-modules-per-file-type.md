# 0203. Editor modules per file type

- Status: accepted; implemented (see "Outcome"); amends [0004](0004-file-viewer-selection.md), [0005](0005-syntax-highlighting.md),
  [0026](0026-http-client-window-session.md), [0031](0031-own-tokenizers.md),
  [0047](0047-module-dependencies-and-shared-modules.md), [0055](0055-sub-packages-within-modules.md),
  [0069](0069-previews-module.md), [0071](0071-editor-area-module.md),
  [0082](0082-split-ui-tests-of-long-modules.md), [0145](0145-code-intelligence-module.md),
  [0185](0185-mutation-testing-with-pitest.md), [0196](0196-in-process-diagnostics-sources.md) and [0200](0200-json-schema-bundle-download-matching.md)
- Date: 2026-11-30

## Context
One file type is spread over up to four places. YAML has its viewer and preview in `previews`, its highlighter and
editor in `file-viewers`, its checks in `json-yaml` and its wiring in `ide` (`codeintelligence`). `file-viewers`
(14.9k lines) and `previews` (11.8k) are grab bags. The "editor family" of
[ADR 0047](0047-module-dependencies-and-shared-modules.md) has grown to 28 modules and restricts nothing: any member
may depend on any other. And the UI tests of unrelated types run together, on every change of either, which slows
feature work and mutation runs.

The wish: a folder for the base classes and components of all editors ("from plain text editor to full Java code
intelligence enhanced source code editor"), `simple` editors for the rudimentary ones, and one module per file type
(group) holding that type's editor, code intelligence, syntax highlighting and preview, so that all the code of the
JSON editor, say, is in one module.

Goals: all code of a type in one module; a clean graph (type editors and domain modules never depend on each other,
only on the editors base and foundation); fewer UI tests per module, so feature work and mutation runs get faster.
No user-visible behaviour changes.

## Decision
**Layout.** Editor modules are nested Gradle projects `:modules:editors:<leaf>`, in `modules/editors/<leaf>/`,
included as `include("modules:editors:<leaf>")`. Leaf names are unique across the repository (the Boot fat jar names
jars by project name and Gradle conflates same-named projects). Foundation and domain modules stay at `modules/<name>`.

**Naming.** The package is `dev.sluide.editors.<short>`: the leaf without the prefix `editor-` and the suffix
`-editor` or `-editors`, hyphens dropped. `editor-core` is `.core`, `editor-preview` `.preview`, `editor-intelligence`
`.intelligence`, `editor-area` `.area`, `simple-editors` `.simple`, `json-yaml-editor` `.jsonyaml`,
`github-actions-editor` `.githubactions`, `mermaid-rendering` `.mermaidrendering`. Foundation modules keep today's
rule (`java-common` is `dev.sluide.javacommon`). Resource paths follow the package
(`/dev/sluide/editors/<short>/...`), so they never collide on the classpath.

**Kinds.**
- Editors base: `editor-core` (the `FileViewer` SPI and `FileViewers`, `CodeView`/`CodeEditors`, `CodeFileViewer`,
  `CodeEditorExtension`, gutter, find, keys, diff, zoom, `FilePreview`, library code, editor settings, the plain-text
  `DefaultTextFileViewer` as the fallback, the `SyntaxHighlighters` registry and the RSyntax adapter with the
  one-line languages as `CoreHighlighters`), `editor-preview` (preview base, page frame, page assets, the
  `FenceRenderer` and `MarkdownRendering` SPIs, text marks, document zoom, SVG/PNG export helpers, `imageTypes`),
  `editor-intelligence` (today's `code-intelligence` plus the contribution point) and `editor-area` (tabs).
- `simple-editors`: the one-line-highlighter languages, the `.env` and ignore-file editors (with `IgnoreRuleEffects`).
- Type modules `<type>-editor`. A type gets a module of its own when it adds more than editing plus a one-line
  highlighter: its own highlighting code, a preview or any split view, or code intelligence. The modules and what
  goes into them: `json-yaml-editor` (JSON, JSONC, JSON5, JSON Lines, YAML), `xml-editor`, `markdown-editor`
  (Markdown, MDX, KaTeX, HTML export), `mermaid-editor`, `plantuml-editor` (absorbs the `plantuml` engine module),
  `notebook-editor`, `html-editor`, `image-editor` (images, SVG), `table-editor` (CSV, cookie jars), `pem-editor`,
  `bicep-editor` (`.bicep`, `.bicepparam`, graph, tokenizer), `github-actions-editor` (the workflow editor on the
  `github-actions` library), `kql-editor`, `hcl-editor` (Terraform), `graphql-editor`, `toml-editor`, `java-editor`,
  `python-editor`, `typescript-editor` (TS, JS, JSX, TSX).
- Editors library: a module under `modules/editors/` with no file type of its own, shared by at least two editor or
  domain modules, that may depend on the editors base. Type and domain modules may depend on it. The first is
  `mermaid-rendering` (`modules/editors/mermaid-rendering`, `dev.sluide.editors.mermaidrendering`): the Mermaid JS and
  CSS assets and `MermaidPreview.render` for generated graphs; used by `mermaid-editor`, `markdown-editor` (the
  Mermaid fence, through `mermaid-editor`'s renderer), `bicep-editor` and `github-actions-editor`. As built in P14:
  it holds `MermaidPreview`, `MermaidAssets` and the export drawing (`DiagramDrawer`, `WebViewDiagramDrawer`,
  `DrawnDiagram`, public because `mermaid-editor`'s fence renderer takes them); `previews` (Bicep, workflow) and
  `mermaid-editor` (viewer, `MermaidFenceRenderer`, highlighter) depend on it. Markdown reaches Mermaid only through
  the fence registry: its tests use fake fence renderers, and the tests of Mermaid inside Markdown are in `ide`.
- Foundation modules stay at `modules/<name>`: `json-yaml`, `json-schema`, `github-actions`, `language-servers`,
  `server-tools` and the others, plus the new `java-common` (`Jdks.kt`: `Jdk`, `JdkSource`, `ProjectJdk`, `Jdks`,
  `JavaHomes`, and `JavaProjectSettings`; used by `java-editor` and `jshell`). A foundation module or editors library
  is created when two dependents exist now or soon.
- Domain modules (docker, gradle, http-client, shell-scripts, jshell, databases, ...) keep their specialised editors,
  built on `editor-core`'s generic API and the registries, never on a type module.
- Removed at the end, when empty: `file-viewers`, `previews`, `code-intelligence`, `editor-area` (moved), `java`,
  `python`, `typescript`, `plantuml`.

**Mechanisms** that replace dependencies between types:
- Highlighters: `CoreHighlighters` (a static object in `editor-core`) holds the shared one-line RSyntax languages
  (json, yaml, xml, html, kotlin, groovy, shell, dockerfile, sql, java, python, typescript, cookies, pem, ...). Only
  fixed core languages may use it directly. Every lookup by language id or fence alias goes through the injected
  `SyntaxHighlighters` registry, which also contains the core languages and the custom highlighters that type modules
  contribute as `LanguageHighlighters` beans (Bicep, KQL, HCL, GraphQL, TOML, Mermaid, PlantUML, Markdown/MDX). The
  static `Highlighters` object and `RSyntaxHighlighter.forLanguage` go away.
- Fences: Markdown and notebook Markdown cells look up `FenceRenderer` beans by fence language; none found means
  highlighted source via the registry, else plain code.
- Notebooks reach Markdown through the `MarkdownRendering` SPI (`editor-preview`) that `markdown-editor` implements;
  without it a Markdown cell shows as escaped text.
- Page assets move to their owners (Mermaid JS, CSS and JS glue to `mermaid-rendering`, KaTeX to `markdown-editor`,
  the workflow parser to `github-actions-editor`, CSV, notebook and PlantUML CSS to their modules); pages declare
  what they need. Conditional loading is kept: KaTeX only with `.math`; Mermaid only when a Mermaid fence session wrote
  on the page or the page is a Mermaid file/graph (as built in P3b; hand-written `<pre class="mermaid">` HTML is no
  longer drawn).
- `IntelligenceContribution` (window-scoped beans) lets a module register its code intelligence in a window. JSON/YAML
  wiring, the schema UI and `JsonSchemas` leave `ide` this way; likewise `HttpCompletionSource` goes to `http-client`,
  `JShellCompletionSource` to `jshell` and `JdtlsLogExtension` to `java-editor`. `ide` keeps the generic wiring; its
  menu items call module APIs.
- The `.env` and `.gitignore` editors are rewritten onto the public editor API (`CodeFileViewer.extend`,
  `ExtensibleCodeEditor`), not on `CodeView` internals; the API gets the few hooks they need.
- Tests that need every viewer (all-viewers scan, viewer ranking and selection, comment syntax of all viewers) move to
  `ide` tests (a unit scan of `dev.sluide`); highlighting performance and the RSyntax tests stay with their
  highlighters (as built: the tokenizers are internal to their modules). Shared test
  helpers become `testFixtures` of `editor-core` (`Highlighted`, a test registry, `FileViewers` builders) and
  `editor-preview` (`SourceArea`, `KeyPresses`, `MouseEvents`, `ZoomEvents`).

**Dependency rules** (also in [architecture.md](../architecture.md#module-rules)):
- Editors base modules depend only on each other, without cycles, and on foundation modules.
- An editors library may depend on the editors base and foundation modules.
- `simple-editors` and type modules depend only on the editors base, editors libraries and foundation modules, never
  on another type module or on a domain module.
- Domain and feature modules may depend on the editors base, editors libraries and foundation modules (and their own
  family), never on a type module.
- `ide` wires everything.

**Process.** The migration runs in phases with a real-app check after each. Packages that only move code (git mv,
package rename, imports, visibility to public where a move needs it) run verify and review but no mutation run: an
exception to the per-package mutation run of [ADR 0185](0185-mutation-testing-with-pitest.md), for moves only.
Packages that add logic (registries, SPIs, the contribution point, the `.env`/`.gitignore` rewrite) get the full
process.

**Out of scope:** the duplicate YAML/JSON parsing of previews versus `json-yaml` (a note in `docs/ideas/`), the paused
JSON/YAML advanced-feature rounds, splitting non-editor modules, regrouping the domain modules, behaviour changes.

## Interactions
- Highlighters: `SyntaxHighlighter` instances are shared and thread-safe (background and FX highlighting). The
  registry never builds per lookup; tests assert identity with `assertSame`. Non-bean callers (`MarkdownRenderer`,
  `NotebookRenderer`, `ValueViewer`, `TextFormat`, `HttpSyntaxHighlighter`, `ResponsePane`, `DetailViews`) receive the
  registry, or a `(String) -> SyntaxHighlighter?` lookup, from the bean that builds them.
- Fences (as built in P3a): `line` is the 0-based `data-line` of the fence in the whole document (scroll sync,
  `sluide.scrollToLine`); `firstContentLine` (1-based, `line + 2`) shifts error lines; notebooks pass `label`
  "Cell N, line" with cell-relative lines, and "Cell N output, line" for fences in a cell's Markdown output. A view's
  sessions (`FenceSessions`, from `FenceRenderers.sessions(rerender, runLater)`) are created with the view's preview,
  `rerender` is bound when the view attaches, and they close on detach; `rerender` fires only when a block asked since
  the last rerender finished (today's `DiagramRenders` rule, on the FX thread). One session holds the placeholders of
  the page being built (emptied by `insert`/`drawAll`, also when a page fails) and the drawings kept while editing.
  Fence content carries no `data-o` (Read Aloud offsets unchanged). The export makes its own sessions off the FX thread
  and calls `drawAll`, which replaces the placeholders by drawings in both themes; no "Drawing…" note reaches an
  export. The registry takes languages lower case as `fenceLanguage` returns them; renderers carry `@Order`, which
  fixes the order of export problems. Behaviour changes accepted in P3a: Mermaid and PlantUML fences in a notebook's
  Markdown outputs are drawn (PlantUML stayed code before); an export with math and Mermaid loads the offscreen engine
  twice.
- Page frame order (load-bearing): base CSS, then owner CSS; base `preview.js` (sets `window.sluide`), then
  `TextMarks.SCRIPT`, then owner scripts, then the `init` calls. Resource paths are absolute and unique per module
  (`/dev/sluide/editors/<short>/...`), so no classpath collisions; `text-marks.js` stays beside `TextMarks`.
- Amendment 2026-12-10 (AsciiDoc preview, [ADR 0210](0210-asciidoc-engine.md)): a page whose body has the class
  `always-light` stays light in the dark scheme; `sluide.setDark` in `preview.js` leaves such a body light, and its
  preview builds it with `dark` false. The page frame itself is unchanged; no `Preview` member was added.
- Contributions: `CodeIntelligenceWiring` injects `List<IntelligenceContribution>` and calls `contribute` once after
  building the window's `CodeIntelligence` (FX thread); it closes the returned handles in its `close()` before the
  intelligence. All `IntelligenceWindow` functions run on the FX thread. `JsonSchemas` stays a singleton bean (in
  `json-yaml-editor`); its per-window registrations are made and closed by the contribution. `MainWindow` loses the
  `schemaCopyExtension` and `jdtlsLog` lines.
- Files near 600 lines (`MainWindow` 594, `EditorArea` 599, `PreviewFileView` 598, `EpubFileView` 600) must not grow; a
  package that needs a line there splits the file first.

## Frozen API
Later packages use these as built. Each is built first where named and moved by the package named.
```kotlin
// editor-core (built in dev.sluide.fileviewers first, moved by P7)
data class LanguageHighlighter(val ids: Set<String>, val highlighter: SyntaxHighlighter) // ids lower-case; first = canonical
fun interface LanguageHighlighters { fun languages(): List<LanguageHighlighter> }       // one bean per module
class SyntaxHighlighters(sets: List<LanguageHighlighters>) {                              // singleton bean
    fun forLanguage(id: String): SyntaxHighlighter?   // case-insensitive, ids + aliases; same instance every call
    fun fenceLanguage(info: String): String            // today's Highlighters.fenceLanguage
    val ids: Set<String>                               // built in P2a: every id and alias, for diagnostics and tests
}   // duplicate id across or within sets (ids lower-cased first): IllegalStateException naming both owner classes
// Built in P2a: Markdown/MDX resolve fences through an ObjectProvider<SyntaxHighlighters> on the first fence or front
// matter; RSyntaxHighlighter's companion vals became getters so that touching CoreHighlighters first cannot see nulls
// (JVM class-init order).
object CoreHighlighters { val json: SyntaxHighlighter; val yaml: SyntaxHighlighter; /* ... */ }  // one-line RSyntax languages

// editor-preview (built in dev.sluide.previews.preview first, moved by P8: now `dev.sluide.editors.preview`, one flat
// package with TextMarks, DocumentZoom and WebPages; the base resources are in /dev/sluide/editors/preview/)
data class FenceBlock(val language: String, val code: String, val line: Int, val firstContentLine: Int, val label: String)
interface FenceRenderer {                       // Spring bean
    val languages: Set<String>                  // after fenceLanguage(): "mermaid"; "plantuml", "puml"
    fun draws(block: FenceBlock): Boolean = true   // false: highlighted-code fallback (blank PlantUML)
    fun session(rerender: () -> Unit, runLater: (Runnable) -> Unit): FenceSession   // one per view (FX thread);
                                                // the export makes its own off the FX thread
}
interface FenceSession : AutoCloseable {        // close() = today's DiagramRenders.detach
    fun placeholder(block: FenceBlock): String  // HTML written at render time; must pass the safelist
    fun insert(page: org.jsoup.nodes.Element): List<String>   // after sanitising; returns problem messages
    fun assets(): List<PageAsset>               // only asked when the page holds a block of this renderer
    fun drawAll(page: org.jsoup.nodes.Element): List<String>  // built in P3a: export, replaces the placeholders by
                                                // drawings in both themes, blocks, returns problems
}
data class PageAsset(val resource: String /* absolute classpath path */, val kind: Kind, val init: String? = null)
//   Kind = STYLE | SCRIPT; init = call appended after all scripts, e.g. "sluide.renderDiagrams();"
interface MarkdownRendering {                   // bean from markdown-editor
    fun session(rerender: () -> Unit, runLater: (Runnable) -> Unit): MarkdownSession
}
interface MarkdownSession : AutoCloseable {
    fun body(markdown: String, folder: Path, label: String): String   // sanitised HTML incl. fence placeholders
    fun insert(page: org.jsoup.nodes.Element): List<String>
    fun assets(): List<PageAsset>
}

// editor-intelligence (built in dev.sluide.codeintelligence first, moved by P9)
fun interface IntelligenceContribution { fun contribute(window: IntelligenceWindow): AutoCloseable } // @Scope("window") beans
class IntelligenceWindow(
    val intelligence: CodeIntelligence,
    val projectFolder: () -> Path?,                              // any thread (sources run off the FX thread); the rest FX
    val openPaths: () -> List<Path>,
    val open: (Path) -> Unit,
    val viewOf: (Path) -> FileView?,                           // replaces the planned `reload`: JShell completion needs the view
    val addEditorExtension: (CodeEditorExtension) -> Unit,     // collected by the wiring: the window's CodeEditorExtensions is built after it
)
// Built in P4: IntelligenceContributions(contributions, window) runs each contribution once, keeps their extensions in
// order, closes the handles in reverse (all of them, first failure rethrown, the rest suppressed; a failing contribute
// closes what was collected). addEditorExtension after contribute returned throws IllegalStateException. Order between
// contributions: @Order (JdtlsLogContribution 1, JsonYamlContribution 2).

// editor-core (P5)
abstract class CodeFileViewer protected constructor(/* same params */) : ShebangViewer, SourceFileViewer {
    final override val sourceHighlighter: SyntaxHighlighter   // replaces internal `highlighter`
    open val comment: CommentSyntax; open val defaultIndent: IndentStyle   // public read (built in P5a): the
        // all-viewer tests (comment syntax, tab indentation) read them and move to `ide`
    fun nameMatch(file: Path): NameMatch?
    protected open fun extend(editor: ExtensibleCodeEditor): AutoCloseable = AutoCloseable {}
        // built in P5a: called inside open(), before the tab sets the host (editor.host is still NoHost), also for
        // views without a host and confidential content; runs before the window's extensions, its handle closes once on
        // dispose before theirs. A subclass that overrides open() to build another view loses the hook.
}
// FileMatch, NameMatch public; FileViewers reads only public API.
// Built in P3b: PreviewPage.render(body, dark, assets, textMarks, title, extraStyles) and
// PreviewPage.standalone(body, assets, title, styles, script); each asset loads once, a STYLE asset with an init is
// refused, each init gets its own script element, body attributes are carried over; PageAsset.text() reads once and
// inlines a stylesheet's woff fonts. Zoom is described on the body (data-zoom-target/-parts/-click/-fit); preview.js
// gives owner scripts sluide.onThemeChange and sluide.applyZoom. The sanitiser is PreviewHtml.sanitized (preview base),
// shared by Markdown and notebook HTML outputs. FenceSessions.assets() = assets of the sessions that wrote on the last
// finished page. The MarkdownRendering bean is CommonMarkRendering. Owned resources sit in their owners' package folders
// (markdown/{mermaid,math}, markdown/vendor/{mermaid,katex}, plantuml/, table/, notebook/, pem/, image/, workflow/ incl.
// vendor/workflow-parser); fold-tree.css/js stay shared. Accepted behaviour changes: TextMarks runs before KaTeX/Mermaid
// on Markdown pages (the frame order); the HTML export carries only the stylesheets of what it contains.
// Built in P8 (moved): the preview base is `modules/editors/editor-preview`, one flat package `dev.sluide.editors.preview`
// (the former previews.preview, TextMarks, DocumentZoom, WebPages/loadPage); jsoup is an `api` dependency (FenceSession
// and Preview take Elements). Nothing outside the base used its `internal` declarations, so they stay internal
// (HeadingOutline and scrubParserCaches are tested in editor-preview: HeadingOutlineTest, ParserCachesTest, whose
// `parserCacheContents` is a test fixture for the confidential-view test in previews). Tests that use
// type viewers as samples stay in previews (package dev.sluide.previews.preview): DocumentZoomUiTest, ExportUiTest,
// FoldControlsUiTest, PreviewContentViewUiTest, PreviewContextMenuUiTest, PreviewFileViewUiTest,
// PreviewFileViewersTest (its preview-contract tests moved to editor-preview's PreviewContractTest),
// PreviewHighlightUiTest, TableOfContentsUiTest, ZoomUiTest. Test fixtures: SourceArea, KeyPresses, MouseEvents,
// ZoomEvents, FakeFenceRenderer.
// uiTestSplits after P8 (measured): editor-preview's UI tests take 39 s, so it has no split; previews' 153 s stay split by
// `dev.sluide.previews.preview.*`, which now matches the 10 classes that stayed (about 70 s against 85 s for the rest).
// Built in P6 on ExtensibleCodeEditor (defaults for fakes): addToolbarItems(nodes, trailing), selectionProperty,
// isFindMatch(range), textFocusOwnerProperty, hostProperty (follows the view's host until the window's extensions
// extend the editor), savedTextProperty, MASKED overlay class; onTextChanged fires once per change or once per batch
// of changes made together (Replace All), after all are applied. LineEdit is public (`between`). The .env masks and the
// .gitignore dots are built on these through `extend`; .env now shows window toolbar items, opens at a line, and is a
// TextEditableView (other tabs read its unsaved text, as they read the file).
```

## Module API (settled by the pilot P10)
`json-yaml-editor` (`modules/editors/json-yaml-editor`, package `dev.sluide.editors.jsonyaml`, sub-packages `.json`,
`.yaml`, `.sources`, `.schema`) is the first type module; later type modules do the same.
- **Public:** the bean types (the viewers `JsonFileViewer`, `YamlFileViewer`, `Json5FileViewer`, `JsonLinesFileViewer`,
  the contribution `JsonYamlContribution`, the singleton `JsonSchemas`: `ide`'s component scan finds them and `ide`
  imports only the last two); what `ide`'s main code calls (`JsonYamlContribution.schemaUpdates` and
  `forgetSchemaChoices`, `SchemaUpdates`); and the types in those signatures (`SchemaChoices`, `SchemaCopies`). A
  Spring bean needs one public way to be built (`JsonSchemas`' constructor over `ProjectDataStore`); the constructors
  with seams for tests are `internal`. The contribution bean is `@Scope("window")` and carries `@Order`.
- **Internal:** everything else: renderers, trees, parsers, the sources and their helpers, the schema sources, the
  status item, the chooser, the opener, `ProjectSchemaChoices`, `InMemorySchemaChoices`, the format sources, the
  listener counts. Kotlin `internal` is per Gradle module, so sub-packages see each other.
- **Tests:** the module's own tests live in its `src/test` and see `internal`. What the tests of other modules need
  goes through `src/testFixtures`, which sees `internal` of main and exposes it as public factories and getters, like
  editor-core's `CodeViewDriver`: here `SchemaTestRefs`, `testJsonSchemas(...)`, `testInMemorySchemaChoices()`,
  `testProjectSchemaChoices(...)`, `testJsonFormatSource`, `testYamlFormatSource` and the `testChoiceListeners` and
  `testDownloadListeners` getters, for `ide`'s wiring tests. The fixtures need
  `testFixturesImplementation(platform(libs.spring.boot.dependencies))` when a dependency's Jackson comes from the
  BOM, and the `javafx` `configurations` list names `testFixturesImplementation` when they use JavaFX. A type
  module's viewer is never a sample in another module's tests: later modules use a fake or fixture viewer. The one
  exception was a temporary transition edge, `previews` -> `json-yaml-editor` (`testImplementation`, the zoom and
  context menu tests). The `previews` module is gone since the Markdown move (P16): its tests went to the modules of
  the types they open (`image-editor`, `json-yaml-editor`, `html-editor`, `mermaid-editor`, `markdown-editor`) or to
  `editor-preview` on the fixture viewers, and the `uiTestSplits` entry for it is dropped.
- **`ide`:** `implementation(project(":modules:editors:json-yaml-editor"))` for the scan, the window bean and the
  calls above, and `testImplementation(testFixtures(...))` for the wiring tests. It no longer declares the
  foundation modules (`json-yaml`, `json-schema`) that `ide` no longer uses directly; the type module re-exports
  what its public signatures need (`api`). The all-viewers scan excludes beans that are no viewers and need more than
  a viewer's context (`JsonSchemas`). The Main-window wiring tests (`MainWindow*JsonYaml*UiTest`, `CodeMenuUiTest`)
  stay in `ide`.
- **No dependency on `ide`:** a window-scoped bean writes `@Scope("window")` (the constant `WINDOW_SCOPE` is `ide`'s).
  A helper `ide` has and the module needs is first looked for in the editors base (`noticeBanner` is editor-core's
  `banner`, now public, plus a style class). A helper that remains is copied as an `internal` function with a note
  in its KDoc, and is extracted into a foundation module once two modules need it, now or soon. `writeAtomically` is
  past that: it has six copies (`ide`, `local-models`, `encrypted-files`, `barcodes`, `editor-intelligence` and
  `json-yaml-editor`), so its extraction into a foundation module is a follow-up outside this round; `ide`'s original
  names the copies.
- A move also needs: the leaf in `settings.gradle.kts`, a build file with a comment per dependency, the architecture
  rows, the feature pages' module lines, and `.claude/rules/type-editors.md` (shared by all type modules), which names
  the viewer scan.

## Consequences
- More modules in total (about 20 new ones), each small and with one reason to change; finding all the code of a type
  means opening one module.
- Fewer UI tests per module, so a change runs the tests of its own type only, and a mutation run is narrower. The
  `uiTestSplits` of [ADR 0082](0082-split-ui-tests-of-long-modules.md) for `previews` is re-keyed or dropped after
  the move, by measuring.
- What the moves need becomes public: `internal` declarations that another module now uses are decided one by one per
  move. The first type module (`json-yaml-editor`) settled the public/internal pattern: "Module API" above.
- The migration runs in phases, with the old modules (`file-viewers`, `previews`, `code-intelligence`, `editor-area`
  (moved), `java`, `python`, `typescript`, `plantuml`) shrinking until they are removed. Until then today's editor
  family keeps its dependencies (see the transition note in [architecture.md](../architecture.md#module-rules));
  each package that moves code applies the new rules to what it moves.
- The build tooling handles modules at both depths (spotless globs, pitest test package, scripts).
- Added to [../index.md](../index.md).

## Outcome
Implemented in packages P1 to P22 (2026-11-30 to 2026-12-01); the layout is in [architecture.md](../architecture.md).
- **Created** under `modules/editors/`: the base `editor-core`, `editor-preview`, `editor-intelligence` (from
  `code-intelligence`), `editor-area` (moved); the library `mermaid-rendering`; `simple-editors`; the type modules
  `json-yaml-editor`, `xml-editor`, `pem-editor`, `table-editor`, `image-editor`, `html-editor`, `kql-editor`,
  `hcl-editor`, `graphql-editor`, `toml-editor`, `plantuml-editor`, `mermaid-editor`, `markdown-editor`,
  `notebook-editor`, `bicep-editor`, `github-actions-editor`, `java-editor`, `python-editor`, `typescript-editor`.
  Foundation: `java-common` and `login-shell`.
- **Removed:** `file-viewers`, `previews`, `code-intelligence`, `editor-area` (moved), `java` (split into `java-common`
  and `java-editor`), `python`, `typescript`, `plantuml`. The editor family of
  [ADR 0047](0047-module-dependencies-and-shared-modules.md) is now only the domain modules; no transition edge remains.
- **Refined on the way:**
  - The `SyntaxHighlighters` registry has `ids` (every id and alias), and `LanguageHighlighter.ids` are lower-cased
    before the duplicate check ("Frozen API").
  - `IntelligenceWindow` has `viewOf` instead of the planned `reload`, and `addEditorExtension`, which only counts
    while `contribute` runs.
  - The fence API and the page frame are as the "Frozen API" comments record them as built (`FenceSessions`,
    `PageAsset` with `init`, `PreviewPage.render`/`standalone`, `drawAll` for the export).
  - The login shell lookups (`loginShellFinds`, `loginShellPrints`) left `ide` and `java` for the foundation module
    `login-shell`, which `terminal`, `docker`, `java-editor` and others use.
  - Mermaid's export drawing is `MermaidDiagramDrawer` in `mermaid-rendering`; it and the Markdown math typesetter run
    on the base helper `runOffscreen` (`editor-preview`, an offscreen `WebEngine` with a driver script).
  - The fixture viewers (`PreviewOnlyViewer`, `ZoomingPreviewViewer`, `SourceFirstZoomingViewer`,
    `SplitPreviewViewer`) are test fixtures of `editor-preview`; the tests of `editor-area` and others use them instead
    of a type module's viewer.
  - The tests that need every viewer (scan, ranking, comment syntax) are in `ide`; each highlighter's performance test
    is in its own module (`CoreHighlightingPerformanceTest` in `editor-core`, one per custom highlighter).
  - The rule "no type module as a test sample in another module" held at the end: the temporary `previews` ->
    `json-yaml-editor` edge ended with `previews` (see "Module API").
- **Follow-ups** (not done in this round):
  - `writeAtomically` has six copies; extract it into a foundation module:
    [ideas/write-atomically-module.md](../ideas/write-atomically-module.md).
  - The YAML and JSON previews of `json-yaml-editor` parse with SnakeYAML and Jackson, independently of the trees of
    the `json-yaml` library: [ideas/json-yaml-preview-parsing.md](../ideas/json-yaml-preview-parsing.md).
  - `check-unused-imports.sh` counts words in comments as uses, so it misses imports that only a comment mentions.
