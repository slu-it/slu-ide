# Maximize images and diagrams

Images and diagrams within a document are shrunk to the text width, and the preview's zoom scales the whole document.
The maximized view shows one of them by itself, with zoom controls of its own. How it works:
[previews.md](previews.md#page-frame-and-page-assets); why:
[ADR 0219](../adr/0219-maximized-figures.md).

## Where
- In the previews of [Markdown](markdown-preview.md) and [AsciiDoc](asciidoc-preview.md) files. Not in notebooks or any
  other preview, and exported HTML has nothing of it.

## The icon
- Pointing at an image or diagram shows a **Maximize** icon at the top right of its visible part, so a tall diagram
  scrolled half out of view still has it. A click opens the maximized view.
- The icon goes when the pointer leaves or the page scrolls.
- Images shown narrower or lower than 48 px at 100% document zoom (icons, badges) have none. Diagrams always have it,
  once they are drawn.
- A linked image keeps its link: a click on the image follows it, a click on the icon maximizes.

## The view
- It fills the preview's side of the view: the right half in Split, everything in Preview. The document beneath keeps
  its zoom and scroll position.
- A figure opens fitted (never enlarged). **100%** is its original size; what is larger than the view scrolls. A click
  switches between Fit and 100%, and dragging pans (a press that moves 4 px or more is a drag, not a click).
- The bar holds the zoom controls with **Fit**, **Copy Image**, **Previous** and **Next** with the counter (`2 / 7`),
  and **Close**. While it is open the preview's document zoom is disabled.
- **Previous** and **Next** go through the figures that are drawn, in document order, and stop at both ends; the next
  one opens fitted. With one figure they are hidden. Images under 48 px are skipped.
- The background is the document's page colour; an AsciiDoc page is always light.
- Links in a drawing open as the document's do, also with a middle click, and so does a link or file dropped onto the
  view. The view stays open.
- Keys: [keyboard-shortcuts.md](keyboard-shortcuts.md#previews).

## Following the document
The view follows edits (with [Live Preview](live-preview.md) or on save) and theme changes, keeping zoom and scroll
position. While a figure cannot be drawn, the view keeps what it showed, and the bar may say why:

- **Does not parse, showing the last drawing**: a diagram with an error, such as one being typed.
- **Not found, showing the last image**: an image that does not load.
- **Showing the last version**: an SVG image or a PlantUML diagram; the view cannot tell a missing file from a diagram
  with an error.

A diagram that is still being drawn keeps the last drawing without a message.

## Closing
**Close** and Escape close the view. It also closes when its figure is no longer in the document, at a jump from the
table of contents in Preview mode, when the preview stops because the page tried to go elsewhere, and with the file's
tab. Switching between Source, Split and Preview, saving and renaming leave it open.

## Copy Image
**Copy Image** (Shortcut+C or Shortcut+Insert) puts the figure on the clipboard:

- diagrams and SVG images as shown, at 200% on the page's background (smaller where 200% would be too large);
- other images (PNG, JPEG, …) at their original size, unchanged.

The bar then says **Copied** or **Not copied:** with the reason. A decrypted file has no Copy Image, as it has no
Export.

Copying a large figure takes seconds and goes on when the view closes. The figure copied last wins, and text copied
in the meantime is replaced once the figure is ready.
