---
paths:
  - "modules/editors/*-editor/src/main/**/*.kt"
  - "modules/editors/simple-editors/src/main/**/*.kt"
---

# The type modules (`modules/editors/*-editor`, `simple-editors`)

Shared by every type module (ADR 0203, "Module API"); module-specific lines are at the end.

- A new Spring bean in `dev.sluide.editors.<short>` is also found by the ide's viewer scan
  (`ide/src/test/.../editors/AllViewers.kt`), which has no beans from other modules: run the `:ide` unit tests
  (`AllViewersTest`) too, and exclude the bean there if it needs one.
- A type module depends only on the editors base, editors libraries and foundation modules, never on another type
  module, a domain module or `ide`. Window beans carry the literal `@Scope("window")` (`WINDOW_SCOPE` is `ide`'s);
  a helper that `ide` has is looked for in the editors base first, and a copy is `internal` with a note in its KDoc.
- Public is only what other modules' main code needs: the bean types, what `ide`'s main code calls, and the types in
  those signatures. Everything else is `internal`; the module's tests see it. What the tests of other modules need
  (`ide`'s wiring tests) goes through `src/testFixtures` as public factories and getters over the internals, never by
  making the internals public. A viewer of a type module is no sample in another module's tests.
- Resource paths are absolute and unique per module (`/dev/sluide/editors/<short>/...`).

## `simple-editors`
- The language viewers (`.languages`) and `EnvFileViewer` are public because they are the bean types (`ide`'s
  all-viewer tests construct them). The rest of `.env` and ignore stays `internal`; the API `ide` uses is
  `IgnoreRuleEffects`, `IgnoreFileEffects` and `IgnoreLineEffect` in the root package.
- Other modules' tests compare their viewers with editor-core's fixture sample viewers (`KotlinSampleViewer`,
  `GroovySampleViewer`, `ShellSampleViewer`, `PythonSampleViewer`), never with these.

## `json-yaml-editor`
- `ide` calls `JsonYamlContribution.schemaUpdates` and `forgetSchemaChoices` and builds `SchemaUpdates` in its tests;
  `JsonSchemas` is a singleton bean that the scan excludes (it needs the project data store). The wiring tests build
  it with `testJsonSchemas(...)` and read the listener counts with `testChoiceListeners`/`testDownloadListeners`.

## `plantuml-editor`
- Markdown and notebooks reach PlantUML only through the `FenceRenderer` registry; the tests of `markdown-editor` and of the notebook use
  editor-preview's `FakeFenceRenderer`, and the tests that need PlantUML inside Markdown or a notebook are in `ide`
  (the fixtures `FakeDrawing` and `fakePlantUmlFenceRenderer`), never the internal engine types.
- The engine (`engine`) is internal; its `GraphvizLocator` asks the login shell through the foundation module
  `login-shell`, not `terminal`.

## `java-editor`
- `ide` calls `OutputIgnoreChecks` (the output-ignore registration) and wires the bean types in `SpringWiringTest`;
  the JDKs and `JavaProjectSettings` are the foundation module `java-common`'s (`JShellWiring` and `jshell` use them),
  and its `testJavaProjectSettings` builds the settings with a synchronous dispatch. The scan excludes the module's
  non-viewer beans (`AllViewers` by package, as for python and typescript).
- jdtls's log (`JdtlsLogExtension`, `JdtlsLogContribution`) lives here with the path rule `isJdtlsLog`; its banner is
  editor-core's `banner(...)`.
