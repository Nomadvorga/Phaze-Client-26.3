#version 330
#extension GL_ARB_separate_shader_objects : require

layout(std140) uniform PhazeParams {
    mat4 mvInverse;
    mat4 projInverse;
    mat4 prevModelView;
    mat4 prevProjection;
    vec3 cameraPos;
    float BlendFactor;
    vec3 prevCameraPos;
    float inverseSamples;
    vec2 view_res;
    float handDepthThreshold;
    int motionBlurSamples;
    int halfSamples;
    int blurAlgorithm;
};

uniform sampler2D Sampler0;
uniform sampler2D Sampler1;

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

#define rcp(x) (1.0 / (x))

vec3 reproject(vec3 screen_pos) {
#ifdef RENDERPEARL_DEPTH_IS_ZERO_TO_ONE
    vec3 ndc = vec3(screen_pos.xy * 2.0 - 1.0, screen_pos.z);
#else
    vec3 ndc = screen_pos * 2.0 - 1.0;
#endif
    vec4 view_pos4 = projInverse * vec4(ndc, 1.0);
    if (abs(view_pos4.w) < 0.00001) {
        return vec3(screen_pos.xy, -1.0);
    }
    vec3 view_pos = view_pos4.xyz / view_pos4.w;

    vec3 world_pos = (mvInverse * vec4(view_pos, 1.0)).xyz + (cameraPos - prevCameraPos);
    vec4 prev_proj = prevProjection * (prevModelView * vec4(world_pos, 1.0));
    if (abs(prev_proj.w) < 0.00001) {
        return vec3(screen_pos.xy, -1.0);
    }

    vec3 projected = prev_proj.xyz / prev_proj.w;
#ifdef RENDERPEARL_DEPTH_IS_ZERO_TO_ONE
    return vec3(projected.xy * 0.5 + 0.5, projected.z);
#else
    return projected * 0.5 + 0.5;
#endif
}

vec2 clampLength(vec2 velocity) {
    float lenSq = dot(velocity, velocity);
    return (lenSq > 0.16) ? velocity * (0.4 * inversesqrt(lenSq)) : velocity;
}

float noise(vec2 pos) {
    return fract(52.9829189 * fract(0.06711056 * pos.x + 0.00583715 * pos.y));
}

void main() {
    ivec2 texel = ivec2(gl_FragCoord.xy);
    vec4 source = texture(Sampler0, texCoord);

    float depth = texelFetch(Sampler1, texel, 0).x;
    
    if (depth < handDepthThreshold) {
        fragColor = source;
        return;
    }
    
    vec3 previousPosition = reproject(vec3(texCoord, depth));
    if (previousPosition.z < 0.0) {
        fragColor = source;
        return;
    }

    vec2 velocity = texCoord - previousPosition.xy;
    velocity = clampLength(velocity);

    vec2 totalOffset = BlendFactor * velocity;

    vec2 safeResolution = max(view_res, vec2(1.0));
    vec2 spanPixels = totalOffset * safeResolution;
    if (dot(spanPixels, spanPixels) < 0.0625) {
        fragColor = source;
        return;
    }

    int samples = clamp(motionBlurSamples, 1, 32);
    float safeInverseSamples = (inverseSamples > 0.0)
            ? inverseSamples
            : 1.0 / float(samples);
    vec2 baseStep = totalOffset * safeInverseSamples;

    vec3 color_sum = vec3(0.0);
    vec2 seed = texCoord * safeResolution;

    bool centerBlur = blurAlgorithm != 0;
    for (int i = 0; i < samples; ++i) {
        float fi = float(i);

        float jitter = noise(seed + vec2(fi, fi * 1.4));
        float offset_centered = fi - halfSamples;
        float sample_index = centerBlur ? offset_centered : fi;
        float sample_offset = sample_index + jitter;

        vec2 pos = texCoord + sample_offset * baseStep;
        vec3 sampleColor = texture(Sampler0, pos).rgb;

        color_sum += sampleColor * sampleColor;
    }
    fragColor = vec4(sqrt(color_sum * safeInverseSamples), 1.0);
}
