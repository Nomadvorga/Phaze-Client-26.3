#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>
#include <phaze:common.glsl>
#include <phaze:blur_params.glsl>

// Corners in the order of a QUADS primitive, already transformed by the CPU matrix.
layout(std140) uniform PhazeQuad {
    vec4 Corner[4];
};

layout(location = 0) out vec2 FragCoord;

void main() {
    // Strip order 0, 1, 3, 2: both triangles keep the facing the quad's triangles had.
    int corner = gl_VertexIndex ^ (gl_VertexIndex >> 1);
    gl_Position = ProjMat * ModelViewMat * vec4(Corner[corner].xyz, 1.0);
    FragCoord = (rvertexcoord(corner) * (Size + 2.0 * MaskPadding) - MaskPadding) / max(Size, vec2(0.001));
}
