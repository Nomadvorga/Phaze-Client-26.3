#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

// One quad for the shape shaders, which shade by gl_FragCoord. Corners come in the order of a
// QUADS primitive, already transformed by the CPU matrix.
layout(std140) uniform PhazeQuad {
    vec4 Corner[4];
};

void main() {
    // Strip order 0, 1, 3, 2: both triangles keep the facing the quad's triangles had.
    int corner = gl_VertexIndex ^ (gl_VertexIndex >> 1);
    gl_Position = ProjMat * ModelViewMat * vec4(Corner[corner].xyz, 1.0);
}
