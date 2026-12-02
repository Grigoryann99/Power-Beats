use powerbeats_timeline::{Clip, TimeRational};
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use std::collections::HashMap;

pub const DEFAULT_MAX_CACHE_SIZE_BYTES: u64 = 2 * 1024 * 1024 * 1024; // 2 GB

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, Default)]
pub enum CacheMode {
    Off,
    #[default]
    Smart,
    Manual,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct CacheSegment {
    pub key: String,
    pub clip_id: String,
    pub timeline_in: TimeRational,
    pub timeline_out: TimeRational,
    pub file_path: String,
    pub size_bytes: u64,
    pub last_accessed_ms: u64,
    pub is_valid: bool,
}

pub struct RenderCacheManager {
    pub mode: CacheMode,
    pub max_storage_bytes: u64,
    pub current_storage_bytes: u64,
    pub segments: HashMap<String, CacheSegment>,
}

impl Default for RenderCacheManager {
    fn default() -> Self {
        Self::new(CacheMode::Smart, DEFAULT_MAX_CACHE_SIZE_BYTES)
    }
}

impl RenderCacheManager {
    pub fn new(mode: CacheMode, max_storage_bytes: u64) -> Self {
        Self {
            mode,
            max_storage_bytes,
            current_storage_bytes: 0,
            segments: HashMap::new(),
        }
    }

    /// Compute deterministic cache key for a clip with its effects and properties
    pub fn compute_cache_key(clip: &Clip, asset_uri: &str, target_width: u32, target_height: u32) -> String {
        let mut hasher = Sha256::new();
        hasher.update(asset_uri.as_bytes());
        hasher.update(&clip.trim_range.source_in.num.to_le_bytes());
        hasher.update(&clip.trim_range.source_in.den.to_le_bytes());
        hasher.update(&clip.trim_range.source_out.num.to_le_bytes());
        hasher.update(&clip.trim_range.source_out.den.to_le_bytes());
        hasher.update(&clip.speed_multiplier.to_le_bytes());
        hasher.update(&target_width.to_le_bytes());
        hasher.update(&target_height.to_le_bytes());

        // Effect stack parameters
        for effect in &clip.effects {
            if effect.is_enabled {
                hasher.update(effect.effect_type.as_bytes());
                hasher.update(effect.params_json.as_bytes());
            }
        }

        format!("{:x}", hasher.finalize())
    }

    /// Register a newly rendered cache segment
    pub fn insert_segment(
        &mut self,
        key: String,
        clip_id: impl Into<String>,
        timeline_in: TimeRational,
        timeline_out: TimeRational,
        file_path: impl Into<String>,
        size_bytes: u64,
        now_ms: u64,
    ) {
        if self.mode == CacheMode::Off {
            return;
        }

        // Reopening a persisted segment must not count its storage twice.
        if let Some(previous) = self.segments.remove(&key) {
            self.current_storage_bytes = self.current_storage_bytes.saturating_sub(previous.size_bytes);
        }
        // Evict if over storage limit
        self.evict_to_fit(size_bytes);

        let clip_id = clip_id.into();
        let segment = CacheSegment {
            key: key.clone(),
            clip_id,
            timeline_in,
            timeline_out,
            file_path: file_path.into(),
            size_bytes,
            last_accessed_ms: now_ms,
            is_valid: true,
        };

        self.current_storage_bytes += size_bytes;
        self.segments.insert(key, segment);
    }

    /// Retrieve a cached segment if valid and update LRU timestamp
    pub fn get_valid_segment(&mut self, key: &str, now_ms: u64) -> Option<&CacheSegment> {
        if self.mode == CacheMode::Off {
            return None;
        }

        if let Some(segment) = self.segments.get_mut(key) {
            if segment.is_valid {
                segment.last_accessed_ms = now_ms;
                return Some(segment);
            }
        }
        None
    }

    /// Selective Invalidation (Requirement 11 & Test G):
    /// Invalidate only segments belonging to the modified clip_id.
    /// Unrelated clips remain completely valid and unaffected!
    pub fn invalidate_clip(&mut self, clip_id: &str) -> Vec<String> {
        let mut invalidated_paths = Vec::new();

        for segment in self.segments.values_mut() {
            if segment.clip_id == clip_id && segment.is_valid {
                segment.is_valid = false;
                invalidated_paths.push(segment.file_path.clone());
            }
        }

        invalidated_paths
    }

    /// Evict oldest accessed segments to fit required incoming size within max_storage_bytes
    pub fn evict_to_fit(&mut self, required_bytes: u64) -> Vec<String> {
        let mut evicted_paths = Vec::new();

        while self.current_storage_bytes + required_bytes > self.max_storage_bytes && !self.segments.is_empty() {
            // Find segment with minimum last_accessed_ms
            let oldest_key = self
                .segments
                .iter()
                .min_by_key(|(_, seg)| seg.last_accessed_ms)
                .map(|(k, _)| k.clone());

            if let Some(key) = oldest_key {
                if let Some(removed) = self.segments.remove(&key) {
                    self.current_storage_bytes = self.current_storage_bytes.saturating_sub(removed.size_bytes);
                    evicted_paths.push(removed.file_path);
                }
            } else {
                break;
            }
        }

        evicted_paths
    }
}
