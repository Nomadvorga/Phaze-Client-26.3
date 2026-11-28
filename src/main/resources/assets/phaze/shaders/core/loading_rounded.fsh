#version 330
#extension GL_ARB_separate_shader_objects : require

// A rounded box with an optional border, for the loading screen. Lengths are framebuffer pixels.
// std140 without padding holes: PhazeQuad passes these floats in this order.
layout(std140) uniform PhazeParams {
    vec4 Color;
    vec4 BorderColor;
    vec2 Size;
    float Radius;
    float BorderWidth;
};

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

float roundedDistance(vec2 point, vec2 halfSize, float radius) {
    vec2 q = abs(point) - halfSize + radius;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;
}

void main() {
    vec2 halfSize = Size * 0.5;
    float distance = roundedDistance((texCoord - 0.5) * Size, halfSize, Radius);
    float aa = max(fwidth(distance), 0.0001);
    float outer = clamp(0.5 - distance / aa, 0.0, 1.0);
    float inner = clamp(0.5 - (distance + BorderWidth) / aa, 0.0, 1.0);
    float border = BorderWidth > 0.0 ? outer - inner : 0.0;
    float body = BorderWidth > 0.0 ? inner : outer;
    // Combine the track and its border before straight-alpha compositing.
    float alpha = Color.a * body + BorderColor.a * border;
    vec3 rgb = (Color.rgb * Color.a * body + BorderColor.rgb * BorderColor.a * border)
               / max(alpha, 0.000001);
    fragColor = vec4(rgb, alpha);
}
