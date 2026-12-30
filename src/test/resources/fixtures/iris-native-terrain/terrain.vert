#version 330 core
out float v_PhazeWorldColorFluid;

uniform samplerBuffer u_PhazeChunkAnim;
uniform vec4 u_PhazeChunkAnimParams;

mat4 iris_undoRevZ(mat4 p) {
	p[0][2] = p[0][3] - 2.0f * p[0][2];
	p[1][2] = p[1][3] - 2.0f * p[1][2];
	p[2][2] = p[2][3] - 2.0f * p[2][2];
	p[3][2] = p[3][3] - 2.0f * p[3][2];
	return p;
}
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
layout(location = 1) in uvec4 a_LightAndData;
layout(location = 0) in vec4 a_Color;
layout(location = 3) in uvec2 a_TexCoord;
layout(location = 2) in uvec2 a_Position;
layout(std140) uniform iris_SodiumPushConstants {
	vec3 iris_RegionOffset;
	int iris_CurrentTime;
	uint iris_RegionID;
};
vec3 _vert_position;
vec2 _vert_tex_diffuse_coord;
vec2 _vert_tex_diffuse_coord_bias;
vec2 _vert_tex_light_coord;
vec4 _vert_color;
const uint POSITION_BITS = 20u;
const uint POSITION_MAX_COORD = 1u << POSITION_BITS;
const uint TANGENT_W_BIT = 16u;
const uint POSITION_MAX_VALUE = POSITION_MAX_COORD - 1u;
const uint TEXTURE_BITS = 15u;
const uint TEXTURE_MAX_COORD = 1u << TEXTURE_BITS;
const uint TEXTURE_MAX_VALUE = TEXTURE_MAX_COORD - 1u;
const float VERTEX_SCALE = 32.0f / POSITION_MAX_COORD;
const float VERTEX_OFFSET = -8.0f;
float mc_chunkFade;
uint _draw_id;
vec3 irs_Normal;
vec4 irs_Tangent;
const uint MATERIAL_USE_MIP_OFFSET = 0u;
uvec3 _deinterleave_u20x3(uvec2 data) {
	uvec3 hi = (uvec3(data.x) >> uvec3(0u, 10u, 20u)) & 0x3ffu;
	uvec3 lo = (uvec3(data.y) >> uvec3(0u, 10u, 20u)) & 0x3ffu;
	return (hi << 10u) | lo;
}
vec2 _get_texcoord() {
	return vec2(a_TexCoord & TEXTURE_MAX_VALUE) / float(TEXTURE_MAX_COORD);
}
vec2 _get_texcoord_bias() {
	return mix(vec2(-1.0f), vec2(1.0f), bvec2(a_TexCoord >> TEXTURE_BITS));
}
uniform isamplerBuffer u_SectionTimeInfo;
void _vert_init() {
	_vert_position = ((_deinterleave_u20x3(a_Position) * VERTEX_SCALE) + VERTEX_OFFSET);
	_vert_tex_diffuse_coord = _get_texcoord();
	_vert_tex_diffuse_coord_bias = _get_texcoord_bias();
	_vert_tex_light_coord = vec2(a_LightAndData.xy);
	_vert_color = a_Color;
	_draw_id = a_LightAndData[3];
    v_PhazeWorldColorFluid = (_vert_color.a < 0.999) ? 1.0 : 0.0;
    if (v_PhazeWorldColorFluid > 0.5) { _vert_color.a = 1.0; }
	int chunkId = int(_draw_id);
	int chunkFade = texelFetch(u_SectionTimeInfo, int((iris_RegionID * 256u) + uint(chunkId))).r;
	float fade = clamp(float(iris_CurrentTime - chunkFade) * u_FadePeriodInv, 0.0f, 1.0f);
	mc_chunkFade = (chunkFade < 0) ? 1.0f : fade;
}
uvec3 _get_relative_chunk_coord(uint pos) {
	return uvec3(pos) >> uvec3(5u, 0u, 2u) & uvec3(7u, 3u, 7u);
}
vec3 _get_draw_translation(uint pos) {
	return _get_relative_chunk_coord(pos) * vec3(16.0f);
}
vec4 getVertexPosition() {
	return vec4((_vert_position + iris_RegionOffset + _get_draw_translation(_draw_id)) - u_CameraOffset, 1.0f);
}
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
vec4 iris_FrontColor;
 float iris_FogFragCoord;
out vec2 probeTexcoord;
out vec4 probeVertexColor;
uniform mat4 iris_LightmapTextureMatrix;
void iris_depthMain() {
	_vert_init();
    if (u_PhazeChunkAnimParams.w != 0.0) {
        int phazeAnimIndex = int(iris_RegionID * 256u + _draw_id);
        float phazeAnim = phazeAnimIndex < textureSize(u_PhazeChunkAnim)
            ? texelFetch(u_PhazeChunkAnim, phazeAnimIndex).r
            : 0.0;
        if (u_PhazeChunkAnimParams.w == 2.0) {
            mc_chunkFade = 1.0 - phazeAnim;
        }
        if (u_PhazeChunkAnimParams.w == 1.0) {
            _vert_position += u_PhazeChunkAnimParams.xyz * phazeAnim;
        } else if (u_PhazeChunkAnimParams.w == 3.0 && phazeAnim > 0.0) {
            _vert_position = mix(vec3(8.0), _vert_position, 1.0 - phazeAnim);
        }
    }

	iris_FogFragCoord = 0.0f;
	gl_Position = (iris_undoRevZ(u_ProjectionMatrix) * u_ModelViewMatrix) * getVertexPosition();
	probeTexcoord = (mat4(1.0f) * vec4((_vert_tex_diffuse_coord_bias * u_TexCoordShrink) + _vert_tex_diffuse_coord, 0.0f, 1.0f)).xy;
	probeVertexColor = _vert_color;
}
void main() {
	iris_depthMain();
	gl_Position.z = 0.5f * (gl_Position.w - gl_Position.z);
}
