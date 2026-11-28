#version 330
#extension GL_ARB_separate_shader_objects : require

// The vanilla position_tex_color shader for a quad of one color: color is the vertex color,
// modulator the ColorModulator.
// std140 without padding holes: PhazeQuad passes these floats in this order.
layout(std140) uniform PhazeParams {
    vec4 color;
    vec4 modulator;
};

uniform sampler2D Sampler0;

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

void main() {
    vec4 texel = texture(Sampler0, texCoord) * color;
    if (texel.a == 0.0) {
        discard;
    }
    fragColor = texel * modulator;
}
