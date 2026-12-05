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
      MainActivity.kt App.kt SheetsApp.kt     (navigation, open/save)
      ai/   AiClients.kt GeminiClient.kt      (providers: copied from Inkwell)
      ui/   Pal.kt Tokens.kt SheetKit.kt ColorGrid.kt Coach.kt Welcome.kt
      grid/ EditorModel.kt EditorScreen.kt    (all editor state + UI; edits go through MobileSession.execute)
      data/ Templates.kt                      (student starter workbooks)   ui/Home.kt (Home screen)
docs/ KICKOFF_PROMPT.md FEASIBILITY.md INKWELL_LESSONS.md
```
**Status: nothing compiled yet** (the sandbox has no network for cargo/Gradle); the first CI run is the real test.
Placeholder logo; replace it.

## How the sheet works (v6)
The grid is one Compose `Canvas` (`grid/SheetCanvas.kt`), not a table of widgets. The Rust bridge's `frame(scrollX, scrollY, w, h)`
returns one consistent snapshot per call: the visible window's cells already styled the way the desktop grid styles them
(base style + table style + conditional formats + number format and colour, borders, merges), line sizes, selection,
formula-bar text, status text, undo state, sheet tabs. `grid/EditorModel.kt` runs every engine call on one background
thread, in order, and builds a `Layout` (positions, hit-testing, cell lookup) per frame. Touch map:
- tap selects; tap the selected cell or long-press for a menu; double-tap edits; Enter in the formula bar goes down, the arrow button goes right;
- drag scrolls (with fling), two fingers zoom;
- tap a column/row header to select it, drag across headers to select several, drag a header edge to resize (`home.columnWidth` / `home.rowHeight`);
- drag the corner handles to extend the selection, drag the square handle to AutoFill (`edit.autoFill`);
- long-press a cell and drag to select a range; the address box opens Go To.
Not drawn yet: frozen panes, cell comments, hyperlinks, pictures, charts, shapes.

## How the ribbon works (same idea as InkType)
Gridline does not hand-draw 300 buttons. The Rust bridge asks the engine for Excel's own ribbon tree
(`gridcraft_engine::catalog::CATALOG`: tab, group, label) intersected with the commands the engine really has, and the
Kotlin ribbon (`grid/Ribbon.kt`) draws every tab and group from that list: 7 tabs (Home, Insert, Page Layout, Formulas,
Data, Review, View) plus contextual tabs (Table Design, PivotTable Analyze/Design) that appear when they apply.
Home's Clipboard/Font/Alignment/Number groups are hand-drawn; everything else is generic. Rules:
- A command with no required input runs at once; one with required input opens a generated form (`grid/Panels.kt`,
  parameters parsed from the engine's `params` text in `ui/RibbonModel.kt`); a command whose only input is a choice
  (borders, chart type…) becomes a menu.
- Commands that need a dialog only *ask* for it (`take_ui_requests`); the phone answers `open`, `saveAs`, `insertFunction`
  and tells the user about the rest. Phone-only routes (clipboard, files, zoom, Find) live in `grid/Dispatcher.kt`.
- Hidden for now: Draw, Automate, Developer tabs and Insert > Charts/Sparklines/Illustrations/Text (see `HIDDEN_GROUPS`).
- "Tell me" (magnifier in the top bar) searches every engine command, not just the ribbon's.

## What the CI does first
`android/scripts/prepare-rust.sh` stops with a clear message if `crates/`/`Cargo.toml` are missing and adds the Android
Rust targets. `android/rust/Cargo.lock` is upstream's lock file, so dependency versions match the engine.
Step 1 is confirmed on a phone (engine grid on screen). Steps 2-4 are now written but not yet built:
splash -> onboarding -> **Home** (greeting, search, student templates, recent, New workbook) -> **editor** (green top bar with
save/undo/redo, ribbon tabs File/Home/Insert/Data/View, formula bar, touch grid with selection and typing, status bar with
Sum/Average/Count, bottom quick bar), plus Open/Save (.xlsx, .csv) through the system file picker.
