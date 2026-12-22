#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>
#include <phaze:common.glsl>
#include <phaze:blur_params.glsl>

layout(std140) uniform PhazeQuad {
    vec4 Corner[4];
};

layout(location = 0) out vec2 FragCoord;

void main() {
    int corner = gl_VertexIndex ^ (gl_VertexIndex >> 1);
    gl_Position = ProjMat * ModelViewMat * vec4(Corner[corner].xyz, 1.0);
    FragCoord = (rvertexcoord(corner) * (Size + 2.0 * MaskPadding) - MaskPadding) / max(Size, vec2(0.001));
}
