#version 300 es
precision highp float;

uniform vec4 bx;
uniform float flipX;

out highp vec2 uv;

void main() {
    vec2 a = vec2(float(gl_VertexID & 1), float(gl_VertexID >> 1));
    vec2 p = bx.xy + a * bx.zw;
    uv = p / vec2(1920.0, 1080.0);
    gl_Position = vec4((p.x / 960.0 - 1.0) * flipX, 1.0 - p.y / 540.0, 0.0, 1.0);
}
