#version 300 es
precision highp float;

in vec2 vTexCoord;
out vec4 fragColor;

uniform sampler2D uTexture;

// Temporal Transform Motion Blur
// Represents the exposure interval defined by Shutter Angle:
// Velocity vector computed from difference of transform matrix at [t - shutter, t + shutter]
uniform vec2 uTransformVelocity; // Screen-space velocity vector in UV space
uniform float uShutterAngle;     // In degrees (standard: 180.0)
uniform int uSampleCount;        // Quality level: e.g. 8, 12, 16
uniform float uCenterBias;       // Bias temporal integration towards exposure center (-1.0 to 1.0)
uniform float uEffectMix;        // Blend with unblurred source (0.0 to 1.0)

void main() {
    vec4 baseColor = texture(uTexture, vTexCoord);
    if (length(uTransformVelocity) < 0.0001 || uSampleCount <= 1 || uEffectMix <= 0.0) {
        fragColor = baseColor;
        return;
    }

    // Shutter angle scales the exposure integration window (180 deg = 0.5 frame exposure)
    float shutterScale = uShutterAngle / 360.0;
    vec2 totalStreak = uTransformVelocity * shutterScale;

    vec4 accumColor = vec4(0.0);
    float totalWeight = 0.0;

    int halfSamples = uSampleCount / 2;

    for (int i = -halfSamples; i <= halfSamples; ++i) {
        float normalizedStep = float(i) / float(halfSamples);
        vec2 sampleOffset = totalStreak * normalizedStep;

        // Temporal center bias weighting
        float distFromCenter = abs(normalizedStep);
        float weight = exp(-distFromCenter * (2.0 + uCenterBias));

        vec2 sampleCoord = clamp(vTexCoord + sampleOffset, vec2(0.0), vec2(1.0));
        accumColor += texture(uTexture, sampleCoord) * weight;
        totalWeight += weight;
    }

    vec4 motionBlurred = accumColor / max(totalWeight, 0.0001);
    fragColor = mix(baseColor, motionBlurred, clamp(uEffectMix, 0.0, 1.0));
}
