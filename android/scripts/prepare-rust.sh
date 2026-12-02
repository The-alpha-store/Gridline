#!/usr/bin/env bash
# Run from the repo root (CI does this before every Rust/Gradle step).
# 1. Fails early, with a clear message, if the GridCraft engine is not next to android/.
# 2. Seeds android/rust/Cargo.lock from the engine's root Cargo.lock so the standalone bridge crate
#    builds with the SAME dependency versions as the engine (it is not in the root workspace).
# 3. Adds the Android targets to whatever toolchain the repo selects (a root rust-toolchain.toml wins
#    over the toolchain CI installed, and would otherwise lack the Android targets).
set -euo pipefail

for p in crates/engine crates/core crates/model Cargo.toml; do
  if [ ! -e "$p" ]; then
    echo "ERROR: '$p' is missing. This repo must be a fork of storytold/gridcraft with the starter's"
    echo "       android/, .github/, docs/ and CLAUDE.md copied over it (see README.md, 'How to start')."
    exit 1
  fi
done

if [ ! -f android/rust/Cargo.lock ] && [ -f Cargo.lock ]; then
  cp Cargo.lock android/rust/Cargo.lock
  echo "Seeded android/rust/Cargo.lock from the root Cargo.lock"
fi

if grep -q "COPY the whole \[patch" android/rust/Cargo.toml && grep -q "^\[patch" Cargo.toml; then
  echo "WARNING: the root Cargo.toml has [patch.*] sections. Copy them into android/rust/Cargo.toml"
  echo "         (a standalone crate does not inherit them) if the build cannot find a crate."
fi

(cd android/rust && rustup target add "$@")
