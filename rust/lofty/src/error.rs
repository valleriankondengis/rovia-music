#[derive(Debug, thiserror::Error)]
pub enum LoftyError {
    #[error("lofty read failed: {0}")]
    Read(String),
    #[error("lofty write failed: {0}")]
    Write(String),
    #[error("unsupported format: {0}")]
    Unsupported(String),
}
