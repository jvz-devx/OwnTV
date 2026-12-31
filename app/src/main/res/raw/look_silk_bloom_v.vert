#version 300 es
precision highp float;

uniform vec2 sp[17];
uniform float flipX;

out highp vec2 uv;

void main() {
    int r = gl_VertexID / 6;
    int i = gl_VertexID % 6;
    vec2 a = vec2(i == 1 || i > 3 ? 1.0 : 0.0, i == 2 || i == 3 || i == 5 ? 1.0 : 0.0);
    vec2 p = vec2(mix(sp[r].x, sp[r].y, a.x), min(1080.0, (float(r) + a.y) * 64.0));
    uv = p / vec2(1920.0, 1080.0);
    gl_Position = vec4((p.x / 960.0 - 1.0) * flipX, 1.0 - p.y / 540.0, 0.0, 1.0);
}
