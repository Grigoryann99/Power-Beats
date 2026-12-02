pub mod commands;
pub mod session;
pub mod storage;

pub use commands::EditCommand;
pub use session::{ProjectSession, DEFAULT_MAX_HISTORY_DEPTH};
pub use storage::ProjectStorage;

#[cfg(test)]
mod tests {
    use super::*;
    use powerbeats_timeline::{
        Clip, ClipPlacement, EffectInstance, MediaAsset, Project, ProxyStatus, RippleMode,
        TimeRational, Track, TrackType, TrimRange,
    };
    use std::fs;
    use std::path::PathBuf;

    fn get_scratch_test_dir(name: &str) -> PathBuf {
        let dir = std::env::temp_dir().join("powerbeats_tests").join(name);
        let _ = fs::create_dir_all(&dir);
        dir
    }

    /// TEST C — SAVE AND RESTORE
    /// Create a project.
    /// Import a file.
    /// Trim a clip.
    /// Modify an effect parameter.
    /// Close and reopen the app (save & load).
    /// Expected:
    /// Project structure is retained.
    /// Clip trim is retained.
    /// Effect values are retained.
    /// Media references remain valid.
    #[test]
    fn test_c_save_and_restore() {
        let dir = get_scratch_test_dir("test_c");
        let project_file = dir.join("powerbeats_proj_c.pbproj");

        let mut proj = Project::new("proj-c", "Autosave Test", 1920, 1080, 30.0);
        let asset = MediaAsset {
            id: "asset-cam".to_string(),
            uri: "content://media/external/video/999".to_string(),
            display_name: "Scene_10.mov".to_string(),
            duration: TimeRational::from_seconds(30.0),
            width: 1920,
            height: 1080,
            frame_rate: 30.0,
            has_audio: true,
            audio_channels: 2,
            audio_sample_rate: 48000,
            proxy_uri: None,
            proxy_status: ProxyStatus::None,
        };
        proj.add_asset(asset);

        let mut v1 = Track::new("V1", "Video 1", TrackType::Video);
        let clip = Clip {
            id: "clip-c".to_string(),
            name: "Take 1".to_string(),
            asset_id: "asset-cam".to_string(),
            placement: ClipPlacement::new("V1", TimeRational::from_seconds(0.0), TimeRational::from_seconds(10.0)).unwrap(),
            trim_range: TrimRange::new(TimeRational::from_seconds(0.0), TimeRational::from_seconds(10.0)).unwrap(),
            speed_multiplier: 1.0,
            volume: 1.0,
            opacity: 1.0,
            is_muted: false,
            is_disabled: false,
            linked_clip_ids: Vec::new(),
            effects: vec![EffectInstance {
                id: "eff-1".to_string(),
                effect_type: "ColorAdjust".to_string(),
                is_enabled: true,
                params_json: "{\"exposure\":0.85,\"saturation\":1.2}".to_string(),
            }],
        };
        v1.clips.push(clip);
        proj.add_track(v1);

        let mut session = ProjectSession::new(proj);

        // Trim clip out to 5.0s
        session
            .apply_command(EditCommand::TrimClipOut {
                clip_id: "clip-c".to_string(),
                new_source_out: TimeRational::from_seconds(5.0),
                ripple_mode: RippleMode::Independent,
            })
            .unwrap();

        // Modify effect parameter
        session
            .apply_command(EditCommand::UpdateEffectParam {
                clip_id: "clip-c".to_string(),
                effect_id: "eff-1".to_string(),
                params_json: "{\"exposure\":1.15,\"saturation\":1.3}".to_string(),
            })
            .unwrap();

        // Save atomically to disk
        ProjectStorage::save_atomic(&session.project, &project_file).unwrap();

        // Simulate app shutdown and reopen: load project from disk
        let restored_project = ProjectStorage::load(&project_file).unwrap();

        // 1. Project structure is retained
        assert_eq!(restored_project.id, "proj-c");
        assert_eq!(restored_project.name, "Autosave Test");
        assert_eq!(restored_project.tracks.len(), 1);

        // 2. Media references remain valid
        assert_eq!(restored_project.assets.len(), 1);
        assert_eq!(restored_project.assets[0].uri, "content://media/external/video/999");

        // 3. Clip trim is retained
        let restored_v1 = restored_project.get_track("V1").unwrap();
        let restored_clip = restored_v1.clips.iter().find(|c| c.id == "clip-c").unwrap();
        assert_eq!(restored_clip.placement.timeline_out, TimeRational::from_seconds(5.0));
        assert_eq!(restored_clip.trim_range.source_out, TimeRational::from_seconds(5.0));

        // 4. Effect values are retained
        assert_eq!(restored_clip.effects.len(), 1);
        assert_eq!(
            restored_clip.effects[0].params_json,
            "{\"exposure\":1.15,\"saturation\":1.3}"
        );

        // Cleanup
        let _ = fs::remove_dir_all(&dir);
    }

    /// TEST D — CRASH RECOVERY
    /// Simulate process interruption during a project update.
    /// The previously committed project state must remain readable.
    #[test]
    fn test_d_crash_recovery_transactional() {
        let dir = get_scratch_test_dir("test_d");
        let project_file = dir.join("committed_project.pbproj");
        let temp_file = project_file.with_extension("tmp");

        // Commit initial valid state
        let proj = Project::new("proj-d", "Committed State", 1920, 1080, 30.0);
        ProjectStorage::save_atomic(&proj, &project_file).unwrap();

        // Simulate a crash during an in-flight write:
        // A partial/corrupt temp file is written and process abruptly dies before rename
        fs::write(&temp_file, b"{\"id\": \"incomplete-corrupt-data...").unwrap();

        // The previously committed project state MUST REMAIN READABLE!
        let loaded = ProjectStorage::load(&project_file).unwrap();
        assert_eq!(loaded.id, "proj-d");
        assert_eq!(loaded.name, "Committed State");

        // Cleanup
        let _ = fs::remove_dir_all(&dir);
    }

    /// Undo / Redo functionality test
    #[test]
    fn test_undo_redo_history() {
        let mut proj = Project::new("proj-ur", "Undo Test", 1920, 1080, 30.0);
        let mut v1 = Track::new("V1", "Video", TrackType::Video);
        let clip = Clip {
            id: "clip-ur".to_string(),
            name: "Clip UR".to_string(),
            asset_id: "asset-1".to_string(),
            placement: ClipPlacement::new("V1", TimeRational::from_seconds(0.0), TimeRational::from_seconds(10.0)).unwrap(),
            trim_range: TrimRange::new(TimeRational::from_seconds(0.0), TimeRational::from_seconds(10.0)).unwrap(),
            speed_multiplier: 1.0,
            volume: 1.0,
            opacity: 1.0,
            is_muted: false,
            is_disabled: false,
            linked_clip_ids: Vec::new(),
            effects: Vec::new(),
        };
        v1.clips.push(clip);
        proj.add_track(v1);

        let mut session = ProjectSession::new(proj);

        // Apply volume change
        session.apply_command(EditCommand::SetClipVolume { clip_id: "clip-ur".to_string(), volume: 0.5 }).unwrap();
        let vol = session.project.get_track("V1").unwrap().clips[0].volume;
        assert_eq!(vol, 0.5);

        // Undo
        assert!(session.can_undo());
        assert!(session.undo());
        let undone_vol = session.project.get_track("V1").unwrap().clips[0].volume;
        assert_eq!(undone_vol, 1.0);

        // Redo
        assert!(session.can_redo());
        assert!(session.redo());
        let redone_vol = session.project.get_track("V1").unwrap().clips[0].volume;
        assert_eq!(redone_vol, 0.5);
    }
}
