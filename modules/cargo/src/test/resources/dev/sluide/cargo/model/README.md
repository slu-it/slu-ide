Recorded from the real tool (`cargo 1.100.1 (3acc79c0c 2026-11-05)`, 2026-12-12). Each root folder was replaced by `/work`.

- `ws.json`: `cargo metadata --no-deps --format-version 1` in a two-member workspace (`app` bin `wsapp`, `lib` lib `wslib`).
- `single.json`: the same in one package with a lib, two bins, an example needing a feature, an integration test, a bench and a `build.rs`.
- `rg.json`: the same in `https://github.com/BurntSushi/ripgrep` (`--depth 1`), a workspace of ten members.
- `broken.stderr`: stderr of the same command on a `Cargo.toml` with `[dependencies` unclosed (exit code 101, nothing on stdout).
