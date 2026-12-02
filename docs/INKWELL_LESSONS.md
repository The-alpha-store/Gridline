# What was learned building Inkwell (apply to Gridline)

## Build / CI
- Gradle drives Rust: tasks `cargoNdk` (cargo-ndk, arm64-v8a, + x86_64 in debug) and `uniffiBindgen`
  (`cargo run --bin uniffi-bindgen -- generate --library … --config uniffi.toml`) run automatically.
- NDK `27.2.12479018`, Java 17, Gradle 8.10.2. Workflow jobs: preflight, rust-tests, debug, release, publish.
- Release only on `v*` tags / manual dispatch. Secrets (plain names): `KEYSTORE_BASE64`,
  `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`. Version name from the tag, versionCode = run number.
- Output names `Gridline-<ver>.apk/.aab` + `SHA256SUMS.txt`; GitHub release body = `RELEASE_NOTES.md`
  (publish job needs a sparse checkout of that file or `body_path` is empty).
- Cargo profile: `strip = "debuginfo"`, never `"symbols"` (uniffi-bindgen needs the symbol table).
- Keep the UniFFI crate standalone (`[workspace]` in its Cargo.toml).

## Size (release == debug size was a real bug)
- `isMinifyEnabled` + `isShrinkResources`, ProGuard extras (5 passes, `-allowaccessmodification`,
  `-repackageclasses ''`, strip Log v/d and Kotlin Intrinsics).
- `jniLibs.useLegacyPackaging = true` so the .so is compressed in the APK; arm64 only in release;
  `resourceConfigurations += "en"`; bundle splits; packaging excludes.

## UI
- Tokens in `Pal.kt`/`Tokens.kt`; one `SheetKit` (AppSheet, PrimaryButton, SecondaryButton).
- Flat chrome, few colours. A 12-colour palette + recent + custom, not a huge grid.
- Raw JSON must never reach a dialog: map engine errors to a sentence in one `showResult`.
- A command that needs a parameter (e.g. a name) needs its own small dialog; otherwise "bad parameters".
- Onboarding: prefs "settings" keys `onboarded`, `tour_done`; Splash on cold start only;
  `CoachTour` = dim layer with a hole + pulsing ring over real buttons tagged with `coachTarget("key")`;
  first step is "try it" and advances when the user edits.
- Hide features with a `HIDDEN` set ("Tab:id") instead of deleting.

## Working with the user
- They test on a phone via CI APKs and paste logs/screenshots. Screenshots may be from an OLD build; check the build number.
- Nothing is compiled in the sandbox (no network for Gradle/cargo). Say so every time.
- Zips are copied over the repo: deletions never propagate, so list files to delete.
