use serde::{Deserialize, Serialize};
use std::cmp::Ordering;
use std::fmt;
use std::ops::{Add, AddAssign, Sub, SubAssign};

/// Rational time representation (numerator / denominator)
/// Guaranteed to prevent floating-point accumulation drift over long timelines.
#[derive(Debug, Clone, Copy, Serialize, Deserialize)]
pub struct TimeRational {
    pub num: i64,
    pub den: u32,
}

impl TimeRational {
    pub const ZERO: Self = Self { num: 0, den: 1_000_000 };

    pub fn new(num: i64, den: u32) -> Self {
        assert!(den > 0, "Denominator must be strictly positive");
        let mut t = Self { num, den };
        t.simplify();
        t
    }

    pub fn from_micros(micros: i64) -> Self {
        Self::new(micros, 1_000_000)
    }

    pub fn from_millis(millis: i64) -> Self {
        Self::new(millis * 1_000, 1_000_000)
    }

    pub fn from_seconds(secs: f64) -> Self {
        let micros = (secs * 1_000_000.0).round() as i64;
        Self::new(micros, 1_000_000)
    }

    pub fn from_frames(frame_idx: i64, fps: f64) -> Self {
        let micros = ((frame_idx as f64 / fps) * 1_000_000.0).round() as i64;
        Self::new(micros, 1_000_000)
    }

    pub fn to_micros(&self) -> i64 {
        ((self.num as i128 * 1_000_000) / self.den as i128) as i64
    }

    pub fn to_millis(&self) -> i64 {
        ((self.num as i128 * 1_000) / self.den as i128) as i64
    }

    pub fn to_seconds(&self) -> f64 {
        self.num as f64 / self.den as f64
    }

    pub fn to_frame_index(&self, fps: f64) -> i64 {
        (self.to_seconds() * fps).round() as i64
    }

    pub fn is_zero(&self) -> bool {
        self.num == 0
    }

    pub fn is_negative(&self) -> bool {
        self.num < 0
    }

    pub fn max(self, other: Self) -> Self {
        if self >= other { self } else { other }
    }

    pub fn min(self, other: Self) -> Self {
        if self <= other { self } else { other }
    }

    fn gcd(mut a: u64, mut b: u64) -> u64 {
        while b != 0 {
            let t = b;
            b = a % b;
            a = t;
        }
        a
    }

    pub fn simplify(&mut self) {
        if self.num == 0 {
            self.den = 1_000_000;
            return;
        }
        let sign = if self.num < 0 { -1 } else { 1 };
        let abs_num = self.num.unsigned_abs();
        let g = Self::gcd(abs_num, self.den as u64);
        if g > 1 {
            self.num = sign * (abs_num / g) as i64;
            self.den = (self.den as u64 / g) as u32;
        }
    }
}

impl Default for TimeRational {
    fn default() -> Self {
        Self::ZERO
    }
}

impl PartialEq for TimeRational {
    fn eq(&self, other: &Self) -> bool {
        (self.num as i128 * other.den as i128) == (other.num as i128 * self.den as i128)
    }
}

impl Eq for TimeRational {}

impl PartialOrd for TimeRational {
    fn partial_cmp(&self, other: &Self) -> Option<Ordering> {
        Some(self.cmp(other))
    }
}

impl Ord for TimeRational {
    fn cmp(&self, other: &Self) -> Ordering {
        let left = self.num as i128 * other.den as i128;
        let right = other.num as i128 * self.den as i128;
        left.cmp(&right)
    }
}

impl Add for TimeRational {
    type Output = Self;

    fn add(self, rhs: Self) -> Self::Output {
        let num = self.num as i128 * rhs.den as i128 + rhs.num as i128 * self.den as i128;
        let den = self.den as u128 * rhs.den as u128;
        let g = Self::gcd(num.unsigned_abs() as u64, den as u64);
        Self::new((num / g as i128) as i64, (den / g as u128) as u32)
    }
}

impl AddAssign for TimeRational {
    fn add_assign(&mut self, rhs: Self) {
        *self = *self + rhs;
    }
}

impl Sub for TimeRational {
    type Output = Self;

    fn sub(self, rhs: Self) -> Self::Output {
        let num = self.num as i128 * rhs.den as i128 - rhs.num as i128 * self.den as i128;
        let den = self.den as u128 * rhs.den as u128;
        let g = Self::gcd(num.unsigned_abs() as u64, den as u64);
        Self::new((num / g as i128) as i64, (den / g as u128) as u32)
    }
}

impl SubAssign for TimeRational {
    fn sub_assign(&mut self, rhs: Self) {
        *self = *self - rhs;
    }
}

impl fmt::Display for TimeRational {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        let total_secs = self.to_seconds();
        let hours = (total_secs / 3600.0).floor() as u32;
        let minutes = ((total_secs % 3600.0) / 60.0).floor() as u32;
        let seconds = (total_secs % 60.0).floor() as u32;
        let millis = ((total_secs - total_secs.floor()) * 1000.0).round() as u32;
        write!(f, "{:02}:{:02}:{:02}.{:03}", hours, minutes, seconds, millis)
    }
}
