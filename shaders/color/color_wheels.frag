#version 300 es
precision highp float;

in vec2 vTexCoord;
out vec4 fragColor;

uniform sampler2D uTexture;

// 3-Way Color Wheels
// RGB tints + Master luminance offsets
uniform vec3 uLift;    // Default vec3(0.0) -> range -1.0 to 1.0 (shadows)
uniform vec3 uGamma;   // Default vec3(1.0) -> range 0.1 to 4.0 (midtones)
uniform vec3 uGain;    // Default vec3(1.0) -> range 0.0 to 4.0 (highlights)
uniform vec3 uOffset;  // Default vec3(0.0) -> uniform pedestal

void main() {
    vec4 baseColor = texture(uTexture, vTexCoord);
    vec3 rgb = clamp(baseColor.rgb, 0.0, 1.0);

    // ASC-CDL inspired standard 3-way color wheels formulation:
    // 1. Lift (Shadows): shifts the black point while pinning 1.0
    rgb = rgb * (vec3(1.0) - uLift) + uLift;

    // 2. Gain (Highlights): multiplies highlights linearly
    rgb = rgb * uGain;

    // 3. Gamma (Midtones): power law curve
    // Clamping gamma to strictly positive to avoid division by zero
    vec3 safeGamma = max(uGamma, vec3(0.01));
    rgb = pow(clamp(rgb, 0.0, 1.0), vec3(1.0) / safeGamma);

    // 4. Offset: uniform additive shift across all values
    rgb += uOffset;

    fragColor = vec4(clamp(rgb, 0.0, 1.0), baseColor.a);
}
