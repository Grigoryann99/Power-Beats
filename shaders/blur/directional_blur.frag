#version 300 es
precision highp float;

in vec2 vTexCoord;
out vec4 fragColor;

uniform sampler2D uTexture;
uniform float uAngle;      // In radians
uniform float uLength;     // Blur length in pixels
uniform vec2 uResolution;  // Viewport resolution

void main() {
    vec2 dir = vec2(cos(uAngle), sin(uAngle)) / uResolution;
    int samples = int(clamp(uLength, 1.0, 32.0));

    vec4 accum = vec4(0.0);
    float totalWeight = 0.0;

    for (int i = -samples; i <= samples; ++i) {
        float weight = 1.0 - abs(float(i)) / float(samples + 1);
        vec2 offset = dir * float(i);
        accum += texture(uTexture, vTexCoord + offset) * weight;
        totalWeight += weight;
    }

    fragColor = accum / max(totalWeight, 0.001);
}
