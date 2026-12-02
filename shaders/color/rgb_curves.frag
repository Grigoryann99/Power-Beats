#version 300 es
precision highp float;

in vec2 vTexCoord;
out vec4 fragColor;

uniform sampler2D uTexture;
// 256x4 2D texture storing baked curve lookup tables:
// Row 0: Master curve, Row 1: Red curve, Row 2: Green curve, Row 3: Blue curve
uniform sampler2D uCurveLut;

const vec3 LUMA_REC709 = vec3(0.2126, 0.7152, 0.0722);

void main() {
    vec4 baseColor = texture(uTexture, vTexCoord);
    vec3 rgb = clamp(baseColor.rgb, 0.0, 1.0);

    // Sample Master curve (Row 0: y = 0.125)
    float masterR = texture(uCurveLut, vec2(rgb.r, 0.125)).r;
    float masterG = texture(uCurveLut, vec2(rgb.g, 0.125)).r;
    float masterB = texture(uCurveLut, vec2(rgb.b, 0.125)).r;
    rgb = vec3(masterR, masterG, masterB);

    // Sample individual color curves:
    // Red (Row 1: y = 0.375)
    rgb.r = texture(uCurveLut, vec2(rgb.r, 0.375)).r;
    // Green (Row 2: y = 0.625)
    rgb.g = texture(uCurveLut, vec2(rgb.g, 0.625)).r;
    // Blue (Row 3: y = 0.875)
    rgb.b = texture(uCurveLut, vec2(rgb.b, 0.875)).r;

    fragColor = vec4(clamp(rgb, 0.0, 1.0), baseColor.a);
}
