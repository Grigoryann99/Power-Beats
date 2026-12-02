use crate::bezier::CubicBezier;
use powerbeats_timeline::TimeRational;
use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum InterpolationType {
    Linear,
    EaseIn,
    EaseOut,
    EaseInOut,
    CubicBezier,
    Hold,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct KeyframeHandle {
    pub dx: f64, // normalized delta x (time)
    pub dy: f64, // delta y (value)
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct Keyframe {
    pub id: String,
    pub time: TimeRational,
    pub value: f64,
    pub interpolation: InterpolationType,
    pub in_handle: Option<KeyframeHandle>,
    pub out_handle: Option<KeyframeHandle>,
}

impl Keyframe {
    pub fn new(time: TimeRational, value: f64, interpolation: InterpolationType) -> Self {
        Self {
            id: powerbeats_timeline::generate_uuid(),
            time,
            value,
            interpolation,
            in_handle: None,
            out_handle: None,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct AutomationCurve {
    pub parameter_name: String,
    pub default_value: f64,
    pub min_value: f64,
    pub max_value: f64,
    pub keyframes: Vec<Keyframe>,
}

impl AutomationCurve {
    pub fn new(parameter_name: impl Into<String>, default_value: f64, min_value: f64, max_value: f64) -> Self {
        Self {
            parameter_name: parameter_name.into(),
            default_value,
            min_value,
            max_value,
            keyframes: Vec::new(),
        }
    }

    pub fn add_keyframe(&mut self, kf: Keyframe) {
        self.keyframes.retain(|k| k.time != kf.time);
        self.keyframes.push(kf);
        self.keyframes.sort_by_key(|k| k.time);
    }

    pub fn remove_keyframe(&mut self, id: &str) -> bool {
        let initial_len = self.keyframes.len();
        self.keyframes.retain(|k| k.id != id);
        self.keyframes.len() != initial_len
    }

    pub fn evaluate(&self, time: TimeRational) -> f64 {
        if self.keyframes.is_empty() {
            return self.default_value;
        }

        if time <= self.keyframes[0].time {
            return self.keyframes[0].value.clamp(self.min_value, self.max_value);
        }

        let last_idx = self.keyframes.len() - 1;
        if time >= self.keyframes[last_idx].time {
            return self.keyframes[last_idx].value.clamp(self.min_value, self.max_value);
        }

        // Locate segment
        let mut idx = 0;
        for i in 0..last_idx {
            if time >= self.keyframes[i].time && time < self.keyframes[i + 1].time {
                idx = i;
                break;
            }
        }

        let k0 = &self.keyframes[idx];
        let k1 = &self.keyframes[idx + 1];

        let seg_dur = (k1.time - k0.time).to_seconds();
        if seg_dur <= 0.0 {
            return k0.value;
        }

        let t = (time - k0.time).to_seconds() / seg_dur;
        let v0 = k0.value;
        let v1 = k1.value;

        let interpolated = match k0.interpolation {
            InterpolationType::Hold => v0,
            InterpolationType::Linear => v0 + t * (v1 - v0),
            InterpolationType::EaseIn => {
                let factor = CubicBezier::EASE_IN.evaluate(t);
                v0 + factor * (v1 - v0)
            }
            InterpolationType::EaseOut => {
                let factor = CubicBezier::EASE_OUT.evaluate(t);
                v0 + factor * (v1 - v0)
            }
            InterpolationType::EaseInOut => {
                let factor = CubicBezier::EASE_IN_OUT.evaluate(t);
                v0 + factor * (v1 - v0)
            }
            InterpolationType::CubicBezier => {
                // Use custom handles if present, or fallback to EASE_IN_OUT
                let x1 = k0.out_handle.as_ref().map(|h| h.dx).unwrap_or(0.42);
                let y1 = k0.out_handle.as_ref().map(|h| h.dy).unwrap_or(0.0);
                let x2 = k1.in_handle.as_ref().map(|h| 1.0 - h.dx).unwrap_or(0.58);
                let y2 = k1.in_handle.as_ref().map(|h| 1.0 - h.dy).unwrap_or(1.0);
                let cb = CubicBezier::new(x1, y1, x2, y2);
                let factor = cb.evaluate(t);
                v0 + factor * (v1 - v0)
            }
        };

        interpolated.clamp(self.min_value, self.max_value)
    }
}
