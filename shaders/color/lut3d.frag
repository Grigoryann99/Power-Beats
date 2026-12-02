#version 300 es
precision highp float;

in vec2 vTexCoord;
out vec4 fragColor;

uniform sampler2D uTexture;
uniform highp sampler3D uLut3D;
uniform float uIntensity; // 0.0 (bypass) to 1.0 (full effect)
uniform float uLutSize;   // e.g. 33.0

void main() {
    vec4 baseColor = texture(uTexture, vTexCoord);
    vec3 rgb = clamp(baseColor.rgb, 0.0, 1.0);

    // Coordinate mapping with half-texel offset for trilinear interpolation
    vec3 scale = vec3((uLutSize - 1.0) / uLutSize);
    vec3 offset = vec3(0.5 / uLutSize);
    vec3 lutCoord = rgb * scale + offset;

    vec3 gradedRgb = texture(uLut3D, lutCoord).rgb;
    vec3 finalRgb = mix(rgb, gradedRgb, clamp(uIntensity, 0.0, 1.0));

    fragColor = vec4(finalRgb, baseColor.a);
}
