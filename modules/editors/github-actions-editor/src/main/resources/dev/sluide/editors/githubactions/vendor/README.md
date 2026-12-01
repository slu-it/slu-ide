# Workflow parser (built, not copied)

Used by the workflow graph (ADR 0075), loaded as a page asset by `WebViewWorkflowParser.kt`.

`workflow-parser/workflow-parser.min.js` is built, not copied: GitHub's Actions workflow parser and its dependencies
bundled by esbuild 0.28.2 with our entry, which returns our own JSON. Sources, build (`./build.sh`), version updates
and the JSON contract: `src/main/js/workflow-parser/README.md` in this module. `npm ci` checks each tarball against
the `integrity` hashes in that folder's `package-lock.json`.

Bundle: 278,041 bytes, sha256 `856267e8edeee6092358edbfea3e9ecf3b9a5bb8993a0fc261abb57c5404cf0f`.

| Library | Version | Licence |
|---------|---------|---------|
| [@actions/workflow-parser](https://github.com/actions/languageservices) | 0.3.61 | MIT (`workflow-parser/LICENSE-actions-workflow-parser`) |
| [@actions/expressions](https://github.com/actions/languageservices) | 0.3.61 | MIT (`workflow-parser/LICENSE-actions-expressions`) |
| [yaml](https://eemeli.org/yaml/) | 2.9.1 | ISC (`workflow-parser/LICENSE-yaml`) |
| [cronstrue](https://github.com/bradymholt/cRonstrue) | 2.59.0 | MIT (`workflow-parser/LICENSE-cronstrue`) |
