---
paths:
  - "modules/**/src/main/**/*.kt"
  - "ide/src/main/**/*.kt"
---

# JavaFX listeners and observable values

- JavaFX tells invalidation listeners before change listeners (`subscribe { }` is a change listener): a value other
  code reads when a binding fires (a `@Volatile` mirror for another thread) is updated in an `InvalidationListener`
  registered before that binding, or a listener of the binding can still read the old value.
- A default `ObservableValue` that all implementations of an interface share is a `ConstantValue`/`ConstantBoolean`
  (editor-core), never a top-level `ReadOnly*Wrapper(...).readOnlyProperty`: a shared property keeps every listener,
  and with it every window that subscribed (ADR 0180).
- `requestFocus()` on a node that is not in a scene yet, or hidden, is dropped silently. A `SplitPane` (and other
  skinned containers) put their items into the scene only once skinned, a pulse after the container: wait for the
  node itself (`FocusWhenShown` on that node), not for its container or the view's root (ADR 0192).
- Pages go into a WebView through `WebEngine.loadPage` (`editor-preview`), never `loadContent`, except `loadContent("")`
  resets: `loadContent` shows every emoji as six U+FFFD (ADR 0190).
- A WebView that can get the focus calls `guardCopyKeys()` (`editor-preview`): Ctrl+C with nothing selected ends the
  process (ADR 0017).
- A focused `ListView` consumes Escape (its behavior maps it), so a dialog's Cancel button never sees it: fire Cancel
  from a `KEY_PRESSED` filter on the list (`FxAskClaudeDialogs`). Size a list in a dialog to its rows from a laid-out
  cell's height, not a fixed row height (ADR 0204's chooser showed 2.5 of 3 rows).
- A `MenuItem` or `Button` whose text comes from the user or the project (a test name, a file name) sets
  `isMnemonicParsing = false`: both parse mnemonics by default (a `Label` does not) and drop the first `_` ("Run Test
  ignoredplain" for `ignored_plain`, Rust tests round).
- When the focused node leaves the scene (its tab is covered or replaced), JavaFX does not drop the focus: on the next
  pulse `Scene` focusCleanup moves it to the first focus-traversable node of the window (a toolbar button). Code that
  must not move the focus never changes what the focused side shows (`EditorArea.openFileOnSide`, ADR 0220).
