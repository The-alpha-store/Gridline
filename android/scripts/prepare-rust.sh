#!/usr/bin/env bash
# Run from the repo root (CI does this before every Rust/Gradle step).
# 1. Fails early, with a clear message, if the engine crates the bridge needs are missing.
# 2. Adds the Android targets to whatever toolchain the repo selects.
#    (android/rust/Cargo.lock is committed, so dependency versions match the engine.)
set -euo pipefail

for p in crates/engine crates/core crates/model Cargo.toml; do
  if [ ! -e "$p" ]; then
    echo "ERROR: '$p' is missing. The engine crates the Android bridge needs must be in crates/ (copied from storytold/gridcraft);"
    echo "       see README.md."
    exit 1
  fi
done

if [ ! -f android/rust/Cargo.lock ] && [ -f Cargo.lock ]; then
  cp Cargo.lock android/rust/Cargo.lock
  echo "Seeded android/rust/Cargo.lock from the root Cargo.lock"
fi

(cd android/rust && rustup target add "$@")
