use crate::time::TimeRational;
use serde::{Deserialize, Serialize};
use thiserror::Error;

#[derive(Error, Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub enum TimelineError {
    #[error("Clip not found: {0}")]
    ClipNotFound(String),
    #[error("Track not found: {0}")]
    TrackNotFound(String),
    #[error("Asset not found: {0}")]
    AssetNotFound(String),
    #[error("Track is locked: {0}")]
    TrackLocked(String),
    #[error("Invalid trim range: source_in ({0}) >= source_out ({1})")]
    InvalidTrimRange(TimeRational, TimeRational),
    #[error("Invalid placement: timeline_in ({0}) >= timeline_out ({1})")]
    InvalidPlacement(TimeRational, TimeRational),
    #[error("Clip overlap detected on track {0} at {1}")]
    ClipOverlap(String, TimeRational),
    #[error("Split point {0} outside clip range [{1}, {2}]")]
    SplitPointOutsideRange(TimeRational, TimeRational, TimeRational),
    #[error("Negative timeline position not permitted: {0}")]
    NegativePosition(TimeRational),
    #[error("Media duration exceeded: requested {0}, asset duration {1}")]
    DurationExceeded(TimeRational, TimeRational),
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum TrackType {
    Video,
    Audio,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, Default)]
pub enum RippleMode {
    #[default]
    Independent,
    RippleTrack,
    RippleAll,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, Default)]
pub enum ProxyStatus {
    #[default]
    None,
    Queued,
    Generating,
    Ready,
    Failed,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub struct TrimRange {
    pub source_in: TimeRational,
    pub source_out: TimeRational,
}

impl TrimRange {
    pub fn new(source_in: TimeRational, source_out: TimeRational) -> Result<Self, TimelineError> {
        if source_in >= source_out {
            return Err(TimelineError::InvalidTrimRange(source_in, source_out));
        }
        Ok(Self { source_in, source_out })
    }

    pub fn duration(&self) -> TimeRational {
        self.source_out - self.source_in
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ClipPlacement {
    pub track_id: String,
    pub timeline_in: TimeRational,
    pub timeline_out: TimeRational,
}

impl ClipPlacement {
    pub fn new(track_id: impl Into<String>, timeline_in: TimeRational, timeline_out: TimeRational) -> Result<Self, TimelineError> {
        if timeline_in >= timeline_out {
            return Err(TimelineError::InvalidPlacement(timeline_in, timeline_out));
        }
        if timeline_in.is_negative() {
            return Err(TimelineError::NegativePosition(timeline_in));
        }
        Ok(Self {
            track_id: track_id.into(),
            timeline_in,
            timeline_out,
        })
    }

    pub fn duration(&self) -> TimeRational {
        self.timeline_out - self.timeline_in
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub struct Gap {
    pub start: TimeRational,
    pub end: TimeRational,
}

impl Gap {
    pub fn duration(&self) -> TimeRational {
        self.end - self.start
    }
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct MediaAsset {
    pub id: String,
    pub uri: String,
    pub display_name: String,
    pub duration: TimeRational,
    pub width: u32,
    pub height: u32,
    pub frame_rate: f64,
    pub has_audio: bool,
    pub audio_channels: u32,
    pub audio_sample_rate: u32,
    pub proxy_uri: Option<String>,
    pub proxy_status: ProxyStatus,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct EffectInstance {
    pub id: String,
    pub effect_type: String,
    pub is_enabled: bool,
    pub params_json: String,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct Clip {
    pub id: String,
    pub name: String,
    pub asset_id: String,
    pub placement: ClipPlacement,
    pub trim_range: TrimRange,
    pub speed_multiplier: f64,
    pub volume: f32,
    pub opacity: f32,
    pub is_muted: bool,
    pub is_disabled: bool,
    pub linked_clip_ids: Vec<String>,
    pub effects: Vec<EffectInstance>,
}

impl Clip {
    pub fn duration(&self) -> TimeRational {
        self.placement.duration()
    }
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct Track {
    pub id: String,
    pub name: String,
    pub track_type: TrackType,
    pub is_locked: bool,
    pub is_muted: bool,
    pub is_solo: bool,
    pub sync_locked: bool,
    pub clips: Vec<Clip>,
}

impl Track {
    pub fn new(id: impl Into<String>, name: impl Into<String>, track_type: TrackType) -> Self {
        Self {
            id: id.into(),
            name: name.into(),
            track_type,
            is_locked: false,
            is_muted: false,
            is_solo: false,
            sync_locked: true,
            clips: Vec::new(),
        }
    }

    pub fn duration(&self) -> TimeRational {
        self.clips
            .iter()
            .map(|c| c.placement.timeline_out)
            .max()
            .unwrap_or(TimeRational::ZERO)
    }

    pub fn sort_clips(&mut self) {
        self.clips.sort_by_key(|c| c.placement.timeline_in);
    }
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct Project {
    pub id: String,
    pub name: String,
    pub width: u32,
    pub height: u32,
    pub frame_rate: f64,
    pub created_at: u64,
    pub modified_at: u64,
    pub playhead_position: TimeRational,
    pub zoom_level: f32,
    pub assets: Vec<MediaAsset>,
    pub tracks: Vec<Track>,
}

impl Project {
    pub fn new(id: impl Into<String>, name: impl Into<String>, width: u32, height: u32, frame_rate: f64) -> Self {
        Self {
            id: id.into(),
            name: name.into(),
            width,
            height,
            frame_rate,
            created_at: 0,
            modified_at: 0,
            playhead_position: TimeRational::ZERO,
            zoom_level: 1.0,
            assets: Vec::new(),
            tracks: Vec::new(),
        }
    }

    pub fn duration(&self) -> TimeRational {
        self.tracks
            .iter()
            .map(|t| t.duration())
            .max()
            .unwrap_or(TimeRational::ZERO)
    }
}
