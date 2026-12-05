# third-party

Generated Rust sources. Do not edit by hand.

Every dependency in `rust/Cargo.lock` (crates.io packages and the pinned
Symphonia git revision) is vendored here so the project builds fully
offline. Refresh it with `scripts/update-thirdparty.sh` (needs network)
after a dependency version or git revision changes, then commit the result.
