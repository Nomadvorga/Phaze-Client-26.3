#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec2 UV0;
layout(location = 2) in vec4 Color;
layout(location = 0) flat out vec2 Blur;
layout(location = 1) flat out vec4 Tint;
layout(location = 2) noperspective out vec2 sceneUv;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    // Screen coordinates stay exact even when a reduced source has an odd-sized parent.
    sceneUv = gl_Position.xy / gl_Position.w * 0.5 + 0.5;
    Blur = UV0;
    Tint = Color;
}
