// Parameters of phaze:core/blur, shared by its vertex and fragment stage.
// std140 without padding holes: Blur passes these values in this order.
layout(std140) uniform PhazeParams {
    vec4 Radius;
    vec4 TintColor;
    vec4 Color;
    vec2 Size;
    vec2 MaskPadding;
    vec2 BlurScreenSize;
    float Smoothness;
    float BlurRadius;
    float FrameMix;
    int BlurMode;
    int RectMask;
};
