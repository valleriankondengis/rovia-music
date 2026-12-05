#!/usr/bin/env bash
set -euo pipefail

# Populates rust/third-party with every Rust dependency in rust/Cargo.lock
# (crates.io packages and the pinned Symphonia git revision) so the project
# builds fully offline. This is the one step that needs network access.
# Run it only after a dependency version or git revision changes, then
# commit the result. Run from the MSYS2 UCRT64 terminal, like build-rust.sh.

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

if ! command -v cargo >/dev/null 2>&1; then
    printf '%s\n' "Cargo is required. Install the stable Rust toolchain first."
    exit 1
fi

# cargo vendor needs the network even if the shell exports CARGO_NET_OFFLINE.
export CARGO_NET_OFFLINE=false

VENDOR_OUTPUT="$(mktemp)"
trap 'rm -f "$VENDOR_OUTPUT"' EXIT

printf '%s\n' "Vendoring Rust dependencies into rust/third-party..."
# cargo vendor must run inside rust/: the workspace Cargo.toml lives there,
# and the vendor directory is relative to it. It fetches from the original
# sources and ignores the source replacement, so no workaround is needed.
(
    cd rust
    cargo vendor third-party > "$VENDOR_OUTPUT"
)

# The config is whatever cargo vendor just printed, so it always matches
# the vendored sources (including the pinned Symphonia git revision).
mkdir -p .cargo
# cargo vendor prints the config to stdout (progress goes to stderr).
# The build script runs from the repo root, so the config lives at the
# root too; only the directory path needs rewriting (rust/ -> root).
sed 's|^directory = "third-party"$|directory = "rust/third-party"|' "$VENDOR_OUTPUT" > .cargo/config.toml
if ! grep -q "vendored-sources" .cargo/config.toml; then
    printf '%s\n' "cargo vendor did not print the expected config; .cargo/config.toml was not updated."
    exit 1
fi

# A short note inside the generated directory so nobody edits it by hand.
{
    printf '%s\n' "# third-party"
    printf '%s\n' ""
    printf '%s\n' "Generated Rust sources. Do not edit by hand."
    printf '%s\n' ""
    printf '%s\n' "Every dependency in \`rust/Cargo.lock\` (crates.io packages and the pinned"
    printf '%s\n' "Symphonia git revision) is vendored here so the project builds fully"
    printf '%s\n' "offline. Refresh it with \`scripts/update-thirdparty.sh\` (needs network)"
    printf '%s\n' "after a dependency version or git revision changes, then commit the result."
} > rust/third-party/README.md

printf '%s\n' "Vendored $(find rust/third-party -mindepth 1 -maxdepth 1 -type d | wc -l) crates into rust/third-party."
printf '%s\n' "Review the diff, then commit it: the directory is intentionally tracked."
