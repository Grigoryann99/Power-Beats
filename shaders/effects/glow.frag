#version 300 es
precision highp float;

in vec2 vTexCoord;
out vec4 fragColor;

uniform sampler2D uTexture;
uniform float uThreshold;  // Luma threshold above which glow triggers (0.0 to 1.0)
uniform float uIntensity;  // Glow amplification multiplier
uniform float uRadius;     // Glow bloom spread radius
uniform vec2 uTexelSize;   // 1.0 / resolution

const vec3 LUMA_REC709 = vec3(0.2126, 0.7152, 0.0722);

void main() {
    vec4 baseColor = texture(uTexture, vTexCoord);

    // Multi-tap bloom sample
    vec4 bloom = vec4(0.0);
    float samples = 0.0;

    for (float x = -2.0; x <= 2.0; x += 1.0) {
        for (float y = -2.0; y <= 2.0; y += 1.0) {
            vec2 offset = vec2(x, y) * uTexelSize * uRadius;
            vec4 col = texture(uTexture, vTexCoord + offset);
            float luma = dot(col.rgb, LUMA_REC709);

            // Extract highlights exceeding threshold
            if (luma > uThreshold) {
                float excess = (luma - uThreshold) / max(1.0 - uThreshold, 0.001);
                bloom += col * excess;
            }
            samples += 1.0;
        }
    }

    bloom = (bloom / samples) * uIntensity;
    // Screen / Additive blend
    vec3 result = 1.0 - (1.0 - baseColor.rgb) * (1.0 - clamp(bloom.rgb, 0.0, 1.0));

    fragColor = vec4(clamp(result, 0.0, 1.0), baseColor.a);
}
