pub mod remapping;

pub use remapping::{DurationPolicy, TimeMapping, TimeRemappingError};

#[cfg(test)]
mod tests {
    use super::*;
    use powerbeats_keyframes::{AutomationCurve, InterpolationType, Keyframe};
    use powerbeats_timeline::TimeRational;

    /// Test E part 2: Monotonic time mapping for speed ramps and no negative durations
    #[test]
    fn test_e_monotonic_speed_ramp() {
        let mut curve = AutomationCurve::new("speed", 1.0, 0.1, 8.0);
        // Ramp up from 1.0x to 4.0x then down to 0.5x
        curve.add_keyframe(Keyframe::new(TimeRational::from_seconds(0.0), 1.0, InterpolationType::EaseInOut));
        curve.add_keyframe(Keyframe::new(TimeRational::from_seconds(2.0), 4.0, InterpolationType::EaseInOut));
        curve.add_keyframe(Keyframe::new(TimeRational::from_seconds(4.0), 0.5, InterpolationType::Linear));

        let mapping = TimeMapping::new_curve(curve, DurationPolicy::ChangeDuration);

        // Verify monotonicity over 4 seconds
        assert!(mapping.is_monotonic(TimeRational::from_seconds(4.0)));

        // Verify source offset strictly increases
        let t0 = mapping.timeline_to_source_offset(TimeRational::from_seconds(0.0));
        let t1 = mapping.timeline_to_source_offset(TimeRational::from_seconds(1.0));
        let t2 = mapping.timeline_to_source_offset(TimeRational::from_seconds(2.0));
        let t3 = mapping.timeline_to_source_offset(TimeRational::from_seconds(3.0));
        let t4 = mapping.timeline_to_source_offset(TimeRational::from_seconds(4.0));

        assert!(t0 < t1);
        assert!(t1 < t2);
        assert!(t2 < t3);
        assert!(t3 < t4);

        // Verify no negative durations
        let dur = mapping.calculate_timeline_duration(TimeRational::from_seconds(5.0)).unwrap();
        assert!(dur > TimeRational::ZERO);
    }

    #[test]
    fn test_constant_speed_duration_change() {
        let mapping = TimeMapping::new_constant(2.0, DurationPolicy::ChangeDuration).unwrap();
        let source_dur = TimeRational::from_seconds(10.0);
        let timeline_dur = mapping.calculate_timeline_duration(source_dur).unwrap();
        assert_eq!(timeline_dur, TimeRational::from_seconds(5.0));
    }
}
