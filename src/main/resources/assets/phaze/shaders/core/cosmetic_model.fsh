#version 330
#extension GL_ARB_separate_shader_objects : require

// The catalog thumbnail of a cosmetic model: what the entity shader gave it at full light with no overlay
// and no fog. The cutout looks at the texture alone, like the entity shader's.
#include <minecraft:dynamictransforms.glsl>

uniform sampler2D Sampler0;

layout(location = 0) in vec2 texCoord0;
layout(location = 1) in vec4 vertexColor;

layout(location = 0) out vec4 fragColor;

void main() {
    vec4 color = texture(Sampler0, texCoord0);
    if (color.a < 0.1) {
        discard;
    }
    fragColor = color * vertexColor * ColorModulator;
}
