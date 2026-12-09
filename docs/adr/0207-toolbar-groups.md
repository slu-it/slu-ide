# 0207. Toolbar groups: one control height, visible feature groups, compact before wrapping

- Status: accepted; amends [0083](0083-zooming-document-previews.md), [0128](0128-read-aloud-in-editors.md), [0135](0135-wrapping-toolbars.md), [0192](0192-pdf-viewer.md), [0206](0206-markdown-editing-helpers.md)
- Date: 2026-12-08

## Context
After the Markdown editing round ([ADR 0206](0206-markdown-editing-helpers.md)) the Markdown toolbar showed what all
~38 toolbars at the top of editor tabs share:
- controls of different heights from group to group: icon buttons were small, Read Aloud's `ComboBox`es tall, and each
  module copied its own padding and font size (`preview-view.css`, `markdown-editing.css`, `speech.css`,
  `zoom-controls.css`, `soft-wrap.css`, ...);
- feature groups that were hard to tell apart (Wrap and TOC, editing, Read Aloud, Export, zoom, the modes);
- Export on the right, where the user wants it with the view's own controls;
- no plan for narrow widths: `WrappingToolbar` ([ADR 0135](0135-wrapping-toolbars.md)) wrapped node by node.

## Decision
- **Feature groups.** `ToolbarGroup` (editor-core, style class `toolbar-group`) is one unit of a `WrappingToolbar`: it
  wraps as a whole. Its nodes are 2 px apart; a `toolbarSubgroup(...)` (an `HBox`, style class `toolbar-subgroup`,
  e.g. the editing group's inline styles, headings, lists, insert) is 6 px from its neighbours, without a divider.
  `leading` and `trailing` take groups and plain nodes; consecutive plain nodes keep the behaviour of ADR 0135 (the
  `hgap` between them, no divider), so a toolbar not yet migrated looks unchanged.
- **Gap and divider.** Two neighbours of a row of which at least one is a group are the styleable `-fx-group-gap`
  (default 16) apart, with a toolbar-owned 1 px `Region` (style class `toolbar-divider`) centred in the gap, 60% of the
  row's height, coloured `-fx-text-base-color` at opacity 0.25, so it follows both themes. There is no divider at a
  row's start or end and none between the leading and the trailing side, whose flexible space parts them; in a
  toolbar with groups the sides are at least the group gap apart. The row layout (`toolbarRows`) returns the dividers'
  places; the toolbar keeps two divider nodes per group, hidden when unused, after `leading` and `trailing` in
  `children`.
- **Two forms.** A group has a full form and optionally a compact one. It puts each into an inner container and shows
  one by toggling only those containers' `visible` and `managed`; the callers keep binding their own nodes'
  (`showOnlyIf`, the zoom hidden in Source). A form without a managed node takes no room and gets no divider. A group
  whose full form has no managed node is a hidden feature: it is never compacted and takes no room in either form, so
  its compact menu does not appear at narrow widths while the feature is hidden. Only the `WrappingToolbar` holding a
  group writes its `compactProperty`; elsewhere a group is full. Both forms stay in the scene, so both widths are
  measured with CSS applied.
- **Narrow: compact first, then wrap.** `toolbarCompaction` (pure, next to `toolbarRows`, ADR 0084) takes the
  available width and, per unit, the full width, the compact width and the rank. While everything does not fit on one
  row, it compacts the groups with a compact form in ascending rank, the groups of one rank together. Only when every
  compactable group is compact do the groups wrap, as whole units, by the rules of ADR 0135. The result depends only on
  the widths, so the layout cannot oscillate; the preferred height for a width uses the same result. The preferred
  width is everything full on one row; the minimum width is the widest unit in its narrowest form. A group wider than
  a row is clipped; nothing is hidden behind a » menu.
- **Ranks** (`ToolbarGroup.Rank`, low compacts first): Read Aloud 10, Markdown editing 20, document zoom 30, mode
  toggles 40; a group without a rank compacts last.
- **Compact forms** (built by the packages that own the groups): Markdown editing becomes one "Format" `MenuButton`
  (inline styles, Heading, lists and quote, insert); Read Aloud keeps Play, Stop and its status and puts language,
  voice and speed into one voice `MenuButton`; document zoom becomes one "100%" `MenuButton` (Zoom In, Zoom Out,
  Actual size, preset levels); the mode toggles become one dropdown, `toggleMenu(toggles)`, which reads the selected
  toggle's text and has one radio item per toggle, following the `ToggleGroup` both ways. `modeGroup(toggles)` builds
  that group; `SourceSplit.modeGroup` offers it for its mode buttons. Compact menus bind to the same properties as the
  full controls, are not focus-traversable and add no accelerators, so no key fires twice. Other groups only wrap.
- **Export in group 1.** Every preview's first group holds Soft Wrap, its own controls and Export, in every mode
  (Export writes the saved text offscreen, ADR 0058). The code view's own row puts Soft Wrap into its first group and
  contributed items after it; a contributed `ToolbarGroup` stays a group.
  Amended by ADR 0209: Export writes the text the preview shows (the saved text while none is shown), not always the
  saved one.
- **One control height.** Every `Button`, `ToggleButton`, `MenuButton`, `SplitMenuButton` (its style class is only
  `split-menu-button`; its label and arrow carry its padding), `ComboBox` (`.combo-box-base`) and `TextField`
  inside a `WrappingToolbar` is 24 px high: the toolbar's user-agent stylesheet (`wrapping-toolbar.css`, which JavaFX
  applies to the toolbar and its whole subtree) sets `-fx-min-height`, `-fx-pref-height` and `-fx-max-height` to 24 and
  the font size to 0.9em, the toolbar itself takes the system font (`-fx-font-family: "System"`, so its controls and
  their menus do not inherit an editor view's monospace font), and for the three button kinds the shared look the
  modules copied (padding `2 10`, square corners, icons in `-fx-text-base-color`, a `MenuButton`'s label and arrow
  without vertical padding). Author
  stylesheets (the modules', the scene's) win over a user-agent stylesheet property by property, so a module that
  still sets padding or font changes neither height: min, preferred and maximum height are all fixed and no module sets
  them. Module stylesheets never set these heights; this, not an extra resize in the layout, keeps the height robust,
  and a test lays out every control kind under an author stylesheet with padding `6 10`. The copied rules are gone
  from editor-core's `view-toolbar.css` and `zoom-controls.css` (and `soft-wrap.css` is deleted), and the toolbars of
  every module have dropped their copies too.
- **A group's width does not depend on changing text.** Compaction reads each form's preferred width, so a status or
  counter whose text changes while the toolbar is shown (Read Aloud's "Sentence 12 of 140", an error message) would flip
  groups between full and compact and back as it changes. A text whose values are all known (the zoom level) is fixed
  at its widest value: min = pref = max. A text that can be longer (a status, an error) gets the width of its widest
  regular value (Read Aloud: "Sentence 999 of 999", in both forms and in the tab's trailing side), `minWidth` 0, an
  ellipsis, and the full text in a tooltip.

  Both are done by editor-core's `Labeled.fixedWidth(widest, vararg more)` and `Labeled.cutAtWidth(widest, vararg more)`
  (`ToolbarLabels.kt`), which replace the copies the modules had built, which disagreed on what they counted. They
  measure the widest value as the control draws it: its font, insets, graphic and graphic-text gap, for a `MenuButton`
  or `SplitMenuButton` the padding of the skin's label and the arrow button read from the skin, plus 1 px for snapping
  to the render scale; they follow each of these as CSS changes it (a padding-only pseudo-class leaves the font alone,
  an icon's size is final only after its CSS; the arrow inside the arrow button gets its padding after the arrow button
  does, so that padding is followed too, and the width is final before the first layout instead of one pass late,
  which drew `16...` for one frame). They turn mnemonic parsing off on the control and a menu button's items,
  since an underscore (`JAVA_HOME`) was measured but not drawn. `cutAtWidth`'s tooltip is bound to the text and set only
  while the text is not empty; `textTooltip = false` leaves the tooltip to the caller. Tests find a toolbar's groups and
  the drawn text with editor-core's test fixtures (`groupNodes`, `groupContents`, `toolbar`, `drawnText`, `widthsWith`).

Rejected:
- a » overflow menu by priority, as JavaFX's `ToolBar` has: it hides controls behind a click (as ADR 0135 rejected);
- compacting all groups at once: one narrow step would change the whole toolbar, though compacting the cheapest group
  often suffices;
- wrapping only: at about 650 px the Markdown toolbar took three rows of full-size controls.

## Consequences
- All toolbars at the top of editor tabs move to groups, module by module; until a module's change lands its toolbar
  looks as before, apart from the shared height and look.
- Tests that read a code view row's `leading` find Soft Wrap inside its first `ToolbarGroup`, not as the first node.
- How wide each form is depends on the fonts, so macOS compacts at other widths than Linux; 24 px with macOS's system
  font is checked there.
- Compact forms for image and game zoom and the database bars are open: [toolbar-groups-later.md](../ideas/toolbar-groups-later.md).
