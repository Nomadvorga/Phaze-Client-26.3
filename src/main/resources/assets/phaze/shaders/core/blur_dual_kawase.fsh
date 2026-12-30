#version 330
#extension GL_ARB_separate_shader_objects : require

layout(location = 0) in vec2 texCoord;

uniform sampler2D Sampler0;
layout(std140) uniform PhazeParams {
    vec2 TexelSize;
    float Offset;
    int Downsample;
};

layout(location = 0) out vec4 fragColor;

vec3 sampleDown(vec2 uv, vec2 o) {
    vec3 c = texture(Sampler0, uv).rgb * 4.0;
    c += texture(Sampler0, uv + vec2( o.x,  o.y)).rgb;
    c += texture(Sampler0, uv + vec2(-o.x,  o.y)).rgb;
    c += texture(Sampler0, uv + vec2( o.x, -o.y)).rgb;
    c += texture(Sampler0, uv + vec2(-o.x, -o.y)).rgb;
    return c / 8.0;
}

vec3 sampleUp(vec2 uv, vec2 o) {
    vec3 c = vec3(0.0);
    c += texture(Sampler0, uv + vec2(-2.0 * o.x,  0.0)).rgb;
    c += texture(Sampler0, uv + vec2(-o.x,  o.y)).rgb * 2.0;
    c += texture(Sampler0, uv + vec2( 0.0,  2.0 * o.y)).rgb;
    c += texture(Sampler0, uv + vec2( o.x,  o.y)).rgb * 2.0;
    c += texture(Sampler0, uv + vec2( 2.0 * o.x,  0.0)).rgb;
    c += texture(Sampler0, uv + vec2( o.x, -o.y)).rgb * 2.0;
    c += texture(Sampler0, uv + vec2( 0.0, -2.0 * o.y)).rgb;
    c += texture(Sampler0, uv + vec2(-o.x, -o.y)).rgb * 2.0;
    return c / 12.0;
}

void main() {
    if (Offset <= 0.0) {
        fragColor = vec4(texture(Sampler0, texCoord).rgb, 1.0);
        return;
    }
    vec2 o = TexelSize * max(0.0, Offset);
    vec3 color = (Downsample == 1) ? sampleDown(texCoord, o) : sampleUp(texCoord, o);
    fragColor = vec4(color, 1.0);
}
