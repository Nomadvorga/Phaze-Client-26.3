#version 330
#extension GL_ARB_separate_shader_objects : require

// std140 without padding holes: PhazeQuad.submit passes these floats in this order.
layout(std140) uniform PhazeParams {
    vec2 size;
    vec2 location;
    float radius;
    float thickness;
    float start;
    float end;
};

layout(location = 0) out vec4 fragColor;

#define PI 3.141592653589793
#define RAD 0.0174533

void main() {
    float startAngle = start * RAD;
    float endAngle = startAngle + min(end * RAD, PI * 2);

    float smoothThresh = 6.0 * (1.0 / length(size));
    vec2 centerPos = ((gl_FragCoord.xy - location) / size.xy) * 2.0 - 1.0;

    float dist = length(centerPos);
    float bandAlpha = smoothstep(radius, radius + smoothThresh, dist) * smoothstep(radius + thickness, (radius + thickness) - smoothThresh, dist);
    float angle = (atan(centerPos.y, centerPos.x) + PI);
    float angleAlpha = smoothstep(angle, angle - smoothThresh, startAngle - 0.1) * smoothstep(angle, angle + smoothThresh, endAngle + 0.1);

    // Р‘РµР»С‹Р№ С†РІРµС‚ РґР»СЏ РёРЅРІРµСЂСЃРёРё
    fragColor = vec4(1.0, 1.0, 1.0, bandAlpha * angleAlpha);
}

