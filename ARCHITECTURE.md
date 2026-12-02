# PowerBeats — Architecture Specification

This document details the system design, data models, mathematical formulations, and engineering decisions implemented in PowerBeats.

---

## 1. System Architecture Overview

PowerBeats follows a unidirectional data flow architecture designed for low UI latency, transactional safety, and non-destructive editing.

```
┌──────────────────────────────────────────────────────────┐
│                   Jetpack Compose UI                     │
│  (Landscape Pro Mode / Portrait Mobile Mode)             │
└──────────────────────────▲───────────────────────────────┘
                           │ StateFlow<Project>
┌──────────────────────────┴───────────────────────────────┐
│                     EditorViewModel                      │
│             (High-Level State Coordinator)               │
└────────────┬─────────────────────────────┬───────────────┘
             │ Dispatches EditCommands     │ Synchronizes Playback
┌────────────▼──────────────┐ ┌────────────▼───────────────┐
│      TimelineEngine       │ │    MediaPipelineManager    │
│  (Kotlin JNI Service)     │ │   (Media3 ExoPlayer /      │
└────────────┬──────────────┘ │    Transformer Export)     │
             │ JNI / FFI      └────────────────────────────┘
┌────────────▼─────────────────────────────────────────────┐
│                 Rust Editing Engine Core                 │
│  ┌────────────────────────────────────────────────────┐  │
│  │ powerbeats-timeline        powerbeats-keyframes    │  │
│  │ powerbeats-time-remapping  powerbeats-audio-dsp    │  │
│  │ powerbeats-cache-engine    powerbeats-editing-core │  │
│  └────────────────────────────────────────────────────┘  │
└──────────────────────────┬───────────────────────────────┘
                           │ Atomic Serialization
┌──────────────────────────▼───────────────────────────────┐
│                Transactional Persistence                 │
│    (Room SQLite Index + Atomic .pbproj Filesystem)       │
└──────────────────────────────────────────────────────────┘
```

---

## 2. Time Representation: `TimeRational`

Professional editing applications must never represent timeline time by continuously adding IEEE 754 floating-point frame intervals. Accumulated floating-point roundoff errors cause audio/video drift (often 1–3 frames out of sync over a 15-minute 29.97 fps timeline).

PowerBeats represents all timeline timestamps and durations using exact rational fractions:

$$\text{Time} = \frac{\text{num}}{\text{den}}$$

Where:
- `num`: 64-bit signed integer (`i64`).
- `den`: 32-bit strictly positive integer (`u32`).
- Default internal timebase: $\text{den} = 1{,}000{,}000$ (microsecond precision).
- Fractions are reduced to simplest terms using the Euclidean Greatest Common Divisor ($\gcd$).
- Ordering comparisons between rational times $A = \frac{n_1}{d_1}$ and $B = \frac{n_2}{d_2}$ are computed in 128-bit space:
  $$n_1 \cdot d_2 \lesseqqgtr n_2 \cdot d_1$$
  preventing any integer overflow.

---

## 3. Independent Multitrack Timeline & Ripple Logic

A core requirement of PowerBeats is **Independent Editing with Ripple disabled by default**:
- Shortening Clip A by $\Delta t$ adjusts only Clip A's duration.
- Clip B on the same track **remains at its original timeline position**.
- Audio tracks (A1, A2, etc.) and other video tracks **remain at their exact timeline positions**.
- An empty gap of duration $\Delta t$ is preserved on the track.

### Supported Ripple Modes
1. **Independent Mode (Default)**:
   - Modifications apply exclusively to the selected clip.
   - Gaps are naturally left intact.
2. **Ripple Track**:
   - Shortening/lengthening a clip shifts subsequent clips on the **active track only** whose $\text{timeline\_in} \ge \text{old\_clip.timeline\_out}$ by $\Delta t$.
   - Other tracks (including synchronized audio) remain untouched.
3. **Ripple All**:
   - Shifts all subsequent clips on all **unlocked participating tracks** by $\Delta t$.
   - Tracks with `is_locked = true` are protected and never shifted.

---

## 4. Professional Graph Editor & Bézier Mathematics

Animatable parameters (position, scale, rotation, opacity, speed, volume) use parametric Cubic Bézier curves.

A 2D cubic Bézier curve segment between $P_0(0,0)$ and $P_3(1,1)$ with control handles $P_1(x_1, y_1)$ and $P_2(x_2, y_2)$ is defined as:

$$B(t) = (1-t)^3 P_0 + 3(1-t)^2 t P_1 + 3(1-t) t^2 P_2 + t^3 P_3, \quad t \in [0, 1]$$

### Numerical Root Finding
Given a normalized time $x \in [0, 1]$, we solve for parameter $t$ where $B_x(t) - x = 0$:
1. **Newton-Raphson Iteration**:
   $$t_{k+1} = t_k - \frac{B_x(t_k) - x}{B'_x(t_k)}$$
   Runs up to 8 iterations. Converges quadratically when the derivative is non-zero.
2. **Bisection Fallback**:
   If the derivative $B'_x(t)$ approaches zero or fails to converge, the solver automatically falls back to binary search bisection.
3. Once $t$ is solved, the parameter value is evaluated directly:
   $$y = B_y(t)$$

---

## 5. Speed Ramping & Monotonic Time Remapping

Time remapping maps timeline time $t_{\text{timeline}}$ to source media time $t_{\text{source}}$.

For variable speed curves, the source offset is the definite integral of the speed curve:

$$t_{\text{source\_offset}}(T) = \int_0^T \text{speed}(\tau) \, d\tau$$

- **Monotonicity Enforcement**: Speed values are clamped between $0.1\times$ and $8.0\times$. Because $\text{speed}(\tau) > 0$, the mapping is strictly monotonically increasing ($t_2 > t_1 \implies t_{\text{source}}(t_2) > t_{\text{source}}(t_1)$), ensuring time never inadvertently flows backward.
- **Duration Policies**:
  - `ChangeDuration`: The timeline clip duration expands or contracts according to the speed multiplier.
  - `PreserveDuration`: The timeline clip duration is pinned; extra source frames are consumed or held without shifting subsequent clips.

---

## 6. GPU Color Pipeline (SDR Rec.709)

Color grading is executed via GLSL shaders with linear light conversions:

1. **sRGB to Linear Conversion**:
   $$C_{\text{linear}} = \begin{cases} \frac{C_{\text{sRGB}}}{12.92}, & C_{\text{sRGB}} \le 0.04045 \\ \left(\frac{C_{\text{sRGB}} + 0.055}{1.055}\right)^{2.4}, & C_{\text{sRGB}} > 0.04045 \end{cases}$$
2. **Exposure**: Linear multiplication by $2^{\text{EV}}$.
3. **White Balance**: Chromaticity adjustments along the Planckian locus (temperature: Red vs Blue) and orthogonal tint (Green vs Magenta).
4. **Contrast & Pivot**: Perceptual contrast around 18% gray ($P = 0.435$):
   $$C_{\text{out}} = (C_{\text{in}} - P) \cdot \text{Contrast} + P$$
5. **3-Way Color Wheels (Lift, Gamma, Gain, Offset)**:
   - Lift: Adjusts black level and shadow pedestal:
     $$C = C \cdot (1 - \text{Lift}) + \text{Lift}$$
   - Gain: Linear highlight scaling:
     $$C = C \cdot \text{Gain}$$
   - Gamma: Power curve midtone expansion:
     $$C = C^{1 / \text{Gamma}}$$
   - Offset: Uniform additive pedestal across all luma values.
6. **3D LUT**: Trilinear hardware sampling in a $33\times 33\times 33$ RGB volume with intensity cross-fading.

---

## 7. Professional Audio DSP Engine

- **Format**: 32-bit floating point, 48 kHz stereo interleaved.
- **Gain Staging**: Linear gain calculated from decibels:
  $$\text{Gain}_{\text{linear}} = 10^{\text{dB} / 20}$$
- **Constant-Power Panning Law**:
  $$\text{Gain}_L = \cos\left(\frac{(\text{pan} + 1) \cdot \pi}{4}\right), \quad \text{Gain}_R = \sin\left(\frac{(\text{pan} + 1) \cdot \pi}{4}\right)$$
  Ensures apparent loudness remains constant as audio is panned across stereo channels.
- **Soft-Knee Limiter**: Transparent linear transfer below $-3\text{ dBFS}$ ($0.7$), followed by hyperbolic tangent compression approaching $0\text{ dBFS}$ ($1.0$):
  $$y = 0.7 + 0.3 \cdot \tanh\left(\frac{x - 0.7}{0.3}\right), \quad x > 0.7$$
  Prevents harsh digital overs and clipping distortion.

---

## 8. Smart Render Cache

The render cache generates pre-rendered intermediate video segments for complex effect stacks:
- **Deterministic Cache Keys**: Computed via SHA-256 over:
  - Source media URI and checksum.
  - Trim range ($\text{source\_in}, \text{source\_out}$).
  - Speed multiplier and time-remapping curves.
  - Effect stack parameters and active shaders.
  - Output viewport resolution.
- **Selective Invalidation**: When a clip is modified, only cache segments tied to that specific `clip_id` are invalidated. All other cached segments on the timeline remain valid.
- **Quota & LRU Eviction**: Default 2 GB storage limit. Automatically purges oldest accessed segments when new cache files are generated.

---

## 9. Transactional Persistence & Crash Recovery

Project files are saved using an atomic write pattern:
1. Serialize project state to JSON.
2. Write full payload to `<project_id>.tmp`.
3. Flush to disk via `sync_all()`.
4. Perform an atomic filesystem rename `<project_id>.tmp` $\to$ `<project_id>.pbproj`.

If Android terminates the application process during a write, the `.tmp` file is safely discarded upon restart, and the previously committed `.pbproj` file loads with 100% data integrity.
