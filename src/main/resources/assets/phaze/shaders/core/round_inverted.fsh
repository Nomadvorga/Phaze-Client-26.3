#version 330
#extension GL_ARB_separate_shader_objects : require

layout(std140) uniform PhazeParams {
    vec4 radius;
    vec2 size;
    vec2 location;
    float softness;
};

layout(location = 0) out vec4 fragColor;

float roundedBoxSDF(vec2 center, vec2 size, vec4 radius) {
    radius.xy = (center.x > 0.0) ? radius.xy : radius.zw;
    radius.x  = (center.y > 0.0) ? radius.x : radius.y;

    vec2 q = abs(center) - size + radius.x;
    return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - radius.x;
}

void main() {
    float distance = roundedBoxSDF(gl_FragCoord.xy - location - (size / 2.0), size / 2.0, radius);

    float smoothedAlpha = 1.0 - smoothstep(-1.0, softness + 1.0, distance);

    fragColor = vec4(1.0, 1.0, 1.0, smoothedAlpha);
}

