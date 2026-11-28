#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>

layout(location = 0) in float sphericalVertexDistance;
layout(location = 1) in float cylindricalVertexDistance;

layout(location = 0) out vec4 fragColor;

// The sky fog of 1.21.4: a smooth ramp over the fog's cylindrical range.
void main() {
    float fogValue = 0.0;
    if (cylindricalVertexDistance >= FogRenderDistanceEnd) {
        fogValue = 1.0;
    } else if (cylindricalVertexDistance > FogRenderDistanceStart) {
        fogValue = smoothstep(FogRenderDistanceStart, FogRenderDistanceEnd, cylindricalVertexDistance);
    }
    fragColor = vec4(mix(ColorModulator.rgb, FogColor.rgb, fogValue * FogColor.a), ColorModulator.a);
}
