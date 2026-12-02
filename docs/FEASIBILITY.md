# GridCraft -> Android: feasibility (static analysis only, nothing built)

**Verdict: feasible, comparable to Inkwell, but with one big extra: the grid view.**

## Good news
- Pure Rust, no UI dependencies in `crates/engine`; layered (core, numfmt, formula, functions, math,
  model, calc, xlsx, pdf, chart, engine). Same shape as WordCraft, so the UniFFI pattern transfers.
- `Session::execute(id, Json) -> Result<Json>` with command ids (`cell.set`, `selection.set`,
  `range.setValues`, `home.bold`, `insert.chart` …) — exactly what Inkwell's bridge drives.
- Helpers for a viewer: `display::cell_text`, `edit_text`, `range_text`, `stats`;
  `io::open_bytes(name, bytes)`, `io::save_bytes(wb, path)`; xlsx is bytes-only (WASM-safe, so no
  filesystem assumptions); `Session::new_workbook()`, `commands()`.
- MIT OR Apache-2.0.

## Risks / unknowns
1. **No mobile layout** (their ROADMAP lists "Mobile layout" 30–60 h). The egui app is desktop. We build the Compose grid ourselves.
2. **Alpha**: roughly half "ready for real work", ~160–240 h to beta upstream. Expect rough edges and bugs in less-used features.
3. **Rust 1.95 / edition 2024** and git deps pinned in the root `Cargo.toml` (craft-libs). A standalone `android/rust` crate must copy those pins.
4. **Android target never tried**: need `cargo ndk` to pass for aarch64-linux-android (look for crates with C deps: image codecs, zip, pdf fonts).
5. Text measuring: engine AutoFit uses an approximation unless `Session.text_width` is set; fine for v1.
6. Fonts: PDF export and charts need fonts; check how the engine finds them on Android.
7. Binary size: engine + xlsx + pdf + chart will exceed Inkwell's; the same R8/LTO/`opt-level="s"`/arm64-only/legacy-packaging tricks apply.
8. Trademark: ArtCraft name/logos excluded from the licence.

## Rough effort (Inkwell took many iterations; this is honest guesswork)
Bridge + debug build: small. Touch grid + editing: **large**. Charts view: medium. AI layer, onboarding, tour, release CI: small (copy from Inkwell).

## First test (do this before committing to the idea)
In CI: `cd android/rust && cargo ndk -t arm64-v8a build --release`. If it passes, the rest is UI work.
