pub mod bezier;
pub mod curve;

pub use bezier::CubicBezier;
pub use curve::{AutomationCurve, InterpolationType, Keyframe, KeyframeHandle};

#[cfg(test)]
mod tests {
    use super::*;
    use powerbeats_timeline::TimeRational;

    /// Test E: Keyframe Mathematics
    #[test]
    fn test_e_keyframe_mathematics_endpoints_and_determinism() {
        let mut curve = AutomationCurve::new("opacity", 1.0, 0.0, 1.0);

        let k0 = Keyframe::new(TimeRational::from_seconds(0.0), 0.0, InterpolationType::EaseInOut);
        let k1 = Keyframe::new(TimeRational::from_seconds(2.0), 1.0, InterpolationType::Linear);

        curve.add_keyframe(k0);
        curve.add_keyframe(k1);

        // 1. Correct interpolation at endpoints
        assert!((curve.evaluate(TimeRational::from_seconds(0.0)) - 0.0).abs() < 1e-6);
        assert!((curve.evaluate(TimeRational::from_seconds(2.0)) - 1.0).abs() < 1e-6);

        // 2. Out of bounds clamp to endpoints
        assert!((curve.evaluate(TimeRational::from_seconds(-1.0)) - 0.0).abs() < 1e-6);
        assert!((curve.evaluate(TimeRational::from_seconds(5.0)) - 1.0).abs() < 1e-6);

        // 3. Midpoint evaluation should be smooth
        let mid = curve.evaluate(TimeRational::from_seconds(1.0));
        assert!((mid - 0.5).abs() < 0.05);

        // 4. Deterministic evaluation (repeated calls produce exact identical values)
        let eval_1 = curve.evaluate(TimeRational::from_millis(750));
        let eval_2 = curve.evaluate(TimeRational::from_millis(750));
        assert_eq!(eval_1, eval_2);
    }

    #[test]
    fn test_bezier_curve_solver() {
        let linear = CubicBezier::LINEAR;
        assert!((linear.evaluate(0.0) - 0.0).abs() < 1e-6);
        assert!((linear.evaluate(0.5) - 0.5).abs() < 1e-6);
        assert!((linear.evaluate(1.0) - 1.0).abs() < 1e-6);

        let ease_in = CubicBezier::EASE_IN;
        // Ease-in should start slower than linear
        assert!(ease_in.evaluate(0.25) < 0.25);
    }
}
