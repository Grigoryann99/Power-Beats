use powerbeats_timeline::{Clip, RippleMode, TimeRational};
use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub enum EditCommand {
    AddClip {
        track_id: String,
        clip: Clip,
        ripple_mode: RippleMode,
    },
    TrimClipOut {
        clip_id: String,
        new_source_out: TimeRational,
        ripple_mode: RippleMode,
    },
    TrimClipIn {
        clip_id: String,
        new_source_in: TimeRational,
        ripple_mode: RippleMode,
    },
    SplitClip {
        clip_id: String,
        split_time: TimeRational,
    },
    MoveClip {
        clip_id: String,
        target_track_id: String,
        new_timeline_in: TimeRational,
        ripple_mode: RippleMode,
    },
    RemoveClip {
        clip_id: String,
        ripple_mode: RippleMode,
    },
    SetClipVolume {
        clip_id: String,
        volume: f32,
    },
    SetClipOpacity {
        clip_id: String,
        opacity: f32,
    },
    UpdateEffectParam {
        clip_id: String,
        effect_id: String,
        params_json: String,
    },
    SetPlayhead {
        time: TimeRational,
    },
}
