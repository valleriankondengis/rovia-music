mod backend;
mod engine;
mod error;
mod format;
mod info;

pub use backend::{BackendRegistry, DecoderBackend, SymphoniaBackend};
pub use engine::DecoderEngine;
pub use error::DecoderError;
pub use format::SampleFormat;
pub use info::{DecodedBlock, SourceInfo};

/// Symphonia version from the workspace Cargo.lock at build time, e.g.
/// "0.6.1". Set by build.rs; "unknown" when the lock has no symphonia entry.
pub fn symphonia_version() -> &'static str {
    env!("ROVIA_SYMPHONIA_VERSION")
}
