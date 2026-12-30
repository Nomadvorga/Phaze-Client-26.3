#version 330 compatibility
uniform sampler2D colortex0;
in vec2 probeTexcoord;

void main() {
    gl_FragData[0] = texture(colortex0, probeTexcoord);
}
