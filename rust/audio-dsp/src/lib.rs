pub mod mixer;
pub mod waveform;

pub use mixer::{AudioGain, AudioMixer, AUDIO_SAMPLE_RATE};
pub use waveform::{WaveformGenerator, WaveformPeak};

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_waveform_generation() {
        let mut samples = Vec::new();
        for i in 0..1000 {
            let t = i as f32 / 1000.0;
            samples.push((t * std::f32::consts::TAU * 4.0).sin());
        }

        let peaks = WaveformGenerator::generate_peaks(&samples, 10);
        assert_eq!(peaks.len(), 10);
        for peak in peaks {
            assert!(peak.min <= 0.0);
            assert!(peak.max >= 0.0);
        }
    }

    #[test]
    fn test_gain_db_conversion() {
        let unity = AudioGain::UNITY;
        assert!((unity.to_linear() - 1.0).abs() < 1e-4);

        let minus_six = AudioGain::from_db(-6.0206);
        assert!((minus_six.to_linear() - 0.5).abs() < 1e-3);

        let mute = AudioGain::MUTE;
        assert_eq!(mute.to_linear(), 0.0);
    }

    #[test]
    fn test_soft_clipping_prevents_digital_overs() {
        // High input signal
        let hot_input = 2.5f32;
        let limited = AudioMixer::soft_clip(hot_input);
        assert!(limited < 1.0);
        assert!(limited > 0.7);

        // Linear range below threshold
        let clean = 0.5f32;
        assert_eq!(AudioMixer::soft_clip(clean), 0.5);
    }

    #[test]
    fn test_constant_power_pan() {
        let (l_center, r_center) = AudioMixer::pan_gains(0.0);
        assert!((l_center - r_center).abs() < 1e-4);
        // At center, l^2 + r^2 == 1.0
        let power = l_center * l_center + r_center * r_center;
        assert!((power - 1.0).abs() < 1e-4);

        let (l_left, r_left) = AudioMixer::pan_gains(-1.0);
        assert!((l_left - 1.0).abs() < 1e-4);
        assert!(r_left.abs() < 1e-4);
    }
}
