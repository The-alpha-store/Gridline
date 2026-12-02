# CLAUDE.md — conventions for Claude sessions in this repo

- Product: **Gridline**, an Android spreadsheet app for students, built on the GridCraft Rust engine.
- Read `docs/KICKOFF_PROMPT.md` (plan + working style), `docs/FEASIBILITY.md`, `docs/INKWELL_LESSONS.md`.
- Layout: `crates/` = the 11 upstream GridCraft engine crates the app needs (avoid editing; the rest of upstream was left out on purpose); `android/rust` = UniFFI bridge
  (standalone crate, NOT in the root workspace); `android/app` = Kotlin/Compose app
  (`com.willkez.sheets`); `.github/workflows/android.yml` = CI + release.
- UI never touches the model; all edits go through `MobileSession.execute(commandId, json)`.
- Minimal targeted changes; keep structure; flat UI, few colours; friendly errors only.
- State honestly that code is uncompiled unless CI passed. Zips overwrite the repo: list deletions.
- Keep the licence files; do not use the ArtCraft name/logos.
