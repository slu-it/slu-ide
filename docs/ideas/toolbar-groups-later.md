# Idea: Toolbar groups left for later

**Status:** idea, collected 2026-12-08 in the round "Toolbar groups" ([ADR 0207](../adr/0207-toolbar-groups.md),
[ui-conventions.md](../ui-conventions.md) "Toolbars above views"); nothing decided or built. In that round only Read
Aloud, Markdown editing, document zoom and the mode toggles got compact forms; every other group only wraps.

## Compact forms
- **Image zoom** (the image view, SVG and diagram previews: zoom out, level, zoom in, 100%, Fit). The same "100%"
  `MenuButton` as document zoom would fit, with Fit as an item; Fit is used often, so it may have to stay a button.
- **Game zoom** (`GameZoomControls`, nine games): one group without a compact form today. A zoom menu like the
  document zoom's, with the fitted size as its first item.
- **Database bars** (the console's toolbar, the result's paging bar): Run, Stop, the transaction controls and paging
  are each a group. A compact form would have to keep Run and Stop as buttons, since they are the most used.
- **PDF zoom** (`PdfZoom`, its own controls) has no compact form yet; the ebook reader's zoom has the document zoom's.

## Other
- **Ranks for the remaining groups.** Only four ranks exist; a toolbar with two compactable groups of one rank
  compacts both at once. A finer order (by width saved, by use) has not been needed yet.
- **Divider colour.** The divider is `-fx-text-base-color` at opacity 0.25 in both themes; a theme-specific colour if
  it is too faint in dark or too strong in light on macOS.
- **Bars outside editor tabs** (Docker logs' `ToolBar` with its » overflow, the Codecs and Converting `FlowPane`
  option rows, tool windows) are outside ADR 0207 and keep their own heights.
