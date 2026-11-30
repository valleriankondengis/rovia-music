mod error;
mod metadata;

pub use error::LoftyError;
pub use metadata::{
    LoftyMetadata, LoftyMetadataChanges, LoftyTagItem, edit_metadata, read_cover_from_fd,
    read_from_fd, read_from_path, supported,
};
