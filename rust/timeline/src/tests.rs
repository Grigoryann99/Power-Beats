#[cfg(test)]
mod tests {
    use crate::model::*;
    use crate::time::TimeRational;

    fn create_test_project() -> Project {
        let mut proj = Project::new("proj-1", "PowerBeats Test", 1920, 1080, 30.0);

        // Assets
        let video_asset = MediaAsset {
            id: "asset-video".to_string(),
            uri: "content://media/external/video/101".to_string(),
            display_name: "Camera_A.mp4".to_string(),
            duration: TimeRational::from_seconds(60.0),
            width: 1920,
            height: 1080,
            frame_rate: 30.0,
            has_audio: true,
            audio_channels: 2,
            audio_sample_rate: 48000,
            proxy_uri: None,
            proxy_status: ProxyStatus::None,
        };
        let audio_asset = MediaAsset {
            id: "asset-audio".to_string(),
            uri: "content://media/external/audio/202".to_string(),
            display_name: "Soundtrack.wav".to_string(),
            duration: TimeRational::from_seconds(120.0),
            width: 0,
            height: 0,
            frame_rate: 0.0,
            has_audio: true,
            audio_channels: 2,
            audio_sample_rate: 48000,
            proxy_uri: None,
            proxy_status: ProxyStatus::None,
        };

        proj.add_asset(video_asset);
        proj.add_asset(audio_asset);

        // Track V1
        let v1 = Track::new("V1", "Video 1", TrackType::Video);
        // Track A1
        let a1 = Track::new("A1", "Audio 1", TrackType::Audio);

        proj.add_track(v1);
        proj.add_track(a1);

        proj
    }

    /// TEST A — INDEPENDENT TRIM (Mandatory Product Requirement)
    /// Arrange:
    /// V1: Clip A, 0–4 seconds
    /// V1: Clip B, 4–8 seconds
    /// A1: Music, 0–8 seconds
    /// Action: Trim Clip A from 4s to 2s
    /// Expected Result:
    /// Clip A: 0–2s
    /// Empty gap: 2–4s
    /// Clip B: 4–8s (MUST NOT MOVE)
    /// Music: 0–8s (MUST NOT MOVE OR BECOME SHORTER)
    #[test]
    fn test_a_independent_trim() {
        let mut proj = create_test_project();

        let clip_a = Clip {
            id: "clip-a".to_string(),
            name: "Clip A".to_string(),
            asset_id: "asset-video".to_string(),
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
            asset_id: "asset-video".to_string(),
            placement: ClipPlacement::new("V1", TimeRational::from_seconds(4.0), TimeRational::from_seconds(8.0)).unwrap(),
            trim_range: TrimRange::new(TimeRational::from_seconds(10.0), TimeRational::from_seconds(14.0)).unwrap(),
            speed_multiplier: 1.0,
            volume: 1.0,
            opacity: 1.0,
            is_muted: false,
            is_disabled: false,
            linked_clip_ids: Vec::new(),
            effects: Vec::new(),
        };

        let music = Clip {
            id: "music-1".to_string(),
            name: "Music".to_string(),
            asset_id: "asset-audio".to_string(),
            placement: ClipPlacement::new("A1", TimeRational::from_seconds(0.0), TimeRational::from_seconds(8.0)).unwrap(),
            trim_range: TrimRange::new(TimeRational::from_seconds(0.0), TimeRational::from_seconds(8.0)).unwrap(),
            speed_multiplier: 1.0,
            volume: 0.8,
            opacity: 1.0,
            is_muted: false,
            is_disabled: false,
            linked_clip_ids: Vec::new(),
            effects: Vec::new(),
        };

        proj.add_clip("V1", clip_a, RippleMode::Independent).unwrap();
        proj.add_clip("V1", clip_b, RippleMode::Independent).unwrap();
        proj.add_clip("A1", music, RippleMode::Independent).unwrap();

        // Perform Trim: Shorten Clip A out-point from 4.0s to 2.0s in Independent mode
        proj.trim_clip_out("clip-a", TimeRational::from_seconds(2.0), RippleMode::Independent).unwrap();

        // 1. Verify Clip A is now 0-2s
        let v1 = proj.get_track("V1").unwrap();
        let clip_a_updated = v1.clips.iter().find(|c| c.id == "clip-a").unwrap();
        assert_eq!(clip_a_updated.placement.timeline_in, TimeRational::from_seconds(0.0));
        assert_eq!(clip_a_updated.placement.timeline_out, TimeRational::from_seconds(2.0));
        assert_eq!(clip_a_updated.trim_range.source_out, TimeRational::from_seconds(2.0));

        // 2. Verify Clip B has NOT moved (remains at 4-8s)
        let clip_b_updated = v1.clips.iter().find(|c| c.id == "clip-b").unwrap();
        assert_eq!(clip_b_updated.placement.timeline_in, TimeRational::from_seconds(4.0));
        assert_eq!(clip_b_updated.placement.timeline_out, TimeRational::from_seconds(8.0));

        // 3. Verify Music on A1 has NOT moved and NOT changed duration (remains 0-8s)
        let a1 = proj.get_track("A1").unwrap();
        let music_updated = a1.clips.iter().find(|c| c.id == "music-1").unwrap();
        assert_eq!(music_updated.placement.timeline_in, TimeRational::from_seconds(0.0));
        assert_eq!(music_updated.placement.timeline_out, TimeRational::from_seconds(8.0));

        // 4. Verify Gap is preserved between 2.0s and 4.0s on V1
        let gaps = proj.find_gaps("V1").unwrap();
        assert_eq!(gaps.len(), 1);
        assert_eq!(gaps[0].start, TimeRational::from_seconds(2.0));
        assert_eq!(gaps[0].end, TimeRational::from_seconds(4.0));
        assert_eq!(gaps[0].duration(), TimeRational::from_seconds(2.0));
    }

    /// TEST B — RIPPLE MODES
    /// Verify RippleTrack and RippleAll behaviors, plus locked track protection
    #[test]
    fn test_b_ripple_modes() {
        let mut proj = create_test_project();

        let clip_a = Clip {
            id: "clip-a".to_string(),
            name: "Clip A".to_string(),
            asset_id: "asset-video".to_string(),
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
            asset_id: "asset-video".to_string(),
            placement: ClipPlacement::new("V1", TimeRational::from_seconds(4.0), TimeRational::from_seconds(8.0)).unwrap(),
            trim_range: TrimRange::new(TimeRational::from_seconds(10.0), TimeRational::from_seconds(14.0)).unwrap(),
            speed_multiplier: 1.0,
            volume: 1.0,
            opacity: 1.0,
            is_muted: false,
            is_disabled: false,
            linked_clip_ids: Vec::new(),
            effects: Vec::new(),
        };

        let audio_clip = Clip {
            id: "audio-clip".to_string(),
            name: "Voiceover".to_string(),
            asset_id: "asset-audio".to_string(),
            placement: ClipPlacement::new("A1", TimeRational::from_seconds(4.0), TimeRational::from_seconds(8.0)).unwrap(),
            trim_range: TrimRange::new(TimeRational::from_seconds(0.0), TimeRational::from_seconds(4.0)).unwrap(),
            speed_multiplier: 1.0,
            volume: 1.0,
            opacity: 1.0,
            is_muted: false,
            is_disabled: false,
            linked_clip_ids: Vec::new(),
            effects: Vec::new(),
        };

        proj.add_clip("V1", clip_a, RippleMode::Independent).unwrap();
        proj.add_clip("V1", clip_b, RippleMode::Independent).unwrap();
        proj.add_clip("A1", audio_clip, RippleMode::Independent).unwrap();

        // 1. Trim Clip A in RippleTrack mode (shortening by 1.0s)
        proj.trim_clip_out("clip-a", TimeRational::from_seconds(3.0), RippleMode::RippleTrack).unwrap();

        // Clip B should move left by 1.0s (to 3.0-7.0s)
        let v1 = proj.get_track("V1").unwrap();
        let clip_b = v1.clips.iter().find(|c| c.id == "clip-b").unwrap();
        assert_eq!(clip_b.placement.timeline_in, TimeRational::from_seconds(3.0));
        assert_eq!(clip_b.placement.timeline_out, TimeRational::from_seconds(7.0));

        // A1 voiceover should NOT have moved in RippleTrack mode (still at 4.0-8.0s)
        let a1 = proj.get_track("A1").unwrap();
        let voiceover = a1.clips.iter().find(|c| c.id == "audio-clip").unwrap();
        assert_eq!(voiceover.placement.timeline_in, TimeRational::from_seconds(4.0));
        assert_eq!(voiceover.placement.timeline_out, TimeRational::from_seconds(8.0));

        // 2. Lock A1 and test RippleAll protection
        proj.get_track_mut("A1").unwrap().is_locked = true;

        // Trim Clip A further by 1s (to 2.0s) in RippleAll mode
        proj.trim_clip_out("clip-a", TimeRational::from_seconds(2.0), RippleMode::RippleAll).unwrap();

        // Clip B moves left to 2.0-6.0s
        let v1 = proj.get_track("V1").unwrap();
        let clip_b = v1.clips.iter().find(|c| c.id == "clip-b").unwrap();
        assert_eq!(clip_b.placement.timeline_in, TimeRational::from_seconds(2.0));

        // A1 voiceover remains protected at 4.0s because A1 is locked!
        let a1 = proj.get_track("A1").unwrap();
        let voiceover = a1.clips.iter().find(|c| c.id == "audio-clip").unwrap();
        assert_eq!(voiceover.placement.timeline_in, TimeRational::from_seconds(4.0));
    }

    /// Split clip test
    #[test]
    fn test_split_clip() {
        let mut proj = create_test_project();
        let clip = Clip {
            id: "clip-to-split".to_string(),
            name: "Full Take".to_string(),
            asset_id: "asset-video".to_string(),
            placement: ClipPlacement::new("V1", TimeRational::from_seconds(0.0), TimeRational::from_seconds(10.0)).unwrap(),
            trim_range: TrimRange::new(TimeRational::from_seconds(5.0), TimeRational::from_seconds(15.0)).unwrap(),
            speed_multiplier: 1.0,
            volume: 1.0,
            opacity: 1.0,
            is_muted: false,
            is_disabled: false,
            linked_clip_ids: Vec::new(),
            effects: Vec::new(),
        };
        proj.add_clip("V1", clip, RippleMode::Independent).unwrap();

        // Split at timeline 4.0s
        let (id1, id2) = proj.split_clip("clip-to-split", TimeRational::from_seconds(4.0)).unwrap();

        let v1 = proj.get_track("V1").unwrap();
        assert_eq!(v1.clips.len(), 2);

        let part1 = v1.clips.iter().find(|c| c.id == id1).unwrap();
        assert_eq!(part1.placement.timeline_in, TimeRational::from_seconds(0.0));
        assert_eq!(part1.placement.timeline_out, TimeRational::from_seconds(4.0));
        assert_eq!(part1.trim_range.source_in, TimeRational::from_seconds(5.0));
        assert_eq!(part1.trim_range.source_out, TimeRational::from_seconds(9.0));

        let part2 = v1.clips.iter().find(|c| c.id == id2).unwrap();
        assert_eq!(part2.placement.timeline_in, TimeRational::from_seconds(4.0));
        assert_eq!(part2.placement.timeline_out, TimeRational::from_seconds(10.0));
        assert_eq!(part2.trim_range.source_in, TimeRational::from_seconds(9.0));
        assert_eq!(part2.trim_range.source_out, TimeRational::from_seconds(15.0));
    }

    /// Snapping calculation test
    #[test]
    fn test_snapping() {
        let mut proj = create_test_project();
        let clip = Clip {
            id: "clip-snap".to_string(),
            name: "Snap Target".to_string(),
            asset_id: "asset-video".to_string(),
            placement: ClipPlacement::new("V1", TimeRational::from_seconds(2.0), TimeRational::from_seconds(5.0)).unwrap(),
            trim_range: TrimRange::new(TimeRational::from_seconds(0.0), TimeRational::from_seconds(3.0)).unwrap(),
            speed_multiplier: 1.0,
            volume: 1.0,
            opacity: 1.0,
            is_muted: false,
            is_disabled: false,
            linked_clip_ids: Vec::new(),
            effects: Vec::new(),
        };
        proj.add_clip("V1", clip, RippleMode::Independent).unwrap();

        let tolerance = TimeRational::from_millis(150); // 150ms tolerance

        // Query near clip in (2.05s) -> should snap to 2.0s
        let snapped = proj.calculate_snapping(TimeRational::from_millis(2050), tolerance);
        assert_eq!(snapped, Some(TimeRational::from_seconds(2.0)));

        // Query far away (3.5s) -> should not snap
        let snapped_far = proj.calculate_snapping(TimeRational::from_millis(3500), tolerance);
        assert_eq!(snapped_far, None);
    }
}
