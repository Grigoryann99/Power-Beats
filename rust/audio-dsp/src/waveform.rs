use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct WaveformPeak {
    pub min: f32,
    pub max: f32,
}

pub struct WaveformGenerator;

impl WaveformGenerator {
    /// Downsample raw PCM audio samples into a fixed number of display peaks for UI timeline rendering
    pub fn generate_peaks(samples: &[f32], target_peak_count: usize) -> Vec<WaveformPeak> {
        if samples.is_empty() || target_peak_count == 0 {
            return Vec::new();
        }

        let chunk_size = (samples.len() as f64 / target_peak_count as f64).max(1.0);
        let mut peaks = Vec::with_capacity(target_peak_count);

        for i in 0..target_peak_count {
            let start = (i as f64 * chunk_size) as usize;
            let end = (((i + 1) as f64 * chunk_size) as usize).min(samples.len());

            if start >= samples.len() {
                break;
            }

            let slice = &samples[start..end];
            let mut min = 0.0f32;
            let mut max = 0.0f32;

            for &s in slice {
                if s < min {
                    min = s;
                }
                if s > max {
                    max = s;
                }
            }

            peaks.push(WaveformPeak {
                min: min.clamp(-1.0, 0.0),
                max: max.clamp(0.0, 1.0),
            });
        }

        peaks
    }
}
