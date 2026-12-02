# PowerBeats
## Screenshots
<img width="1024" height="1536" alt="1PRESENT FOTO" src="https://github.com/user-attachments/assets/ebb09b92-666a-474c-adcb-174de5ad55fc" />
<img width="1024" height="1536" alt="3PRESENT FOTO" src="https://github.com/user-attachments/assets/2efc9208-7cb9-442e-b6a3-cbf4f42c56da" />
<img width="1024" height="1536" alt="2PRESENT FOTO" src="https://github.com/user-attachments/assets/283b01cb-e016-4cfa-8230-1aa685778053" />

**Android video editor — in development**  
*Desktop-inspired editing precision on a smartphone — Landscape-first workspace, Independent Multitrack Timeline, GPU Color Studio, and Bézier Graph Editor.*

**Architecture:** Modular, offline-first, non-destructive Android editor with a Kotlin timeline, a Rust cache planner/index, Media3 codecs and GLES processing.

### Current Android build

The Android build packages the Rust JNI library for arm64-v8a and x86_64 as a required Gradle dependency. Rust plans deterministic render-cache identities and placements, indexes committed segments, and converts decoded YUV planes to RGBA for the persistent forward MediaCodec reader. Timeline editing still runs in Kotlin; playback/export use Android Media3. Other Rust modules and prototype screens are not automatically used by this Android workflow.

- The **Proxy** icon beside Export opens proxy generation, automatic render cache, cache status, storage limits and clearing. A rail under the timeline ruler and a percentage/time readout show rendered progress; the rail turns blue when the full cache is committed. These files are for preview; export reads the originals.
- Select a clip and open **Edit** for position, zoom, rotation, crop, text, built-in looks, soft blur/vignette, RGB curves, and animated properties with linear/hold/Bézier keyframes. Video and audio support 0.125×–8× speed, reverse, pitch preservation, volume and audio fades. Video additionally offers motion-compensated optical flow.
- **+ Adjust** adds an adjustment layer. **Duplicate** copies the selected video, audio or adjustment clip. Track menus support rename, duplicate and delete; project-card menus offer the same project operations.
- Final export supports up to **4K/60 fps**, H.264/HEVC and a target bitrate of 1–120 Mbps when the device supports the selected combination.

Advanced frame effects currently use an 8-bit SDR renderer. Reverse and optical flow decode original frames directly into the final encode, without an intermediate compressed video. Final MP4 encoding still uses the selected codec/bitrate. Optical flow estimates bidirectional motion on the GPU using a coarse-to-fine image pyramid and iterative subpixel registration. Intermediate frames use continuous motion compensation and visibility weighting; uncertain local details blend continuously, while hard scene cuts hold an original frame. Optical-flow render caches run at 60 fps, including 30 fps projects. Contiguous source frames decode in bounded batches; GPU source patches and weights are reused during motion search. Preview-only warps target the preview dimensions when no crop, zoom or rotation needs the original detail; export retains original-size processing. Difficult occlusions and nonrigid motion can still reduce interpolation quality. Heavy uncached processing may be slower than playback. See [TESTING.md](TESTING.md) for verified scope and limitations.

---

## 1. Product Identity & Design Philosophy

PowerBeats brings professional desktop video editing precision (inspired by DaVinci Resolve and professional motion graphics software) to Android with a landscape-first ergonomic design.

### Core Principles
1. **Editing is Non-Destructive**: Original media files are never altered or re-encoded during timeline operations.
2. **Clips are Independent by Default**: Shortening or trimming Clip A **never** moves subsequent clips or audio tracks. Gaps are preserved unless the user explicitly enables a Ripple mode.
3. **Dual-Orientation Ergonomics**: 
   - **Landscape (Pro Mode)**: Primary workspace with side-by-side preview, inspector/color wheels, and full-width multitrack timeline.
   - **Portrait (Mobile Mode)**: Quick-editing workflow sharing the exact same underlying state without resetting edits upon rotation.
4. **Sample-Accurate Time Representation**: Rational arithmetic (`TimeRational = num / den`) eliminates cumulative floating-point frame drift over long timelines.
5. **Crash-Safe Persistence**: Atomic write-to-temp-then-rename strategy guarantees uncorrupted project states even during sudden process termination.

---

## 2. Technology Stack

- **Rust modules** (1.99+; Android runtime currently integrates the cache planner/index)
  - `powerbeats-timeline`: Non-destructive multitrack data model, independent trimming, ripple modes, split, move, duplicate, and magnetic snapping.
  - `powerbeats-keyframes`: Cubic Bézier interpolation solver with Newton-Raphson root finding, automation curves.
  - `powerbeats-time-remapping`: Monotonic timeline-to-source speed curve mapping (0.1× to 8.0×).
  - `powerbeats-audio-dsp`: Waveform peak generator, 32-bit float audio mixing, dB gain staging, constant-power panning, soft-knee clipping limiter.
  - `powerbeats-cache-engine`: Smart render cache with deterministic SHA-256 keys, selective clip invalidation, and 2 GB LRU quota.
  - `powerbeats-editing-core`: Command pattern, 50-step undo/redo stack, and atomic transactional persistence.
  - `powerbeats-ffi`: Low-overhead JNI boundary bridge to Android Kotlin.
- **Android Layer**: Kotlin, Jetpack Compose, Material 3, AndroidX Room SQLite database.
- **Media Backend**: Android Media3 (ExoPlayer for frame-accurate preview, Transformer for high-quality MP4/H.264/AAC export).
- **GPU Shaders**: OpenGL ES 3.0 / GLSL (Rec.709 color grading, 3-way color wheels, 3D LUTs, separable Gaussian blur, directional blur, temporal transform motion blur).

---

## 3. Repository Architecture

```text
PowerBeats/
├── android/
│   ├── app/                 # Application root & MainActivity
│   ├── feature-editor/      # Dual-orientation workspace & EditorViewModel
│   ├── feature-timeline/    # Multitrack timeline view & canvas
│   ├── feature-graph/       # Interactive Bézier Graph Editor
│   ├── feature-color/       # Color Studio (Sliders & 3-Way Wheels)
│   ├── feature-export/      # Media3 export dialog & config
│   ├── feature-projects/    # Project catalog & project cards
│   ├── core-ui/             # Theme, colors, timecode, playback controls
│   ├── core-media/          # Media3 ExoPlayer & Transformer pipelines
│   ├── core-storage/        # Room SQLite database & atomic project storage
│   └── core-jni/            # JNI bridge & Kotlin TimelineEngine service
├── rust/
│   ├── timeline/            # Multitrack model & operations
│   ├── keyframes/           # Bézier curve math & keyframes
│   ├── time-remapping/      # Speed ramping & monotonic mapping
│   ├── audio-dsp/           # Waveforms & audio mixing
│   ├── cache-engine/        # Smart render cache & invalidation
│   ├── editing-core/        # Commands, undo/redo & persistence
│   └── ffi/                 # JNI exports (NativeTimelineBridge)
├── shaders/
│   ├── color/               # Rec.709 grading, 3-way wheels, 3D LUT
│   ├── transform/           # Affine matrix transform & crop
│   ├── blur/                # Gaussian & directional blurs
│   └── effects/             # Temporal transform motion blur, glow, sharpen
├── tests/                   # Integration tests
├── docs/                    # Architectural documentation
├── ARCHITECTURE.md
├── ROADMAP.md
├── TESTING.md
└── Cargo.toml               # Rust workspace manifest
```

---

## 4. Build & Verification Commands

### Testing the Rust Editing Engine
All Rust crates compile and run automated tests locally without external dependencies:

```bash
# Run all automated tests across all workspace crates
cargo test --workspace

# Run timeline tests (including Test A: Independent Trim & Test B: Ripple Modes)
cargo test -p powerbeats-timeline

# Run persistence and crash-recovery tests (Test C & Test D)
cargo test -p powerbeats-editing-core

# Run cache invalidation and proxy independence tests (Test F & Test G)
cargo test -p powerbeats-cache-engine
```

### Building the Android Application
The Android project is built with Gradle 8+ and JDK 17+:

```bash
cd android
./gradlew assembleDebug
```

---

## 5. Verification Status

The Android workflow uses a Kotlin timeline state engine. The Rust cache planner/index is now called through the packaged JNI library; the Rust timeline, keyframe and DSP crates are not substituted for their Android implementations. The checkmarks below describe Rust module test coverage, not end-to-end Android acceptance. See [TESTING.md](TESTING.md) for the current verification procedure and limits.
- ✅ **Test A — Independent Trim**: Shortening Clip A from 4s to 2s leaves Clip B (4–8s) and Music (0–8s) completely unmoved, leaving a 2s gap.
- ✅ **Test B — Ripple Modes**: Verified `RippleTrack`, `RippleAll`, and locked track protection.
- ✅ **Test C — Save and Restore**: Verified full project round-trip persistence with effect parameters and trimming.
- ✅ **Test D — Crash Recovery**: Verified transactional atomic write preserves previous valid project state if process terminates mid-write.
- ✅ **Test E — Keyframe Mathematics**: Verified endpoint clamp, deterministic evaluation, and monotonic speed ramp mapping.
- ✅ **Test F — Proxy Independence**: Verified proxy deletion does not invalidate original media references or project edits.
- ✅ **Test G — Cache Invalidation**: Modifying Clip A invalidates only Clip A's segments; Clip B's render cache remains valid.


Android native build prerequisites: install Android NDK r27d with Android Studio (or set `ANDROID_NDK_HOME`), run `rustup target add aarch64-linux-android x86_64-linux-android`, and fetch the locked Android dependencies with `cargo fetch --locked --target aarch64-linux-android --target x86_64-linux-android`. Gradle `:core-jni:preBuild` runs `scripts/build_android_native.ps1` and packages both libraries; native build failure stops APK assembly. The build uses an ASCII Cargo target directory under the user profile because the Windows GNU linker cannot reliably write to Cyrillic paths.

The render cache stores independent, at-most-four-second video sections and reuses unchanged files after edits. Compatible encoded sections are packet-copied into the preview; differing codec/color headers use an encoded assembly fallback. Audio is assembled from the original timeline independently. The eligible single-segment optical-flow/reverse path shares GLES textures with Media3 and does not read the processed output back to RAM; source decoding still produces CPU bitmaps and uploads them. Text, curves, AI masks and adjustment compositions retain the complete bitmap renderer. The profiler reports the actual processing route; it does not enable zero-copy through a cosmetic toggle. Final exports always use original sources.

Forward source windows now retain a boundary frame and keep a hardware MediaCodec decoder alive. Rust converts bounded YUV image planes into RGBA; unsupported decoder layouts and backward reads keep the existing frame-reader fallback. Native libraries are linked with 16 KB maximum/common page alignment for Android devices using 16 KB pages.
