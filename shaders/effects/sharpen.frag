#version 300 es
precision highp float;

in vec2 vTexCoord;
out vec4 fragColor;

uniform sampler2D uTexture;
uniform float uSharpenStrength; // 0.0 (bypass) to 2.0 (high detail)
uniform vec2 uTexelSize;        // 1.0 / resolution

void main() {
    vec4 center = texture(uTexture, vTexCoord);

    // 5-tap Laplacian high-pass filter
    vec4 top    = texture(uTexture, vTexCoord + vec2(0.0, uTexelSize.y));
    vec4 bottom = texture(uTexture, vTexCoord - vec2(0.0, uTexelSize.y));
    vec4 left   = texture(uTexture, vTexCoord - vec2(uTexelSize.x, 0.0));
    vec4 right  = texture(uTexture, vTexCoord + vec2(uTexelSize.x, 0.0));

    vec4 laplacian = center * 4.0 - (top + bottom + left + right);
    vec4 sharpened = center + laplacian * uSharpenStrength;

    fragColor = vec4(clamp(sharpened.rgb, 0.0, 1.0), center.a);
}
