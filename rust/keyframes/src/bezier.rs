use serde::{Deserialize, Serialize};

/// Cubic Bézier curve defined by two control points (x1, y1) and (x2, y2).
/// P0 is fixed at (0, 0) and P3 is fixed at (1, 1).
#[derive(Debug, Clone, Copy, PartialEq, Serialize, Deserialize)]
pub struct CubicBezier {
    pub x1: f64,
    pub y1: f64,
    pub x2: f64,
    pub y2: f64,
}

impl CubicBezier {
    pub const LINEAR: Self = Self { x1: 0.0, y1: 0.0, x2: 1.0, y2: 1.0 };
    pub const EASE_IN: Self = Self { x1: 0.42, y1: 0.0, x2: 1.0, y2: 1.0 };
    pub const EASE_OUT: Self = Self { x1: 0.0, y1: 0.0, x2: 0.58, y2: 1.0 };
    pub const EASE_IN_OUT: Self = Self { x1: 0.42, y1: 0.0, x2: 0.58, y2: 1.0 };

    pub fn new(x1: f64, y1: f64, x2: f64, y2: f64) -> Self {
        Self {
            x1: x1.clamp(0.0, 1.0),
            y1,
            x2: x2.clamp(0.0, 1.0),
            y2,
        }
    }

    /// Sample x coordinate for parameter t in [0, 1]
    #[inline]
    fn sample_curve_x(&self, t: f64) -> f64 {
        // ((1 - 3*x2 + 3*x1)*t + (3*x2 - 6*x1))*t + 3*x1
        let cx = 3.0 * self.x1;
        let bx = 3.0 * (self.x2 - self.x1) - cx;
        let ax = 1.0 - cx - bx;
        ((ax * t + bx) * t + cx) * t
    }

    /// Sample y coordinate for parameter t in [0, 1]
    #[inline]
    fn sample_curve_y(&self, t: f64) -> f64 {
        let cy = 3.0 * self.y1;
        let by = 3.0 * (self.y2 - self.y1) - cy;
        let ay = 1.0 - cy - by;
        ((ay * t + by) * t + cy) * t
    }

    /// Derivative dx/dt
    #[inline]
    fn sample_curve_derivative_x(&self, t: f64) -> f64 {
        let cx = 3.0 * self.x1;
        let bx = 3.0 * (self.x2 - self.x1) - cx;
        let ax = 1.0 - cx - bx;
        (3.0 * ax * t + 2.0 * bx) * t + cx
    }

    /// Solve for t given x in [0, 1] using Newton-Raphson with bisection fallback
    pub fn solve_t_for_x(&self, x: f64) -> f64 {
        if x <= 0.0 {
            return 0.0;
        }
        if x >= 1.0 {
            return 1.0;
        }

        // Try Newton-Raphson first
        let mut t = x;
        for _ in 0..8 {
            let x_est = self.sample_curve_x(t) - x;
            if x_est.abs() < 1e-6 {
                return t;
            }
            let d = self.sample_curve_derivative_x(t);
            if d.abs() < 1e-6 {
                break;
            }
            t -= x_est / d;
        }

        // Fallback to bisection
        let mut t0 = 0.0;
        let mut t1 = 1.0;
        let mut t = x;

        while t0 < t1 {
            let x_est = self.sample_curve_x(t);
            if (x_est - x).abs() < 1e-6 {
                return t;
            }
            if x > x_est {
                t0 = t;
            } else {
                t1 = t;
            }
            t = (t1 + t0) * 0.5;
        }

        t
    }

    /// Evaluate y for given x in [0, 1]
    pub fn evaluate(&self, x: f64) -> f64 {
        let t = self.solve_t_for_x(x);
        self.sample_curve_y(t)
    }
}
