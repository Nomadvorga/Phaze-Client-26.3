#version 330
#extension GL_ARB_separate_shader_objects : require

// Copies the pixel rectangle Source of Sampler0 onto the pixel rectangle Target of the target,
// scaling between them: what glBlitFramebuffer did. The sampler decides the filter.
// std140 without padding holes: PhazePass passes these values in this order.
layout(std140) uniform PhazeParams {
    vec4 Source;
    vec4 Target;
};

uniform sampler2D Sampler0;

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

void main() {
    vec2 pixel = Source.xy + (gl_FragCoord.xy - Target.xy) * (Source.zw / Target.zw);
    fragColor = texture(Sampler0, pixel / vec2(textureSize(Sampler0, 0)));
}
