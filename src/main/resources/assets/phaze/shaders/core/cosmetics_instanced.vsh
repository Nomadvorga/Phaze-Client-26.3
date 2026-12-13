#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:light.glsl>
#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>
#include <minecraft:sample_lightmap.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec2 UV0;
layout(location = 2) in vec3 Normal;
layout(location = 3) in int BoneIndex;
layout(location = 4) in vec4 InstanceColor;
layout(location = 5) in ivec2 InstanceLight;
layout(location = 6) in ivec2 InstanceOverlay;
layout(location = 7) in int PaletteOffset;

uniform sampler2D Sampler1;
uniform sampler2D Sampler2;
uniform samplerBuffer BoneData;

// Match the lit, overlay-enabled entity.fsh interface.
layout(location = 0) out float sphericalVertexDistance;
layout(location = 1) out float cylindricalVertexDistance;
layout(location = 2) out vec4 vertexColor;
layout(location = 4) out vec4 lightMapColor;
layout(location = 5) out vec4 overlayColor;
layout(location = 6) out vec2 texCoord0;
layout(location = 8) flat out int phazeWorldColorTarget;

void main() {
    int row = InstanceOverlay.y;
    phazeWorldColorTarget = (row == 4 || row == 11) ? 1 : ((row == 5 || row == 12) ? 2 : 0);
    int base = PaletteOffset + (BoneIndex >> 3) * 6;
    vec4 normal2 = texelFetch(BoneData, base + 5);
    // Exact power-of-two buckets and strict < match GeometryBatch.hidden, including zoom boundaries.
    int detail = BoneIndex & 7;
    if (detail > 0 && exp2(float(detail - 7)) < normal2.w) {
        gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
        sphericalVertexDistance = cylindricalVertexDistance = 0.0;
        vertexColor = lightMapColor = overlayColor = vec4(0.0);
        texCoord0 = UV0;
        return;
    }
    vec4 model0 = texelFetch(BoneData, base);
    vec4 model1 = texelFetch(BoneData, base + 1);
    vec4 model2 = texelFetch(BoneData, base + 2);
    vec3 normal0 = texelFetch(BoneData, base + 3).xyz;
    vec3 normal1 = texelFetch(BoneData, base + 4).xyz;
    vec4 local = vec4(Position, 1.0);
    vec3 position = vec3(dot(model0, local), dot(model1, local), dot(model2, local));
    vec3 normal = vec3(dot(normal0, Normal), dot(normal1, Normal), dot(normal2.xyz, Normal));
    float lengthSq = dot(normal, normal);
    if (abs(lengthSq - 1.0) > 0.001 && lengthSq > 0.0000000001) normal *= inversesqrt(lengthSq);
    // Preserve vanilla's signed-byte normals and therefore the same directional lighting.
    normal = trunc(clamp(normal, -1.0, 1.0) * 127.0) / 127.0;
    gl_Position = ProjMat * ModelViewMat * vec4(position, 1.0);
    sphericalVertexDistance = fog_spherical_distance(position);
    cylindricalVertexDistance = fog_cylindrical_distance(position);
    vertexColor = minecraft_mix_light(Light0_Direction, Light1_Direction, normal, InstanceColor);
    lightMapColor = sample_lightmap(Sampler2, InstanceLight);
    overlayColor = texelFetch(Sampler1, InstanceOverlay, 0);
    texCoord0 = UV0;
}
