# 0219. Images and diagrams of a preview, maximized

- Status: accepted; amends [0033](0033-zooming-images-and-diagrams.md) and
  [0083](0083-zooming-document-previews.md) (an image or diagram within a document zooms with Fit too, in a view of its
  own); see [0050](0050-focus-when-a-file-tab-is-shown.md), [0203](0203-editor-modules-per-file-type.md),
  [0207](0207-toolbar-groups.md), [0209](0209-live-preview.md)
- Date: 2026-12-23

## Context
Images and diagrams within a document (Markdown, AsciiDoc) are shrunk to the text width, and only the whole document
zooms (`WebView.zoom`, ADR 0083). A large diagram is unreadable there. The zoom with Fit (ADR 0033) existed only for files
that are one image or diagram. The user wants a small icon on the hovered image or diagram that opens it in a view with
the zoom controls, following the document while it is edited.

## Decision
- **Figures describe themselves.** A figure is an image or diagram of a page: every `<img>`, and every block with
  `data-figure` (the selector of its drawing), `data-figure-failed` and `data-source`, as `data-zoom-*` describes a zoom
  (ADR 0203). The shared script `figures.js` knows no diagram language, and a preview takes part by
  `Preview.maximizesFigures` and by loading `FigureAssets.all`.
- **The icon is outside the body**, a child of `<html>`: `sluide.morph` and `sluide.swap` (ADR 0209) replace the body's
  content and never touch it. There is one, moved to the figure under the pointer.
- **A second web view over the document's** (`FigureView`, opened and closed by `FigureLink`), filling the preview's
  side, under the notice of a stopped preview. Its page is an empty frame that shows one figure at a time through
  `sluide.swap`, in the document's page colours, with the in-page zoom of ADR 0033 and its own bar. The document's zoom,
  scroll position and scroll sync stay as they are beneath. Rejected:
  - an overlay within the document's page: `WebView.zoom` would scale it with the document, updates replace the body it
    would be in, and the document's stylesheets would apply to it;
  - a window of its own: it would have to follow the file view through tabs, moves and closing, for no gain over the
    preview's side, which Preview mode makes as large as the view.
- **One figure at a time**, never several in the page: a drawing's html brings page-wide `<style>` rules.
- **No script of a figure runs.** The frame's own scripts run first and then add a `script-src 'none'` policy to the
  page, since a drawing's handlers (`onclick`, `onerror`) would run after a swap. If something in a drawing still takes
  the page elsewhere (`<meta http-equiv="refresh">`), the view closes and opens nothing.
- **Links and drops never navigate the frame.** WebKit follows a link at a middle click, and goes to a dropped address,
  without a click event. The page turns the first into a click, and the view takes the second from the drag itself; both
  go to the owner and the figure stays. The document instead takes any navigation within 2 seconds of the user's input
  for the user's; here nearly every figure opens right after a key or click, so a `<meta http-equiv="refresh">` in it
  would pass as one. As in the document, WebKit takes only a drag with an address: a file without a `file:` URL and
  plain text are refused. JavaFX's `WebView` keeps the content of the first drag from outside and takes later ones for
  it, so the view reads each drop itself and none reaches WebKit.
- **100% is what a copy of it is drawn from.** An SVG image with only a view box has no natural size to WebKit, which
  answers with the width of what is around the `<img>`. `figure-view.js` loads each image first in an `<iframe>` without
  a size, where WebKit answers with the view box once the frame is laid out (which it forces first), as in the unsized
  view `FigureRasterizer` uses for the copy, and hands preview.js that size. So the swapped image has its size before it
  is painted, and the shown figure stays until the next one has loaded; until then a copy is of the shown one, and a
  change of the next one leaves it opening fitted.
- **It follows the document** by what the page lists after every load, update, theme change and `figuresChanged`:
  `followFigure` finds the figure again, and if there is none the view closes. Its id (a hash of its source) alone does
  not tell: a copied diagram has its original's, and AsciiDoc's missing and remote images, which lose their source, all
  have the same. So what changed counts first, which is what is left without the figures that are the same at the start
  and at the end of both lists:
  1. a figure in the unchanged start or end stays that figure;
  2. else it is the nearest with its id within the changed middle;
  3. else, being edited, the one at the same place in the changed middle, if that has it;
  4. else, being removed, the nearest with its id anywhere.

  A drawn figure is asked for every time and swapped if its html, kind or colours differ, keeping
  zoom and scroll position: id, state and colours alone would keep a Mermaid diagram's old colours, as it is drawn again
  some time after a theme change without being pending. A figure that is not drawn at the moment (being drawn, failed,
  hidden) keeps what shows; a failed one adds a message to the bar. Changes less than 100 ms apart are gathered into
  one.
- **An index lives one FX turn.** The page changes between turns, so the click's index is resolved within the call, and
  a step asks for the list again first.
- **Focus** (ADR 0050): opening takes it; closing gives it to the document only if the view had it, so that typing in
  the source in Split goes on through updates and a view that closes by itself. While it is open the covered document
  cannot be reached with Tab: its keys would zoom and scroll what nobody sees, and Escape would not close the view.
- **Every scroll paints the whole page.** JavaFX moves what is painted and paints only what comes into view, but
  `WebPage.scroll` leaves out a corner if the page goes down and sideways at once: a diagonal drag left a rectangle as
  large as its last step, bottom left or right. It paints everything if the web view's `pageFill` is not opaque, so the
  view's is one step below; the page paints its own colour over it. At 1600 x 1000 with a drawing of 1600 nodes, drawn
  in software, that takes the render thread 14 ms a frame instead of 5, still 60 frames a second; an image costs no
  more. WebKit's mouse and wheel events then paint everything too, so each move of the pointer over the figure does: the
  same 14 ms a frame over that drawing, where an opaque fill paints nothing, also at 60 frames a second.
- **The copy keys never reach WebKit.** Its own copy (Shortcut+C, and with Insert) ends the whole process if nothing is
  selected: a failed assertion in the native library, no exception (seen on Linux; macOS is untested). Nothing can be
  selected in the view, so it takes both keys, with Control and with Command, also where it offers no copy because the
  content is confidential.
- **The figure copied last stays on the clipboard.** Copying a large one takes seconds and goes on when its view closes,
  so a copy from another view can end before it. The copies of all views are numbered, and one that ends after a later
  one has succeeded is dropped without a message. Only figures: text copied meanwhile is still replaced.
- **A double-click on the icon is a click.** The view opens under the pointer at the first click, so it ignores the
  presses that belong to the same click series; the second one would leave Fit, or hit Close.

## Consequences
- Two web views while a figure is maximized; the second one is emptied and dropped on close.
- The document's zoom controls are disabled meanwhile: they would zoom the page that cannot be seen.
- An owner of a new kind of diagram marks its blocks and, if it draws them later, calls `sluide.figuresChanged`.
- `followFigure` can only go by the ids, which leaves cases where it picks another figure:
  - One edited in the same update that inserts one before it is taken for its predecessor.
  - A fence opened above the shown figure takes in the rest of the document until it is closed. The view then stays with
    the new diagram if the shown figure came right after it, and else closes.
  - A copy of the shown figure pasted above it is taken for it, so the view follows an edit of the copy.
  - An image whose source is deleted character by character beside one without a source leaves the view with that one.
- For an SVG image the page does not tell a missing file from a diagram that does not parse (PlantUML draws `<img>`s), so
  the bar says only that it shows the last version.
- What stays open, such as notebooks, exported pages and full screen:
  [maximized-figures-later.md](../ideas/maximized-figures-later.md).
