#version 330 compatibility
// Original textured terrain fixture; textures are the game's current block atlas.
uniform sampler2D gtexture;
in vec2 probeTexcoord;
in vec4 probeVertexColor;
/* DRAWBUFFERS:0 */

void main() {
    vec4 sampled = texture(gtexture, probeTexcoord) * probeVertexColor;
    if (sampled.a < 0.1) discard;
    gl_FragData[0] = sampled;
}
