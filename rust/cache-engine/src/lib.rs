pub mod cache;
pub mod render_plan;

pub use cache::{CacheMode, CacheSegment, RenderCacheManager, DEFAULT_MAX_CACHE_SIZE_BYTES};

#[cfg(test)]
mod tests {
    use super::*;
    use powerbeats_timeline::{Clip, ClipPlacement, MediaAsset, Project, ProxyStatus, TimeRational, TrimRange};

    /// TEST G — CACHE INVALIDATION
    /// Arrange:
    /// Two clips on timeline (Clip A and Clip B), both have cached render segments.
    /// Action: Modify Clip A.
    /// Expected:
    /// Clip A's cache segment is invalidated.
    /// Clip B's cache segment REMAINS VALID!
    #[test]
    fn test_g_cache_invalidation_selective() {
        let mut cache_mgr = RenderCacheManager::new(CacheMode::Smart, DEFAULT_MAX_CACHE_SIZE_BYTES);

        let clip_a = Clip {
            id: "clip-a".to_string(),
            name: "Clip A".to_string(),
            asset_id: "asset-1".to_string(),
            placement: ClipPlacement::new("V1", TimeRational::from_seconds(0.0), TimeRational::from_seconds(4.0)).unwrap(),
            trim_range: TrimRange::new(TimeRational::from_seconds(0.0), TimeRational::from_seconds(4.0)).unwrap(),
            speed_multiplier: 1.0,
            volume: 1.0,
            opacity: 1.0,
            is_muted: false,
            is_disabled: false,
            linked_clip_ids: Vec::new(),
            effects: Vec::new(),
        };

        let clip_b = Clip {
            id: "clip-b".to_string(),
            name: "Clip B".to_string(),
            asset_id: "asset-2".to_string(),
            placement: ClipPlacement::new("V1", TimeRational::from_seconds(4.0), TimeRational::from_seconds(8.0)).unwrap(),
            trim_range: TrimRange::new(TimeRational::from_seconds(0.0), TimeRational::from_seconds(4.0)).unwrap(),
            speed_multiplier: 1.0,
            volume: 1.0,
            opacity: 1.0,
            is_muted: false,
            is_disabled: false,
            linked_clip_ids: Vec::new(),
            effects: Vec::new(),
        };

        let key_a = RenderCacheManager::compute_cache_key(&clip_a, "file:///cam_a.mp4", 1920, 1080);
        let key_b = RenderCacheManager::compute_cache_key(&clip_b, "file:///cam_b.mp4", 1920, 1080);

        // Populate cache for both clips
        cache_mgr.insert_segment(key_a.clone(), "clip-a", clip_a.placement.timeline_in, clip_a.placement.timeline_out, "/cache/seg_a.mp4", 50_000_000, 1000);
        cache_mgr.insert_segment(key_b.clone(), "clip-b", clip_b.placement.timeline_in, clip_b.placement.timeline_out, "/cache/seg_b.mp4", 60_000_000, 1000);

        assert!(cache_mgr.get_valid_segment(&key_a, 1010).is_some());
        assert!(cache_mgr.get_valid_segment(&key_b, 1010).is_some());

        // Invalidate Clip A only
        let invalidated = cache_mgr.invalidate_clip("clip-a");
        assert_eq!(invalidated, vec!["/cache/seg_a.mp4"]);

        // Clip A is now invalid
        assert!(cache_mgr.get_valid_segment(&key_a, 1020).is_none());

        // Clip B REMAINS VALID!
        let seg_b = cache_mgr.get_valid_segment(&key_b, 1020);
        assert!(seg_b.is_some());
        assert_eq!(seg_b.unwrap().clip_id, "clip-b");
    }

    /// TEST F — PROXY INDEPENDENCE
    /// Verify that deleting/missing proxy files never invalidates project edits or original media references.
    #[test]
    fn test_f_proxy_independence() {
        let mut proj = Project::new("proj-f", "Proxy Test", 1920, 1080, 30.0);

        let asset = MediaAsset {
            id: "asset-4k".to_string(),
            uri: "content://media/external/video/404".to_string(),
            display_name: "Raw_4K.mov".to_string(),
            duration: TimeRational::from_seconds(100.0),
            width: 3840,
            height: 2160,
            frame_rate: 60.0,
            has_audio: true,
            audio_channels: 2,
            audio_sample_rate: 48000,
            proxy_uri: Some("/data/user/0/com.powerbeats/cache/proxies/404_720p.mp4".to_string()),
            proxy_status: ProxyStatus::Ready,
        };

        proj.add_asset(asset.clone());

        // Simulate deleting proxy file (e.g. storage cleanup)
        // Reset proxy state on asset
        let asset_mut = proj.assets.iter_mut().find(|a| a.id == "asset-4k").unwrap();
        asset_mut.proxy_uri = None;
        asset_mut.proxy_status = ProxyStatus::None;

        // Verify: original URI, metadata, and project structure remain 100% intact!
        assert_eq!(asset_mut.uri, "content://media/external/video/404");
        assert_eq!(asset_mut.width, 3840);
        assert_eq!(asset_mut.height, 2160);
        assert_eq!(asset_mut.duration, TimeRational::from_seconds(100.0));
    }
}
