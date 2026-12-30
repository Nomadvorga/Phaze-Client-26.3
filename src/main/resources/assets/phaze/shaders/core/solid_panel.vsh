#version 330
#extension GL_ARB_separate_shader_objects : require
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>
#include <phaze:common.glsl>
layout(std140) uniform PhazeParams {
    vec4 PanelFill;
    vec4 PanelBorder;
    vec4 Radius;
    vec2 Size;
    float BorderThickness;
};
layout(std140) uniform PhazeQuad { vec4 Corner[4]; };
layout(location = 0) out vec2 PanelCoord;
void main() {
    int corner = gl_VertexIndex ^ (gl_VertexIndex >> 1);
    gl_Position = ProjMat * ModelViewMat * vec4(Corner[corner].xyz, 1.0);
    PanelCoord = rvertexcoord(corner) * (Size + vec2(1.0)) - vec2(0.5);
}
