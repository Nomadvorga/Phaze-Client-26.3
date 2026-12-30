#version 330
#extension GL_ARB_separate_shader_objects : require

layout(std140) uniform PhazeParams {
    vec4 TargetAndSourceSize;
    vec4 Bounds[31];
};

layout(location = 0) out vec2 texCoord;

void main() {
    vec4 bounds = Bounds[gl_InstanceIndex];
    vec2 corner = vec2(float(gl_VertexIndex >> 1), float(gl_VertexIndex & 1));
    vec2 pixel = mix(bounds.xy, bounds.zw, corner);
    vec2 position = pixel / TargetAndSourceSize.xy;
    vec2 uv = pixel / TargetAndSourceSize.zw;
    gl_Position = vec4(position.x * 2.0 - 1.0, 1.0 - position.y * 2.0, 0.0, 1.0);
    texCoord = vec2(uv.x, 1.0 - uv.y);
}
