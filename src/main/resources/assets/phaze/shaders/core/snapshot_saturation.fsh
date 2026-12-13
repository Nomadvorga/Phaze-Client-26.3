#version 330
#extension GL_ARB_separate_shader_objects : require

// Paired with quad_tex.vsh. CornerRadius is measured in normalized UV units.
layout(std140) uniform PhazeParams {
    vec4 vertexColor;
    float Saturation;
    float CornerRadius;
};

uniform sampler2D Sampler0;
layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

void main() {
    vec4 pixel = texture(Sampler0, texCoord);
    float luminance = dot(pixel.rgb, vec3(0.2126, 0.7152, 0.0722));
    // Muted silver preserves detail and avoids crushing the icon into black.
    vec3 silver = vec3(luminance * 0.65 + 0.16);
    fragColor = vec4(mix(silver, pixel.rgb, Saturation), pixel.a) * vertexColor;
    if (CornerRadius > 0.0) {
        vec2 q = abs(texCoord - 0.5) - vec2(0.5 - CornerRadius);
        float distance = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - CornerRadius;
        fragColor.a *= 1.0 - smoothstep(-fwidth(distance), fwidth(distance), distance);
    }
}
