use powerbeats_keyframes::AutomationCurve;
use powerbeats_timeline::TimeRational;
use serde::{Deserialize, Serialize};
use thiserror::Error;

#[derive(Error, Debug, Clone, PartialEq, Serialize, Deserialize)]
pub enum TimeRemappingError {
    #[error("Speed multiplier {0} out of supported bounds [0.1, 8.0]")]
    SpeedOutOfBounds(f64),
    #[error("Non-monotonic time mapping detected at timeline position {0}")]
    NonMonotonic(TimeRational),
    #[error("Negative duration resulting from time remapping")]
    NegativeDuration,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, Default)]
pub enum DurationPolicy {
    #[default]
    ChangeDuration,
    PreserveDuration,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct TimeMapping {
    pub base_speed: f64,
    pub speed_curve: Option<AutomationCurve>,
    pub policy: DurationPolicy,
}

impl Default for TimeMapping {
    fn default() -> Self {
        Self {
            base_speed: 1.0,
            speed_curve: None,
            policy: DurationPolicy::ChangeDuration,
        }
    }
}

impl TimeMapping {
    pub fn new_constant(speed: f64, policy: DurationPolicy) -> Result<Self, TimeRemappingError> {
        if speed < 0.1 || speed > 8.0 {
            return Err(TimeRemappingError::SpeedOutOfBounds(speed));
        }
        Ok(Self {
            base_speed: speed,
            speed_curve: None,
            policy,
        })
    }

    pub fn new_curve(curve: AutomationCurve, policy: DurationPolicy) -> Self {
        Self {
            base_speed: 1.0,
            speed_curve: Some(curve),
            policy,
        }
    }

    /// Map from timeline offset within the clip (0 to clip.duration) to source offset
    pub fn timeline_to_source_offset(&self, timeline_offset: TimeRational) -> TimeRational {
        if let Some(ref curve) = self.speed_curve {
            // Integrate speed curve over the timeline offset:
            // source_offset = \int_0^{t} speed(tau) d tau
            // For determinism and numerical stability, sample with fixed micro-steps
            let total_secs = timeline_offset.to_seconds();
            if total_secs <= 0.0 {
                return TimeRational::ZERO;
            }

            let num_steps = ((total_secs * 60.0).ceil() as usize).clamp(10, 500);
            let dt = total_secs / num_steps as f64;
            let mut accumulated_source_secs = 0.0;

            for i in 0..num_steps {
                let sample_t = TimeRational::from_seconds((i as f64 + 0.5) * dt);
                let speed = curve.evaluate(sample_t).clamp(0.1, 8.0);
                accumulated_source_secs += speed * dt;
            }

            TimeRational::from_seconds(accumulated_source_secs)
        } else {
            // Constant speed: source_offset = timeline_offset * base_speed
            let source_secs = timeline_offset.to_seconds() * self.base_speed;
            TimeRational::from_seconds(source_secs)
        }
    }

    /// Map timeline offset within clip to absolute source timestamp
    pub fn timeline_to_source_time(&self, timeline_offset: TimeRational, source_in: TimeRational) -> TimeRational {
        source_in + self.timeline_to_source_offset(timeline_offset)
    }

    /// Calculate resulting timeline duration for a given source clip duration
    pub fn calculate_timeline_duration(&self, source_duration: TimeRational) -> Result<TimeRational, TimeRemappingError> {
        match self.policy {
            DurationPolicy::PreserveDuration => Ok(source_duration),
            DurationPolicy::ChangeDuration => {
                if self.speed_curve.is_some() {
                    // Invert integration to find t where \int_0^t speed(tau) dtau = source_duration
                    let target_source_secs = source_duration.to_seconds();
                    let mut low_t = 0.0;
                    let mut high_t = target_source_secs * 10.0; // upper bound for 0.1x speed

                    for _ in 0..25 {
                        let mid_t = (low_t + high_t) * 0.5;
                        let src_est = self.timeline_to_source_offset(TimeRational::from_seconds(mid_t)).to_seconds();
                        if (src_est - target_source_secs).abs() < 1e-4 {
                            return Ok(TimeRational::from_seconds(mid_t));
                        }
                        if src_est < target_source_secs {
                            low_t = mid_t;
                        } else {
                            high_t = mid_t;
                        }
                    }
                    Ok(TimeRational::from_seconds((low_t + high_t) * 0.5))
                } else {
                    if self.base_speed <= 0.0 {
                        return Err(TimeRemappingError::NegativeDuration);
                    }
                    let timeline_secs = source_duration.to_seconds() / self.base_speed;
                    Ok(TimeRational::from_seconds(timeline_secs))
                }
            }
        }
    }

    /// Verify that time mapping is strictly monotonic (time never moves backward)
    pub fn is_monotonic(&self, duration: TimeRational) -> bool {
        let total_secs = duration.to_seconds();
        if total_secs <= 0.0 {
            return true;
        }

        let steps = 50;
        let dt = total_secs / steps as f64;
        let mut prev_source = self.timeline_to_source_offset(TimeRational::ZERO);

        for i in 1..=steps {
            let curr_t = TimeRational::from_seconds(i as f64 * dt);
            let curr_source = self.timeline_to_source_offset(curr_t);
            if curr_source < prev_source {
                return false;
            }
            prev_source = curr_source;
        }
        true
    }
}
