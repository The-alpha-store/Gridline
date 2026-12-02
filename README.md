# Gridline (starter)

Android spreadsheet app for students: Kotlin + Jetpack Compose over the GridCraft Rust engine via UniFFI.

## What is in this repo
A slim project: the Android app plus only the GridCraft engine crates it needs (11 of the upstream workspace's crates:
core, numfmt, formula, functions, math, model, calc, xlsx, chart, pdf, engine). The desktop app, egui UI, MCP server,
CLI, web app, packaging and upstream CI are left out. Licences and attribution (`LICENSE-*`, `NOTICE`, `ATTRIBUTION.md`)
are kept because the engine code is MIT OR Apache-2.0.

## How to build
Push to `main`, or open **Actions -> Gridline Android CI -> Run workflow** (`debug`) and download the
`Gridline-Debug-ARM64` artifact. Tag `vX.Y.Z` for a signed release (needs the four signing secrets).
Rust bridge tests: `cd android/rust && cargo test`.

## Structure
```
.github/workflows/android.yml        CI + signed release
Cargo.toml  crates/                  slimmed workspace: the engine crates only (upstream code, avoid editing)
android/
  build.gradle.kts settings.gradle.kts gradle.properties keystore.properties.example
  rust/                               UniFFI bridge (standalone crate)
    Cargo.toml uniffi.toml src/lib.rs src/bin/uniffi-bindgen.rs
  app/
    build.gradle.kts proguard-rules.pro
    src/main/AndroidManifest.xml  res/{values,values-v31,xml,drawable,mipmap-anydpi-v26}
    src/main/kotlin/com/willkez/sheets/
      MainActivity.kt SheetsApp.kt           (stubs)
      ai/   AiClients.kt GeminiClient.kt      (providers: copied from Inkwell)
      ui/   Pal.kt Tokens.kt SheetKit.kt ColorGrid.kt Coach.kt Welcome.kt
      grid/ (TODO: GridScreen)   data/ (TODO: document store)
docs/ KICKOFF_PROMPT.md FEASIBILITY.md INKWELL_LESSONS.md
```
**Status: nothing compiled yet** (the sandbox has no network for cargo/Gradle); the first CI run is the real test.
Placeholder logo; replace it.

## What the CI does first
`android/scripts/prepare-rust.sh` stops with a clear message if `crates/`/`Cargo.toml` are missing and adds the Android
Rust targets. `android/rust/Cargo.lock` is upstream's lock file, so dependency versions match the engine.
`MainActivity` now shows `grid/GridScreen.kt`: a read-only grid filled through `MobileSession.execute("cell.set", …)`
and `grid(…)`, as the step-1 proof that the Rust bridge works on a phone.
