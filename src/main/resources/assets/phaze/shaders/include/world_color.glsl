#ifndef PHAZE_WORLD_COLOR_GLSL
#define PHAZE_WORLD_COLOR_GLSL

vec3 phazeBrightness(vec3 value, float brightness) {
    if (brightness > 0.0) {
        return mix(value, vec3(1.0), clamp(brightness, 0.0, 1.0));
    }
    if (brightness < 0.0) {
        return value * (1.0 + clamp(brightness, -1.0, 0.0));
    }
    return value;
}

// tint = rgb multipliers; params = (saturation, brightness, active, unused)
vec4 phazeApply(vec4 color, vec4 tint, vec4 params) {
    if (params.z < 0.5) {
        return color;
    }

    vec3 rgb = color.rgb * max(tint.rgb, vec3(0.0));
    float gray = dot(clamp(rgb, 0.0, 1.0), vec3(0.2126, 0.7152, 0.0722));
    rgb = mix(vec3(gray), rgb, clamp(params.x, 0.0, 2.0));
    rgb = phazeBrightness(rgb, params.y);

    return vec4(max(rgb, vec3(0.0)), color.a);
}

// The same correction as the CPU applies to a vertex colour, clamps included.
vec4 phazeApplyVertexColor(vec4 color, vec4 tint, vec4 params) {
    if (params.z < 0.5) {
        return color;
    }

    vec3 rgb = clamp(color.rgb * tint.rgb, 0.0, 1.0);
    float gray = dot(rgb, vec3(0.2126, 0.7152, 0.0722));
    rgb = clamp(gray + (rgb - gray) * params.x, 0.0, 1.0);
    rgb = phazeBrightness(rgb, params.y);

    return vec4(clamp(rgb, 0.0, 1.0), color.a);
}

#endif
