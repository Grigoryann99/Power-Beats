#version 300 es
precision highp float;

in vec2 vTexCoord;
out vec4 fragColor;

uniform sampler2D uTexture;

// Crop margins in normalized coordinates [0.0, 1.0]
uniform float uCropLeft;
uniform float uCropTop;
uniform float uCropRight;
uniform float uCropBottom;
uniform float uOpacity; // 0.0 to 1.0

void main() {
    // Check crop boundaries
    if (vTexCoord.x < uCropLeft || vTexCoord.x > (1.0 - uCropRight) ||
        vTexCoord.y < uCropTop  || vTexCoord.y > (1.0 - uCropBottom)) {
        discard;
    }

    vec4 color = texture(uTexture, vTexCoord);
    color.a *= clamp(uOpacity, 0.0, 1.0);
    fragColor = color;
}
