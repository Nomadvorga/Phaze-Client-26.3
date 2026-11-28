#version 330
#extension GL_ARB_separate_shader_objects : require

// One white MSDF glyph for the loading screen.
// std140 without padding holes: PhazeQuad passes these floats in this order.
layout(std140) uniform PhazeParams {
    vec2 AtlasSize;
    float DistanceRange;
    float Alpha;
};

uniform sampler2D Sampler0;

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

float median(vec3 value) {
    return max(min(value.r, value.g), min(max(value.r, value.g), value.b));
}

void main() {
    // The RGB median, not the MTSDF alpha channel, reconstructs sharp MSDF corners.
    float distance = median(texture(Sampler0, texCoord).rgb) - 0.5;
    vec2 unitRange = vec2(DistanceRange) / AtlasSize;
    vec2 screenTexSize = 1.0 / max(fwidth(texCoord), vec2(0.000001));
    float screenRange = max(0.5 * dot(unitRange, screenTexSize), 1.0);
    float coverage = clamp(distance * screenRange + 0.5, 0.0, 1.0);
    fragColor = vec4(1.0, 1.0, 1.0, coverage * Alpha);
}
