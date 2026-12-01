# Bundled libraries

Used by the Mermaid, Markdown, Bicep and workflow previews (ADR 0017), loaded as a page asset by `MermaidAssets.kt`
(package `dev.sluide.editors.mermaidrendering`). Downloaded from the npm registry; the tarball's `integrity` was
checked before unpacking. Only the file listed is kept.

| Library | Version | Licence | Files | Tarball integrity |
|---------|---------|---------|-------|-------------------|
| [Mermaid](https://mermaid.js.org) | 11.17.2 | MIT (`mermaid/LICENSE`) | `dist/mermaid.min.js` | `sha512-V6K3C8EBdEsPFZXSKMJe6ppQOENxuHARr9GvHX4hh47lAbhMRD9qf4oEK7LoaRQxULMa80/qt5gHO73aCleBBg==` |

To update: download `https://registry.npmjs.org/mermaid/-/mermaid-<version>.tgz`, compare its sha512 (base64) with
`dist.integrity` from `https://registry.npmjs.org/mermaid`, copy the file above, update this table.
