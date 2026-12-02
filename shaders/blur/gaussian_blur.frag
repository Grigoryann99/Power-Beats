#version 300 es
precision highp float;

in vec2 vTexCoord;
out vec4 fragColor;

uniform sampler2D uTexture;
uniform vec2 uTexelOffset; // (1.0/width, 0.0) for horizontal pass, (0.0, 1.0/height) for vertical pass
uniform float uRadius;

// 9-tap separable Gaussian weights (normalized sum = 1.0)
const float weights[5] = float[](0.227027, 0.1945946, 0.1216216, 0.054054, 0.016216);

void main() {
    vec4 result = texture(uTexture, vTexCoord) * weights[0];
    vec2 step = uTexelOffset * uRadius;

    for (int i = 1; i < 5; ++i) {
        vec2 offset = step * float(i);
        result += texture(uTexture, vTexCoord + offset) * weights[i];
        result += texture(uTexture, vTexCoord - offset) * weights[i];
    }

    fragColor = result;
}
