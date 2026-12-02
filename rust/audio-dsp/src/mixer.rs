use serde::{Deserialize, Serialize};

/// Internal processing audio format: 32-bit float stereo interleaved, 48 kHz standard.
pub const AUDIO_SAMPLE_RATE: u32 = 48_000;

#[derive(Debug, Clone, Copy, PartialEq, Serialize, Deserialize)]
pub struct AudioGain {
    pub db: f32,
}

impl AudioGain {
    pub const UNITY: Self = Self { db: 0.0 };
    pub const MUTE: Self = Self { db: -96.0 };

    pub fn from_db(db: f32) -> Self {
        Self { db: db.clamp(-96.0, 12.0) }
    }

    pub fn to_linear(&self) -> f32 {
        if self.db <= -96.0 {
            0.0
        } else {
            10.0f32.powf(self.db / 20.0)
        }
    }

    pub fn from_linear(linear: f32) -> Self {
        if linear <= 1e-5 {
            Self::MUTE
        } else {
            let db = 20.0 * linear.log10();
            Self::from_db(db)
        }
    }
}

pub struct AudioMixer;

impl AudioMixer {
    /// Constant power panning law (-3 dB center attenuation)
    /// pan: -1.0 (full left) to +1.0 (full right), 0.0 (center)
    pub fn pan_gains(pan: f32) -> (f32, f32) {
        let p = pan.clamp(-1.0, 1.0);
        let angle = (p + 1.0) * (std::f32::consts::FRAC_PI_4); // 0 to pi/2
        let left = angle.cos();
        let right = angle.sin();
        (left, right)
    }

    /// Soft-knee saturation limiter to prevent digital clipping above 1.0 (-0.0 dBFS)
    /// Transfers cleanly up to 0.7 (-3 dBFS), then smoothly compresses asymptotically to 1.0
    #[inline]
    pub fn soft_clip(sample: f32) -> f32 {
        let threshold = 0.7f32;
        if sample > threshold {
            threshold + (1.0 - threshold) * ((sample - threshold) / (1.0 - threshold)).tanh()
        } else if sample < -threshold {
            -threshold - (1.0 - threshold) * ((-sample - threshold) / (1.0 - threshold)).tanh()
        } else {
            sample
        }
    }

    /// Mix multiple stereo audio buffers together into a single master output buffer
    pub fn mix_buffers(
        sources: &[&[f32]],
        gains: &[f32],
        output: &mut [f32],
    ) {
        for sample in output.iter_mut() {
            *sample = 0.0;
        }

        for (source, &gain) in sources.iter().zip(gains.iter()) {
            let len = source.len().min(output.len());
            for i in 0..len {
                output[i] += source[i] * gain;
            }
        }

        // Apply soft clipping stage
        for sample in output.iter_mut() {
            *sample = Self::soft_clip(*sample);
        }
    }
}
