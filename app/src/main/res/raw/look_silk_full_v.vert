#version 300 es
precision highp float;

out highp vec2 uv;

void main() {
    vec2 a = vec2(float(gl_VertexID & 1), float(gl_VertexID >> 1)) * 2.0;
    uv = vec2(a.x, 1.0 - a.y);
    gl_Position = vec4(a * 2.0 - 1.0, 0.0, 1.0);
}
