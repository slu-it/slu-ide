# Named page assets in editor-preview

Not decided. A follow-up of [ADR 0203](../adr/0203-editor-modules-per-file-type.md) ("Module API").

## What exists
Six places name the preview stylesheet as a string, `/dev/sluide/editors/preview/preview.css`: `editor-preview`'s
`PreviewPage` and `OffscreenPage`, and the renderers of `table-editor` (`CsvRenderer`), `xml-editor` (`XmlRenderer`),
`pem-editor` (`PemRenderer`) and `json-yaml-editor` (`JsonRenderer`, `YamlRenderer`). A type module thus knows where
the base module keeps a resource; moving or renaming it breaks them at run time, not at compile time.

## The idea
`editor-preview` offers the stylesheet by name (a `PageAssets.base` or a `PageAsset` constant, as it already has for
fence assets), and the page builders take it from there. The type modules then name no path of the base module's.

## Open
- Whether a test can still see a missing asset: a renderer test would check the page for the stylesheet's text.
- Whether the other shared page assets (the KaTeX and highlighter styles) go the same way in one step.
