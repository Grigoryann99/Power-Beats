use jni::objects::{JClass, JFloatArray, JString};
use jni::sys::{jboolean, jfloat, jint, jlong, jstring};
use jni::JNIEnv;
use powerbeats_audio_dsp::WaveformGenerator;
use powerbeats_cache_engine::{CacheMode, RenderCacheManager, DEFAULT_MAX_CACHE_SIZE_BYTES};
use powerbeats_editing_core::{EditCommand, ProjectSession};
use powerbeats_keyframes::AutomationCurve;
use powerbeats_timeline::{Clip, Project, TimeRational};
use serde::{Deserialize, Serialize};
use std::sync::Mutex;
mod pixels;

static SESSION: Mutex<Option<ProjectSession>> = Mutex::new(None);
static CACHE_MGR: Mutex<Option<RenderCacheManager>> = Mutex::new(None);

#[no_mangle]
pub extern "system" fn Java_com_powerbeats_core_jni_NativeTimelineBridge_nativePlanRenderSegments(
    mut env: JNIEnv, _class: JClass, requests_json: JString,
) -> jstring {
    let result = (|| -> Result<String, String> {
        let text: String = env.get_string(&requests_json).map_err(|e| e.to_string())?.into();
        let requests: Vec<powerbeats_cache_engine::render_plan::RenderRequest> = serde_json::from_str(&text).map_err(|e| e.to_string())?;
        let plan = powerbeats_cache_engine::render_plan::plan_renders(&requests).map_err(str::to_string)?;
        serde_json::to_string(&plan).map_err(|e| e.to_string())
    })();
    match result {
        Ok(json) => env.new_string(json).map(|s| s.into_raw()).unwrap_or(std::ptr::null_mut()),
        Err(message) => { let _ = env.throw_new("java/lang/IllegalArgumentException", message); std::ptr::null_mut() }
    }
}

#[derive(Serialize, Deserialize)]
pub struct CommandResponse {
    pub success: bool,
    pub error: Option<String>,
    pub can_undo: bool,
    pub can_redo: bool,
}

// ---------------------------------------------------------------------------
// Pure Rust API (Usable without JVM for testing & local development)
// ---------------------------------------------------------------------------

pub fn init_engine(project: Project) {
    let mut guard = SESSION.lock().unwrap();
    *guard = Some(ProjectSession::new(project));
}

pub fn execute_command_internal(cmd: EditCommand) -> CommandResponse {
    let mut guard = SESSION.lock().unwrap();
    if let Some(ref mut session) = *guard {
        match session.apply_command(cmd) {
            Ok(()) => CommandResponse {
                success: true,
                error: None,
                can_undo: session.can_undo(),
                can_redo: session.can_redo(),
            },
            Err(e) => CommandResponse {
                success: false,
                error: Some(e.to_string()),
                can_undo: session.can_undo(),
                can_redo: session.can_redo(),
            },
        }
    } else {
        CommandResponse {
            success: false,
            error: Some("Session not initialized".to_string()),
            can_undo: false,
            can_redo: false,
        }
    }
}

pub fn get_project_json_internal() -> Result<String, String> {
    let guard = SESSION.lock().unwrap();
    if let Some(ref session) = *guard {
        serde_json::to_string(&session.project).map_err(|e| e.to_string())
    } else {
        Err("Session not initialized".to_string())
    }
}

pub fn undo_internal() -> bool {
    let mut guard = SESSION.lock().unwrap();
    if let Some(ref mut session) = *guard {
        session.undo()
    } else {
        false
    }
}

pub fn redo_internal() -> bool {
    let mut guard = SESSION.lock().unwrap();
    if let Some(ref mut session) = *guard {
        session.redo()
    } else {
        false
    }
}

pub fn get_active_clips_internal(time_micros: i64) -> Result<String, String> {
    let guard = SESSION.lock().unwrap();
    if let Some(ref session) = *guard {
        let active = session.project.get_active_clips_at(TimeRational::from_micros(time_micros));
        serde_json::to_string(&active).map_err(|e| e.to_string())
    } else {
        Err("Session not initialized".to_string())
    }
}

pub fn calculate_snapping_internal(time_micros: i64, tolerance_micros: i64) -> i64 {
    let guard = SESSION.lock().unwrap();
    if let Some(ref session) = *guard {
        let snapped = session.project.calculate_snapping(
            TimeRational::from_micros(time_micros),
            TimeRational::from_micros(tolerance_micros),
        );
        snapped.map(|t| t.to_micros()).unwrap_or(-1)
    } else {
        -1
    }
}

// ---------------------------------------------------------------------------
// JNI Export Bridge (Mapped to com.powerbeats.core.jni.NativeTimelineBridge)
// ---------------------------------------------------------------------------

#[no_mangle]
pub extern "system" fn Java_com_powerbeats_core_jni_NativeTimelineBridge_nativeInit(
    mut env: JNIEnv,
    _class: JClass,
    project_json: JString,
) -> jboolean {
    let json_str: String = match env.get_string(&project_json) {
        Ok(s) => s.into(),
        Err(_) => return 0,
    };

    let project: Project = match serde_json::from_str(&json_str) {
        Ok(p) => p,
        Err(_) => return 0,
    };

    init_engine(project);
    1
}

#[no_mangle]
pub extern "system" fn Java_com_powerbeats_core_jni_NativeTimelineBridge_nativeExecuteCommand(
    mut env: JNIEnv,
    _class: JClass,
    command_json: JString,
) -> jstring {
    let cmd_str: String = match env.get_string(&command_json) {
        Ok(s) => s.into(),
        Err(e) => {
            let res = CommandResponse {
                success: false,
                error: Some(format!("JNI String conversion error: {}", e)),
                can_undo: false,
                can_redo: false,
            };
            return env.new_string(serde_json::to_string(&res).unwrap()).unwrap().into_raw();
        }
    };

    let cmd: EditCommand = match serde_json::from_str(&cmd_str) {
        Ok(c) => c,
        Err(e) => {
            let res = CommandResponse {
                success: false,
                error: Some(format!("Invalid command JSON: {}", e)),
                can_undo: false,
                can_redo: false,
            };
            return env.new_string(serde_json::to_string(&res).unwrap()).unwrap().into_raw();
        }
    };

    let resp = execute_command_internal(cmd);
    let resp_json = serde_json::to_string(&resp).unwrap_or_default();
    env.new_string(resp_json).unwrap().into_raw()
}

#[no_mangle]
pub extern "system" fn Java_com_powerbeats_core_jni_NativeTimelineBridge_nativeGetProjectJson(
    env: JNIEnv,
    _class: JClass,
) -> jstring {
    match get_project_json_internal() {
        Ok(json) => env.new_string(json).unwrap().into_raw(),
        Err(e) => env.new_string(format!("{{\"error\":\"{}\"}}", e)).unwrap().into_raw(),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_powerbeats_core_jni_NativeTimelineBridge_nativeUndo(
    _env: JNIEnv,
    _class: JClass,
) -> jboolean {
    if undo_internal() { 1 } else { 0 }
}

#[no_mangle]
pub extern "system" fn Java_com_powerbeats_core_jni_NativeTimelineBridge_nativeRedo(
    _env: JNIEnv,
    _class: JClass,
) -> jboolean {
    if redo_internal() { 1 } else { 0 }
}

#[no_mangle]
pub extern "system" fn Java_com_powerbeats_core_jni_NativeTimelineBridge_nativeGetActiveClipsAt(
    env: JNIEnv,
    _class: JClass,
    time_micros: jlong,
) -> jstring {
    match get_active_clips_internal(time_micros) {
        Ok(json) => env.new_string(json).unwrap().into_raw(),
        Err(e) => env.new_string(format!("{{\"error\":\"{}\"}}", e)).unwrap().into_raw(),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_powerbeats_core_jni_NativeTimelineBridge_nativeCalculateSnapping(
    _env: JNIEnv,
    _class: JClass,
    time_micros: jlong,
    tolerance_micros: jlong,
) -> jlong {
    calculate_snapping_internal(time_micros, tolerance_micros)
}

#[no_mangle]
pub extern "system" fn Java_com_powerbeats_core_jni_NativeTimelineBridge_nativeGenerateWaveformPeaks(
    env: JNIEnv,
    _class: JClass,
    samples_array: JFloatArray,
    target_count: jint,
) -> jstring {
    let mut samples = vec![0.0f32; 0];
    if let Ok(len) = env.get_array_length(&samples_array) {
        samples.resize(len as usize, 0.0);
        let _ = env.get_float_array_region(&samples_array, 0, &mut samples);
    }

    let peaks = WaveformGenerator::generate_peaks(&samples, target_count as usize);
    let json = serde_json::to_string(&peaks).unwrap_or_else(|_| "[]".to_string());
    env.new_string(json).unwrap().into_raw()
}

#[no_mangle]
pub extern "system" fn Java_com_powerbeats_core_jni_NativeTimelineBridge_nativeEvaluateCurve(
    mut env: JNIEnv,
    _class: JClass,
    curve_json: JString,
    time_micros: jlong,
) -> jfloat {
    let json_str: String = match env.get_string(&curve_json) {
        Ok(s) => s.into(),
        Err(_) => return 0.0,
    };

    if let Ok(curve) = serde_json::from_str::<AutomationCurve>(&json_str) {
        curve.evaluate(TimeRational::from_micros(time_micros)) as f32
    } else {
        0.0
    }
}

#[no_mangle]
pub extern "system" fn Java_com_powerbeats_core_jni_NativeTimelineBridge_nativeComputeCacheKey(
    mut env: JNIEnv,
    _class: JClass,
    clip_json: JString,
    asset_uri: JString,
    width: jint,
    height: jint,
) -> jstring {
    let clip_str: String = match env.get_string(&clip_json) {
        Ok(s) => s.into(),
        Err(_) => return env.new_string("").unwrap().into_raw(),
    };
    let uri_str: String = match env.get_string(&asset_uri) {
        Ok(s) => s.into(),
        Err(_) => return env.new_string("").unwrap().into_raw(),
    };

    if let Ok(clip) = serde_json::from_str::<Clip>(&clip_str) {
        let key = RenderCacheManager::compute_cache_key(&clip, &uri_str, width as u32, height as u32);
        env.new_string(key).unwrap().into_raw()
    } else {
        env.new_string("").unwrap().into_raw()
    }
}

#[no_mangle]
pub extern "system" fn Java_com_powerbeats_core_jni_NativeTimelineBridge_nativeInsertCacheSegment(
    mut env: JNIEnv,
    _class: JClass,
    key: JString,
    clip_id: JString,
    in_micros: jlong,
    out_micros: jlong,
    file_path: JString,
    size_bytes: jlong,
    now_ms: jlong,
) {
    let key_str: String = match env.get_string(&key) { Ok(s) => s.into(), Err(_) => return };
    let clip_id_str: String = match env.get_string(&clip_id) { Ok(s) => s.into(), Err(_) => return };
    let file_str: String = match env.get_string(&file_path) { Ok(s) => s.into(), Err(_) => return };

    let mut guard = CACHE_MGR.lock().unwrap();
    if guard.is_none() {
        *guard = Some(RenderCacheManager::new(CacheMode::Smart, DEFAULT_MAX_CACHE_SIZE_BYTES));
    }
    if let Some(ref mut mgr) = *guard {
        mgr.insert_segment(
            key_str,
            clip_id_str,
            TimeRational::from_micros(in_micros),
            TimeRational::from_micros(out_micros),
            file_str,
            size_bytes as u64,
            now_ms as u64,
        );
    }
}

#[no_mangle]
pub extern "system" fn Java_com_powerbeats_core_jni_NativeTimelineBridge_nativeInvalidateClip(
    mut env: JNIEnv,
    _class: JClass,
    clip_id: JString,
) -> jstring {
    let clip_id_str: String = match env.get_string(&clip_id) { Ok(s) => s.into(), Err(_) => return env.new_string("[]").unwrap().into_raw() };

    let mut guard = CACHE_MGR.lock().unwrap();
    let paths = if let Some(ref mut mgr) = *guard {
        mgr.invalidate_clip(&clip_id_str)
    } else {
        Vec::new()
    };
    let json = serde_json::to_string(&paths).unwrap_or_else(|_| "[]".to_string());
    env.new_string(json).unwrap().into_raw()
}

#[no_mangle]
pub extern "system" fn Java_com_powerbeats_core_jni_NativeTimelineBridge_nativeIsSegmentValid(
    mut env: JNIEnv,
    _class: JClass,
    key: JString,
    now_ms: jlong,
) -> jboolean {
    let key_str: String = match env.get_string(&key) { Ok(s) => s.into(), Err(_) => return 0 };

    let mut guard = CACHE_MGR.lock().unwrap();
    if let Some(ref mut mgr) = *guard {
        if mgr.get_valid_segment(&key_str, now_ms as u64).is_some() {
            1
        } else {
            0
        }
    } else {
        0
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use powerbeats_timeline::{Clip, ClipPlacement, MediaAsset, ProxyStatus, RippleMode, Track, TrackType, TrimRange};

    #[test]
    fn test_ffi_bridge_lifecycle() {
        let mut proj = Project::new("proj-ffi", "FFI Lifecycle Test", 1920, 1080, 30.0);
        let asset = MediaAsset {
            id: "asset-1".to_string(),
            uri: "content://video/1".to_string(),
            display_name: "Test.mp4".to_string(),
            duration: TimeRational::from_seconds(10.0),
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
        proj.add_track(Track::new("V1", "Video", TrackType::Video));

        init_engine(proj);

        // Add clip via command
        let clip = Clip {
            id: "clip-ffi-1".to_string(),
            name: "Clip 1".to_string(),
            asset_id: "asset-1".to_string(),
            placement: ClipPlacement::new("V1", TimeRational::from_seconds(0.0), TimeRational::from_seconds(5.0)).unwrap(),
            trim_range: TrimRange::new(TimeRational::from_seconds(0.0), TimeRational::from_seconds(5.0)).unwrap(),
            speed_multiplier: 1.0,
            volume: 1.0,
            opacity: 1.0,
            is_muted: false,
            is_disabled: false,
            linked_clip_ids: Vec::new(),
            effects: Vec::new(),
        };

        let resp = execute_command_internal(EditCommand::AddClip {
            track_id: "V1".to_string(),
            clip,
            ripple_mode: RippleMode::Independent,
        });

        assert!(resp.success);
        assert!(resp.can_undo);

        // Active clips at 2.5 seconds (2_500_000 micros)
        let active_json = get_active_clips_internal(2_500_000).unwrap();
        assert!(active_json.contains("clip-ffi-1"));

        // Snapping query near 5.0 seconds
        let snap = calculate_snapping_internal(4_950_000, 100_000);
        assert_eq!(snap, 5_000_000);

        // Test Undo
        assert!(undo_internal());
        let active_after_undo = get_active_clips_internal(2_500_000).unwrap();
        assert_eq!(active_after_undo, "[]");

        // Test Redo
        assert!(redo_internal());
        let active_after_redo = get_active_clips_internal(2_500_000).unwrap();
        assert!(active_after_redo.contains("clip-ffi-1"));
    }
}
