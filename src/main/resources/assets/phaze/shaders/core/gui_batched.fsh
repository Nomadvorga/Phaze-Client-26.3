#version 330
#extension GL_ARB_separate_shader_objects : require


layout(location = 0) in vec4 vColor;
layout(location = 1) in vec2 vTexCoord;
layout(location = 2) in vec2 vGlobalPos;
layout(location = 3) flat in vec4 vShapeA;
layout(location = 4) flat in vec4 vShapeB;
layout(location = 5) flat in vec4 vShapeC;
layout(location = 6) flat in vec4 vOutlineColor;
layout(location = 7) flat in vec4 vClip;
layout(location = 8) flat in vec4 vEffects;

uniform sampler2D Sampler0;
uniform sampler2D Sampler1;
uniform sampler2D Sampler2;
uniform sampler2D Sampler3;
uniform sampler2D Sampler4;
uniform sampler2D Sampler5;
uniform sampler2D Sampler6;
uniform sampler2D Sampler7;

layout(location = 0) out vec4 fragColor;

vec4 sampleSlot(int slot, vec2 uv, vec2 dx, vec2 dy) {
    if (slot == 0) return textureGrad(Sampler0, uv, dx, dy);
    if (slot == 1) return textureGrad(Sampler1, uv, dx, dy);
    if (slot == 2) return textureGrad(Sampler2, uv, dx, dy);
    if (slot == 3) return textureGrad(Sampler3, uv, dx, dy);
    if (slot == 4) return textureGrad(Sampler4, uv, dx, dy);
    if (slot == 5) return textureGrad(Sampler5, uv, dx, dy);
    if (slot == 6) return textureGrad(Sampler6, uv, dx, dy);
    return textureGrad(Sampler7, uv, dx, dy);
}

vec2 slotSize(int slot) {
    if (slot == 0) return vec2(textureSize(Sampler0, 0));
    if (slot == 1) return vec2(textureSize(Sampler1, 0));
    if (slot == 2) return vec2(textureSize(Sampler2, 0));
    if (slot == 3) return vec2(textureSize(Sampler3, 0));
    if (slot == 4) return vec2(textureSize(Sampler4, 0));
    if (slot == 5) return vec2(textureSize(Sampler5, 0));
    if (slot == 6) return vec2(textureSize(Sampler6, 0));
    return vec2(textureSize(Sampler7, 0));
}

float roundedBoxSDF(vec2 center, vec2 halfSize, vec4 radius) {
    radius.xy = (center.x > 0.0) ? radius.xy : radius.zw;
    radius.x  = (center.y > 0.0) ? radius.x : radius.y;

    vec2 q = abs(center) - halfSize + radius.x;
    return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - radius.x;
}

float median(vec3 color) {
    return max(min(color.r, color.g), min(max(color.r, color.g), color.b));
}

vec4 shadeRect() {
    vec2 halfSize = vShapeA.zw / 2.0;
    vec2 center = gl_FragCoord.xy - vShapeA.xy - halfSize;

    float thickness = vShapeC.z;
    float softness = vShapeC.w;

    float sdf = roundedBoxSDF(center, halfSize, vShapeB);
    if (thickness <= 0.0) {
        float fillCoverage = 1.0 - smoothstep(-1.0, softness + 1.0, sdf);
        return vec4(vColor.rgb, vColor.a * fillCoverage);
    }

    float distanceAA = length(vec2(dFdx(sdf), dFdy(sdf)));
    float aa = max(max(distanceAA, softness), 1.0E-4);
    float halfAa = aa * 0.5;
    float shapeCoverage = 1.0 - smoothstep(-halfAa, halfAa, sdf);
    float strokeWidth = max(thickness - aa, 0.0);
    float fillCoverage = 1.0 - smoothstep(-strokeWidth - halfAa, -strokeWidth + halfAa, sdf);
    float borderCoverage = max(shapeCoverage - fillCoverage, 0.0);
    float borderAlpha = vOutlineColor.a * borderCoverage;
    float fillAlpha = vColor.a * max(shapeCoverage - borderAlpha, 0.0);
    float outputAlpha = borderAlpha + fillAlpha;
    vec3 premultiplied = vOutlineColor.rgb * borderAlpha + vColor.rgb * fillAlpha;
    return vec4(outputAlpha > 0.0 ? premultiplied / outputAlpha : vec3(0.0), outputAlpha);
}

// Source HUD panel coverage: one mask shared by fill and inset subpixel stroke.
vec4 shadePanel() {
    vec2 halfSize = vShapeA.zw * 0.5;
    vec2 center = halfSize - vTexCoord * vShapeA.zw;
    vec4 radius = vShapeB;
    radius.xy = center.x > 0.0 ? radius.xy : radius.wz;
    radius.x = center.y > 0.0 ? radius.x : radius.y;
    vec2 q = abs(center) - halfSize + radius.x;
    float distance = min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - radius.x;
    float coverage = 1.0 - smoothstep(-0.5, 0.5, distance);
    if (vOutlineColor.a > 0.0 && vShapeC.z > 0.0) {
        float inner = 1.0 - smoothstep(-0.5, 0.5, distance + vShapeC.z);
        float stroke = (coverage - inner) * vOutlineColor.a;
        if (stroke > 0.0) {
            float weight = (coverage - stroke) * vColor.a;
            float alpha = weight + stroke;
            return vec4((vColor.rgb * weight + vOutlineColor.rgb * stroke) / max(alpha, 0.00001), alpha);
        }
    }
    return vec4(vColor.rgb, vColor.a * coverage);
}

vec4 shadeMsdf(int slot, vec2 dx, vec2 dy, vec2 texelWidth) {
    float dist = median(sampleSlot(slot, vTexCoord, dx, dy).rgb) - 0.5 + vShapeB.z;
    vec2 unitRange = vec2(vShapeA.w) / slotSize(slot);
    vec2 screenTexSize = vec2(1.0) / max(texelWidth, vec2(1.0e-6));
    float pixels = max(0.5 * dot(unitRange, screenTexSize), 1.0);
    float smoothness = max(vShapeB.w, 1.0e-6);
    float alpha = smoothstep(-smoothness, smoothness, dist * pixels);
    vec4 color = vec4(vColor.rgb, vColor.a * alpha);
    int flags = int(vEffects.w + 0.5);
    if ((flags & 1) != 0) {
        color = mix(vOutlineColor, vColor, alpha);
        color.a *= smoothstep(-smoothness, smoothness, (dist + vShapeC.z) * pixels);
    }
    if ((flags & 2) != 0 && vEffects.z > 0.0) {
        float normalizedX = (vGlobalPos.x - vShapeC.w) / vEffects.z;
        color.a *= 1.0 - smoothstep(vEffects.x, max(vEffects.y, vEffects.x + 1.0e-6), normalizedX);
    }
    if (vShapeA.z > 0.0) {
        float leftRamp = smoothstep(0.0, vShapeA.z, vGlobalPos.x - vShapeA.x);
        float rightRamp = smoothstep(0.0, vShapeA.z, vShapeA.y - vGlobalPos.x);
        color.a *= mix(1.0, leftRamp, vShapeB.x) * mix(1.0, rightRamp, vShapeB.y);
    }
    return color;
}

void main() {
    vec2 dx = dFdx(vTexCoord);
    vec2 dy = dFdy(vTexCoord);
    vec2 texelWidth = fwidth(vTexCoord);

    int kind = int(vShapeC.x + 0.5);
    int slot = int(vShapeC.y + 0.5);
    if (kind == 0) {
        fragColor = shadeRect();
    } else if (kind == 3) {
        fragColor = shadePanel();
    } else if (kind == 1) {
        fragColor = shadeMsdf(slot, dx, dy, texelWidth);
    } else {
        vec4 color = sampleSlot(slot, vTexCoord, dx, dy) * vColor;
        fragColor = color;
    }
    // Keep derivative helper lanes alive until every shape has finished shading.
    if (gl_FragCoord.x < vClip.x || gl_FragCoord.y < vClip.y
            || gl_FragCoord.x >= vClip.z || gl_FragCoord.y >= vClip.w || fragColor.a == 0.0) discard;
}
