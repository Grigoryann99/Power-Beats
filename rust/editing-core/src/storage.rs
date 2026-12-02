use powerbeats_timeline::Project;
use std::fs::{self, File};
use std::io::{self, Write};
use std::path::Path;

pub struct ProjectStorage;

impl ProjectStorage {
    /// Save project state atomically using a write-to-temp-then-rename strategy.
    /// Guarantees that sudden app crashes or process kills never corrupt the existing file.
    pub fn save_atomic(project: &Project, target_path: &Path) -> Result<(), io::Error> {
        let serialized = serde_json::to_string_pretty(project)
            .map_err(|e| io::Error::new(io::ErrorKind::InvalidData, e))?;

        if let Some(parent) = target_path.parent() {
            fs::create_dir_all(parent)?;
        }

        let temp_path = target_path.with_extension("tmp");

        {
            let mut file = File::create(&temp_path)?;
            file.write_all(serialized.as_bytes())?;
            file.sync_all()?; // Ensure flushed to physical storage
        }

        // Atomic replace / rename
        fs::rename(&temp_path, target_path)?;

        Ok(())
    }

    /// Load project from file
    pub fn load(path: &Path) -> Result<Project, io::Error> {
        let content = fs::read_to_string(path)?;
        let project: Project = serde_json::from_str(&content)
            .map_err(|e| io::Error::new(io::ErrorKind::InvalidData, e))?;
        Ok(project)
    }

    /// Relink missing media asset URIs without modifying any edits or timeline structures
    pub fn relink_asset(project: &mut Project, asset_id: &str, new_uri: impl Into<String>) -> bool {
        if let Some(asset) = project.assets.iter_mut().find(|a| a.id == asset_id) {
            asset.uri = new_uri.into();
            true
        } else {
            false
        }
    }
}
