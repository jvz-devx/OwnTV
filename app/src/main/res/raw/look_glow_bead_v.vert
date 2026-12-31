#version 300 es
// Glow transition spark quad vertex shader.
precision highp float;

uniform vec4 bx;
uniform float side;

out highp vec2 uv;

void main() {
    int i = gl_VertexID;
    vec2 a = vec2(i == 1 || i > 3 ? 1.0 : 0.0, i == 2 || i == 3 || i == 5 ? 1.0 : 0.0);
    vec2 p = bx.xy + a * bx.zw;
    uv = p / vec2(1920.0, 1080.0);
    gl_Position = vec4((p.x / 960.0 - 1.0) * side, 1.0 - p.y / 540.0, 0.0, 1.0);
}
