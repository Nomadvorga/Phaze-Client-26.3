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
    vec4 PanelFill;
    vec4 PanelBorder;
    float BorderThickness;
    int CompositePanel;
};
