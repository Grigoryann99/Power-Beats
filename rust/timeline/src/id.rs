use std::sync::atomic::{AtomicU64, Ordering};
use std::time::{SystemTime, UNIX_EPOCH};

static COUNTER: AtomicU64 = AtomicU64::new(1);

/// Generate an RFC 4122 compliant UUID v4 string using 100% pure Rust without external C dependencies.
pub fn generate_uuid() -> String {
    let nanos = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .unwrap_or_default()
        .as_nanos();
    let count = COUNTER.fetch_add(1, Ordering::Relaxed);
    let h1 = (nanos as u64) ^ 0xa0761d6478bd642f;
    let h2 = (count.wrapping_mul(0xe7037ed1a0b428db)) ^ ((nanos >> 64) as u64);
    format!(
        "{:08x}-{:04x}-4{:03x}-{:04x}-{:012x}",
        (h1 >> 32) as u32,
        (h1 >> 16) as u16,
        (h1 as u16) & 0x0fff,
        ((h2 >> 48) as u16 & 0x3fff) | 0x8000,
        h2 & 0x0000ffffffffffff
    )
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_uuid_uniqueness_and_format() {
        let u1 = generate_uuid();
        let u2 = generate_uuid();
        assert_ne!(u1, u2);
        assert_eq!(u1.len(), 36);
        assert_eq!(&u1[14..15], "4"); // Version 4
    }
}
