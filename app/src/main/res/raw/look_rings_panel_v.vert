#version 300 es
precision highp float;
uniform vec2 colX;
uniform float side;

void main() {
    int i = gl_VertexID;
    float x = (i == 1 || i > 3) ? colX.y : colX.x;
    float y = (i == 2 || i == 3 || i == 5) ? 1.0 : -1.0;
    gl_Position = vec4((x / 960.0 - 1.0) * side, y, 0.0, 1.0);
}
