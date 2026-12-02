#version 300 es
precision highp float;

in vec2 vTexCoord;
out vec4 fragColor;

uniform sampler2D uTexture;

// Primary Color Corrections
uniform float uExposure;     // In EV (-3.0 to +3.0), multiplier = pow(2.0, uExposure)
uniform float uContrast;     // Centered at 1.0 (0.0 to 2.0)
uniform float uPivot;        // Normalized pivot, default 0.435 (18% gray in sRGB)
uniform float uHighlights;   // -1.0 to 1.0
uniform float uShadows;      // -1.0 to 1.0
uniform float uWhites;       // -1.0 to 1.0
uniform float uBlacks;       // -1.0 to 1.0
uniform float uTemperature;  // -1.0 (cool/blue) to +1.0 (warm/orange)
uniform float uTint;         // -1.0 (green) to +1.0 (magenta)
uniform float uSaturation;   // 0.0 (monochrome) to 2.0 (saturated), 1.0 is default
uniform float uVibrance;     // Smart saturation boosting muted colors (-1.0 to +1.0)

// ITU-R BT.709 Luma coefficients
const vec3 LUMA_REC709 = vec3(0.2126, 0.7152, 0.0722);

// Linear <-> sRGB conversions
vec3 srgbToLinear(vec3 c) {
    return mix(c / 12.92, pow((c + 0.055) / 1.055, vec3(2.4)), step(0.04045, c));
}

vec3 linearToSrgb(vec3 c) {
    c = max(c, vec3(0.0));
    return mix(c * 12.92, 1.055 * pow(c, vec3(1.0 / 2.4)) - 0.055, step(0.0031308, c));
}

void main() {
    vec4 baseColor = texture(uTexture, vTexCoord);
    vec3 rgb = baseColor.rgb;

    // Convert to linear space for physically accurate light manipulation
    vec3 linearRgb = srgbToLinear(rgb);

    // 1. Exposure (in EV stops: 2^EV)
    linearRgb *= pow(2.0, uExposure);

    // 2. White Balance: Temperature & Tint
    // Color temperature adjusts along Planckian locus (warm/cool)
    linearRgb.r *= (1.0 + uTemperature * 0.2);
    linearRgb.b *= (1.0 - uTemperature * 0.2);
    // Tint adjusts orthogonal to temperature along Green/Magenta axis
    linearRgb.g *= (1.0 - uTint * 0.15);
    linearRgb.r *= (1.0 + uTint * 0.075);
    linearRgb.b *= (1.0 + uTint * 0.075);

    // Return to perceptual domain for contrast and tone curve shaping
    rgb = linearToSrgb(linearRgb);
    float luma = dot(rgb, LUMA_REC709);

    // 3. Contrast & Pivot
    rgb = (rgb - uPivot) * uContrast + uPivot;

    // 4. Tonal Zones: Shadows, Highlights, Whites, Blacks
    // High-precision smooth bell and ramp weighting
    float shadowWeight = clamp((0.5 - luma) * 2.0, 0.0, 1.0);
    float highlightWeight = clamp((luma - 0.5) * 2.0, 0.0, 1.0);
    float blackWeight = clamp((0.2 - luma) * 5.0, 0.0, 1.0);
    float whiteWeight = clamp((luma - 0.8) * 5.0, 0.0, 1.0);

    rgb += shadowWeight * uShadows * 0.25;
    rgb += highlightWeight * uHighlights * 0.25;
    rgb += blackWeight * uBlacks * 0.15;
    rgb += whiteWeight * uWhites * 0.15;

    // Recalculate luma for color adjustments
    luma = dot(rgb, LUMA_REC709);

    // 5. Saturation
    rgb = mix(vec3(luma), rgb, uSaturation);

    // 6. Vibrance (adaptive saturation: affects muted colors more than saturated ones)
    float maxComponent = max(rgb.r, max(rgb.g, rgb.b));
    float minComponent = min(rgb.r, min(rgb.g, rgb.b));
    float currentSat = maxComponent - minComponent;
    float vibranceFactor = uVibrance * (1.0 - currentSat);
    rgb = mix(vec3(luma), rgb, 1.0 + vibranceFactor);

    fragColor = vec4(clamp(rgb, 0.0, 1.0), baseColor.a);
}
