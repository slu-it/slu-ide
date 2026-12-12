# Rust: left for later

Explored or asked for during the Rust round ([ADR 0215](../adr/0215-rust-via-rust-analyzer.md)), not built.

- **Inlay hints:** rust-analyzer offers types, parameter names and chaining hints (`textDocument/inlayHint`, and it
  sends `workspace/inlayHint/refresh`); the editor has no inline hints yet.
- **Detached files:** `.rs` files outside a Cargo package (a script, an example) could be served when listed in
  `initializationOptions.detachedFiles`; that needs a restart per new file, and the spike saw a detached file without
  the option get nothing. Today the gate serves none.
- **Cargo.toml help:** completion and validation of manifest keys from a schema (SchemaStore's `cargo.json`) through
  the JSON/TOML schema support. crates.io hints on open: today they come only from Check Crate Versions (ADR 0216);
  showing them when a manifest opens needs a network call per crate and a decision like ADR 0200.
- **Run and Test from the gutter:** rust-analyzer's `experimental/runnables` gives `cargo run`/`cargo test` targets per
  `main` and `#[test]`; a gutter icon could run them in a terminal tab (an explicit click, no trust question).
- **Expand macro:** `rust-analyzer/expandMacro` shows a macro's expansion; a read-only popup or tab.
- **rustfmt through the server:** rust-analyzer formats with the toolchain's rustfmt (`textDocument/formatting`);
  Reformat could use it for Rust.
- **Other registries:** library code knows crates.io's registry folders and git checkouts; crates of alternative
  registries (`registries` in `.cargo/config.toml`) open as project files would.
- **Status per folder:** rust-analyzer's status is per server; a per-workspace status would need its progress tokens
  mapped to folders, which it does not name.
