#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

// One instance per batched GUI primitive, expanded into a 4-vertex triangle strip.
// Meta (Geom1.w): kind | texture slot << 3 | UV swap << 7.
// Kind: 0 = rounded rect, 1 = MSDF glyph or icon, 2 = plain texture.
//   rect:    ShapeA = rect base.xy + size.xy (framebuffer px), ShapeB = corner radii,
//            Params = thickness, softness, OutlineColor = outline color
//   msdf:    ShapeA = label fade left, right, width + atlas range,
//            ShapeB = fade strength left, right + thickness, smoothness
// Clip is the scissor box active at submission.

layout(location = 0) in vec4 Geom0;
layout(location = 1) in vec4 Geom1;
layout(location = 2) in vec4 Uv;
layout(location = 3) in vec4 Color0;
layout(location = 4) in vec4 Color1;
layout(location = 5) in vec4 Color2;
layout(location = 6) in vec4 Color3;
layout(location = 7) in vec4 ShapeA;
layout(location = 8) in vec4 ShapeB;
layout(location = 9) in vec2 Params;
layout(location = 10) in vec4 OutlineColor;
layout(location = 11) in ivec4 Clip;

layout(location = 0) out vec4 vColor;
layout(location = 1) out vec2 vTexCoord;
layout(location = 2) out vec2 vGlobalPos;
layout(location = 3) flat out vec4 vShapeA;
layout(location = 4) flat out vec4 vShapeB;
layout(location = 5) flat out vec4 vShapeC;
layout(location = 6) flat out vec4 vOutlineColor;
layout(location = 7) flat out vec4 vClip;

void main() {
    // Strip order (0,1) (0,0) (1,1) (1,0): both triangles share the (0,0)-(1,1) diagonal,
    // the split the indexed quads of the eager renderers use.
    vec2 st = vec2(float(gl_VertexIndex >> 1), float(1 - (gl_VertexIndex & 1)));
    vec2 position = Geom0.xy + st.x * Geom0.zw + st.y * Geom1.xy;

    int meta = int(Geom1.w + 0.5);
    vTexCoord = (meta & 128) != 0
            ? vec2(mix(Uv.x, Uv.z, st.y), mix(Uv.y, Uv.w, st.x))
            : mix(Uv.xy, Uv.zw, st);
    vColor = st.y < 0.5 ? (st.x < 0.5 ? Color0 : Color1) : (st.x < 0.5 ? Color2 : Color3);
    vGlobalPos = position;
    vShapeA = ShapeA;
    vShapeB = ShapeB;
    vShapeC = vec4(float(meta & 7), float((meta >> 3) & 15), Params);
    vOutlineColor = OutlineColor;
    vClip = vec4(Clip);
    gl_Position = ProjMat * ModelViewMat * vec4(position, Geom1.z, 1.0);
}
