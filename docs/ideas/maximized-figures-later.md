# Idea: Maximized images and diagrams, what was left out

**Status:** idea, collected 2026-12-23 in the round that added the maximized view
([maximized-figures.md](../features/maximized-figures.md), [ADR 0219](../adr/0219-maximized-figures.md)); nothing
decided or built.

- **Notebooks.** Images of cell outputs and Markdown cells have no Maximize icon. Their pages are built by
  `CommonMarkRendering` and the notebook preview, which do not load `FigureAssets`.
- **Exported HTML pages.** An export has no script for it; a page read in a browser would need a view of its own.
- **Whole window and OS full screen.** The view fills only the preview's side; Preview mode makes that as large as the
  file view.
- **Copy Image in the file views** of images, SVG, Mermaid and PlantUML, which zoom in the page and have no such button.
- **A key to open it.** Opening takes the pointer; a key would need a way to choose the figure.
