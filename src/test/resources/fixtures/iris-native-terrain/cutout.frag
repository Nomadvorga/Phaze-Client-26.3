#version 330 core
layout(std140) uniform u_Globals {
	mat4 u_ProjectionMatrix;
	mat4 u_ModelViewMatrix;
	vec4 u_FogColor;
	vec3 u_CameraOffset;
	vec2 u_EnvironmentFog;
	vec2 u_RenderFog;
	vec2 u_TexelSize;
	vec2 u_TexCoordShrink;
	float u_FadePeriodInv;
	bool u_UseRGSS;
};
uniform float iris_FogDensity;
uniform float iris_FogStart;
uniform float iris_FogEnd;
uniform vec4 iris_FogColor;
struct iris_FogParameters {
	vec4 color;
	float density;
	float start;
	float end;
	float scale;
};
iris_FogParameters irisInt_Fog = iris_FogParameters(iris_FogColor, iris_FogDensity, iris_FogStart, iris_FogEnd, 1.0f / (iris_FogEnd - iris_FogStart));
uniform float iris_currentAlphaTest;
layout(location = 0) out vec4 iris_FragData0;
uniform sampler2D gtexture;
in vec2 probeTexcoord;
in vec4 probeVertexColor;
uniform mat4 iris_LightmapTextureMatrix;
void main() {
	vec4 sampled = texture(gtexture, probeTexcoord) * probeVertexColor;
	if (sampled.a < 0.1f) discard;
	iris_FragData0 = sampled;
	if (!(iris_FragData0.a > iris_currentAlphaTest)) {
		discard;
	}
}
