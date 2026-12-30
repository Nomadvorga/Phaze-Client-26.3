#version 330 compatibility
// Original pass-through presentation stage.
out vec2 probeTexcoord;

void main() {
    gl_Position = ftransform();
    probeTexcoord = gl_MultiTexCoord0.xy;
}
