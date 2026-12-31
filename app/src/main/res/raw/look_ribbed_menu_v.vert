#version 300 es
precision highp float;

uniform float colFrom;
uniform float flipX;

out highp vec2 uv;
out highp float xPx;

void main() {
    vec2 a = vec2(float(gl_VertexID & 1), float(gl_VertexID >> 1));
    float px = a.x * colFrom;
    uv = a;
    xPx = px;
    gl_Position = vec4((px / 960.0 - 1.0) * flipX, 1.0 - a.y * 2.0, 0.0, 1.0);
}
