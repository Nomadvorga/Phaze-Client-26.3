#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

// quad.vsh with a texture coordinate per corner.
layout(std140) uniform PhazeQuad {
    vec4 Corner[4];
    vec4 CornerUv[4];
};

layout(location = 0) out vec2 texCoord;

void main() {
    // Strip order 0, 1, 3, 2: both triangles keep the facing the quad's triangles had.
    int corner = gl_VertexIndex ^ (gl_VertexIndex >> 1);
    texCoord = CornerUv[corner].xy;
    gl_Position = ProjMat * ModelViewMat * vec4(Corner[corner].xyz, 1.0);
}
