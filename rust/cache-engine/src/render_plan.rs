use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};

#[derive(Deserialize)]
pub struct RenderRequest {
    pub fingerprint: String,
    pub duration_us: i64,
}

#[derive(Debug, Serialize)]
pub struct PlannedRender {
    pub key: String,
    pub in_us: i64,
    pub out_us: i64,
}

/// Placement is excluded from pixel identity so moving a cached clip does not rerender it.
pub fn plan_renders(requests: &[RenderRequest]) -> Result<Vec<PlannedRender>, &'static str> {
    let mut cursor = 0_i64;
    requests.iter().map(|request| {
        if request.duration_us <= 0 { return Err("Cache segment duration must be positive"); }
        let end = cursor.checked_add(request.duration_us).ok_or("Cache duration overflow")?;
        let mut hash = Sha256::new();
        hash.update(b"powerbeats-render-segment-v1\0");
        hash.update(request.fingerprint.as_bytes());
        let planned = PlannedRender { key: format!("{:x}", hash.finalize()), in_us: cursor, out_us: end };
        cursor = end;
        Ok(planned)
    }).collect()
}

#[cfg(test)]
mod tests {
    use super::*;
    fn request(value: &str, duration_us: i64) -> RenderRequest {
        RenderRequest { fingerprint: value.into(), duration_us }
    }
    #[test]
    fn moved_segments_reuse_pixels_but_have_new_placement() {
        let a = plan_renders(&[request("a", 10), request("b", 20)]).unwrap();
        let b = plan_renders(&[request("b", 20), request("a", 10)]).unwrap();
        assert_eq!(a[0].key, b[1].key);
        assert_eq!((b[1].in_us, b[1].out_us), (20, 30));
        let changed = plan_renders(&[request("a-edited", 10), request("b", 20)]).unwrap();
        assert_ne!(a[0].key, changed[0].key);
        assert_eq!(a[1].key, changed[1].key);
    }
    #[test]
    fn rejects_invalid_duration_and_overflow() {
        assert!(plan_renders(&[request("a", 0)]).is_err());
        assert!(plan_renders(&[request("a", -1)]).is_err());
        assert!(plan_renders(&[request("a", i64::MAX), request("b", 1)]).is_err());
    }
}
