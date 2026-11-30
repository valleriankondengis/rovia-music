//! Reads the Symphonia version from the workspace Cargo.lock and exposes it
//! as the ROVIA_SYMPHONIA_VERSION compile-time environment variable, so the
//! displayed decoder version always matches the pinned Git revision.

use std::env;
use std::fs;
use std::path::PathBuf;

fn symphonia_version(lock: &str) -> Option<String> {
    let mut in_symphonia = false;
    for line in lock.lines() {
        let line = line.trim();
        if line == "[[package]]" {
            in_symphonia = false;
            continue;
        }
        if line == "name = \"symphonia\"" {
            in_symphonia = true;
            continue;
        }
        if in_symphonia {
            if let Some(version) = line.strip_prefix("version = ") {
                return Some(version.trim_matches('"').to_string());
            }
        }
    }
    None
}

fn main() {
    let manifest_dir = PathBuf::from(env::var("CARGO_MANIFEST_DIR").unwrap());
    let lock_path = manifest_dir.join("../Cargo.lock");
    println!("cargo:rerun-if-changed={}", lock_path.display());
    let version = fs::read_to_string(&lock_path)
        .ok()
        .and_then(|lock| symphonia_version(&lock))
        .unwrap_or_else(|| "unknown".to_string());
    println!("cargo:rustc-env=ROVIA_SYMPHONIA_VERSION={version}");
}
