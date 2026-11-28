#ifndef MINECRAFT_GLOBALS_GLSL
#define MINECRAFT_GLOBALS_GLSL

// Vanilla's block followed by the world colour correction of each target and the World Animator parameters
// (see GlobalSettingsUniformWorldColorMixin). PhazeChunkAnim: xyz = slide direction, w = mode.
layout(std140) uniform Globals {
    ivec3 CameraBlockPos;
    float GlintAlpha;
    vec3 CameraOffset;
    float GameTime;
    vec2 ScreenSize;
    int MenuBlurRadius;
    int UseRgss;
    vec4 PhazeBlockColor;
    vec4 PhazeBlockParams;
    vec4 PhazeFluidColor;
    vec4 PhazeFluidParams;
    vec4 PhazePlayerColor;
    vec4 PhazePlayerParams;
    vec4 PhazeEntityColor;
    vec4 PhazeEntityParams;
    vec4 PhazeChunkAnim;
};

#endif
