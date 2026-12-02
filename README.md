# Gridline (starter)

Android spreadsheet app for students: Kotlin + Jetpack Compose over the GridCraft Rust engine via UniFFI.

## How to start the repo
1. Fork/clone `storytold/gridcraft` (this keeps `crates/`, licences, `Cargo.toml`).
2. Copy this starter's `android/`, `.github/`, `docs/`, `CLAUDE.md` over it (`cp -r`; nothing here overwrites engine code).
3. Fix `android/rust/Cargo.toml` pins (see its comment), push, let CI run.
4. Open a new Claude chat and paste `docs/KICKOFF_PROMPT.md`.

## Structure
```
.github/workflows/android.yml        CI + signed release (generic, renamed Gridline)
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
`android/scripts/prepare-rust.sh` stops with a clear message if `crates/`/`Cargo.toml` are missing, copies the root
`Cargo.lock` to `android/rust/` (same dependency versions as the engine) and adds the Android Rust targets.
`MainActivity` now shows `grid/GridScreen.kt`: a read-only grid filled through `MobileSession.execute("cell.set", …)`
and `grid(…)`, as the step-1 proof that the Rust bridge works on a phone.
