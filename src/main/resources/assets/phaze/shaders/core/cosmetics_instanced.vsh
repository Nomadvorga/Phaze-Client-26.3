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

#ifndef OIT_ALPHA_ONLY
uniform sampler2D Sampler1;
#ifndef EMISSIVE
uniform sampler2D Sampler2;
#endif
#endif
layout(std140) uniform PhazeBones { vec4 BoneData[1024]; };

layout(location = 0) out float sphericalVertexDistance;
layout(location = 1) out float cylindricalVertexDistance;
layout(location = 2) out vec4 vertexPerFaceColorBack;
layout(location = 3) out vec4 vertexPerFaceColorFront;
layout(location = 4) out vec4 lightMapColor;
layout(location = 5) out vec4 overlayColor;
layout(location = 6) out vec2 texCoord0;
layout(location = 8) flat out int phazeWorldColorTarget;

void main() {
    phazeWorldColorTarget = 0;
    int base = 1 + gl_InstanceIndex * int(BoneData[0].x) + BoneIndex * 7;
    vec4 info = BoneData[base + 6];
    if (info.w < 0.0) {
        gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
        sphericalVertexDistance = cylindricalVertexDistance = 0.0;
        vertexPerFaceColorBack = vertexPerFaceColorFront = lightMapColor = overlayColor = vec4(0.0);
        texCoord0 = UV0;
        return;
    }
    vec4 model0 = BoneData[base];
    vec4 model1 = BoneData[base + 1];
    vec4 model2 = BoneData[base + 2];
    vec3 normal0 = BoneData[base + 3].xyz;
    vec3 normal1 = BoneData[base + 4].xyz;
    vec3 normal2 = BoneData[base + 5].xyz;
    vec4 local = vec4(Position, 1.0);
    vec3 position = vec3(dot(model0, local), dot(model1, local), dot(model2, local));
    vec3 normal = vec3(dot(normal0, Normal), dot(normal1, Normal), dot(normal2.xyz, Normal));
    float lengthSq = dot(normal, normal);
    if (abs(lengthSq - 1.0) > 0.001 && lengthSq > 0.0000000001) normal *= inversesqrt(lengthSq);
    normal = trunc(clamp(normal, -1.0, 1.0) * 127.0) / 127.0;
    gl_Position = ProjMat * ModelViewMat * vec4(position, 1.0);
    sphericalVertexDistance = fog_spherical_distance(position);
    cylindricalVertexDistance = fog_cylindrical_distance(position);
    vec4 tint = vec4(vec3(info.z), info.w);
#ifdef OIT_ALPHA_ONLY
    vertexPerFaceColorBack = vertexPerFaceColorFront = tint;
    lightMapColor = overlayColor = vec4(1.0);
#else
    vec2 light = minecraft_compute_light(Light0_Direction, Light1_Direction, normal);
    vertexPerFaceColorBack = minecraft_mix_light_separate(-light, tint);
    vertexPerFaceColorFront = minecraft_mix_light_separate(light, tint);
#ifndef EMISSIVE
    lightMapColor = sample_lightmap(Sampler2, ivec2(info.xy));
#endif
    overlayColor = texelFetch(Sampler1, ivec2(0, 10), 0);
#endif
    texCoord0 = UV0;
}
