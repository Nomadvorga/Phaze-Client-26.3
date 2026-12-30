#version 330 compatibility
// Original Phaze test fixture. No Iris internal names are supplied by this pack.
out vec2 probeTexcoord;
out vec4 probeVertexColor;

void main() {
    gl_Position = gl_ModelViewProjectionMatrix * gl_Vertex;
    probeTexcoord = (gl_TextureMatrix[0] * gl_MultiTexCoord0).xy;
    probeVertexColor = gl_Color;
}
