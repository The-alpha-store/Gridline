# Paste this into a new Claude chat (attach the repo zip, or the repo is already in the session)

You are continuing a project. I previously built **Inkwell**, an Android word processor (Kotlin +
Jetpack Compose over a Rust engine via UniFFI), from the open-source engine `storytold/wordcraft`.
Now I want the same thing for spreadsheets, from `storytold/gridcraft`. Working title: **Gridline**
(`com.willkez.sheets`). This repo is the starter: GridCraft engine + an `android/` folder copied
and adapted from Inkwell. **Nothing in it has ever been compiled.** Read `CLAUDE.md`,
`docs/FEASIBILITY.md` and `docs/INKWELL_LESSONS.md` first, then do the plan below.

## Product direction (decided, do not drift)
- Audience: students. Simple, clean, attractive. **Few difficult features.** The main features
  (type in cells, formulas, copy/paste, select, format, sort, charts, open/save xlsx+csv, export)
  must work seamlessly and perfectly before anything else is added.
- Few colours in the app chrome, flat (no gradients). Colour choices belong to the *sheet*, not the app.
- First launch: splash -> 4-page onboarding -> blank workbook with a live coach tour on the real buttons.
- Hide anything a student will not use (pivot tables, macros/scripts, solver, data model…) with a
  `HIDDEN` set, do not delete engine code.

## Architecture (the pattern that worked in Inkwell — keep it)
1. Kotlin UI **never touches the workbook model**. One `MobileSession` (UniFFI object) in Rust;
   everything goes through `execute(commandId, jsonParams)` plus small read-only views
   (`grid(window)`, `editText`, `rangeText`, `openBytes`, `saveBytes`).
2. A command catalogue from the engine defines the ribbon/toolbar. Ribbon is data-driven and
   filtered by a `HIDDEN` set.
3. AI assistant = provider layer (`ai/AiClients.kt`, `GeminiClient.kt`: Gemini, OpenAI-compatible
   incl. DeepSeek/Groq/Mistral/OpenRouter/custom, Anthropic; SSE with retry only before first chunk;
   `friendly()` errors) + a **capabilities manifest** telling the model what the editor can and
   cannot do + the engine command list. The model answers with Markdown plus directives
   `::: do <commandId> {json}` that are executed as engine commands. One generation = one Undo.
4. Errors shown to users are friendly sentences, never raw JSON.

## What is missing in GridCraft (you must build it)
- **No touch grid.** The engine has no layout/hit-test for mobile. Build `GridScreen` in Compose:
  Canvas or LazyLayout showing a window of cells from `MobileSession.grid(row0,col0,rows,cols)`,
  fixed header row/col, column widths, selection rectangle + fill handle, tap/long-press/drag,
  formula bar (`editText`), on-screen keyboard entry, pinch zoom. Estimate: the biggest item.
- Chart rendering: engine has `gridcraft-chart`; find what it outputs (SVG/paths?) and display it.
- Clipboard (`rangeText` out, paste via `range.setValues` or the engine's paste command).
- Storage: Storage Access Framework open/save (copy `data/DocumentStore` idea from Inkwell).

## Step plan (do in order; ask me to paste CI logs after each)
0. **Make the Rust bridge build.** Fix `android/rust/Cargo.toml` (copy the git/patch pins from the
   root `Cargo.toml`; Rust >= 1.95), `cargo check` the stub `lib.rs` against the real engine API
   (it was written from reading source). Run `cargo ndk -t arm64-v8a build` in CI.
1. Get the **debug APK to build** in GitHub Actions (`.github/workflows/android.yml`; secrets not needed yet).
   Show a hard-coded grid from Rust on screen.
2. Core editing: select, type, formula bar, copy/paste, undo/redo, bold/number-format/colour, insert/delete row/col, sort.
3. Splash, onboarding, CoachTour, Home screen with student templates (Budget, Gradebook, Timetable,
   Study planner, Group expenses, Blank), settings, dark mode.
4. Open/save/export (xlsx, csv, pdf), "Open with" intent filter.
5. Charts (simple: column, line, pie), then AI assistant.
6. Release pipeline: R8 + size settings, signed APK/AAB, `Gridline-<ver>.apk`, `SHA256SUMS.txt`, notes.

## How I like to work
- Start each reply with one sentence saying what you are about to do.
- Make **minimal, targeted changes that keep the structure**. Do not rewrite working files.
- After changes give me a rebuilt zip and say plainly that **nothing is compiled** unless CI proved it.
- I copy zips over my repo, so **deleting files does not propagate**: list any old files I must delete.
- I paste CI logs/screenshots; fix from those. Don't guess when a log is available.
- Release notes: Markdown file I can attach. Versions: 1.0.0, 1.1.0, 1.2.0… keep the series going and update notes each release.
- Be honest about what is unverified. Never claim it works on a phone until I confirm.

## Rules about the upstream code
- GridCraft is MIT OR Apache-2.0: keep licence files and attribution. The "ArtCraft" name and logos
  are trademarks and are **not** licensed: use our own name and logo.
- Keep the UniFFI crate **outside** the root Cargo workspace (UniFFI is MPL-2.0; workspace forbids `unsafe`).
- Prefer adding `android/` code over editing `crates/`; if an engine change is needed, keep it small.
