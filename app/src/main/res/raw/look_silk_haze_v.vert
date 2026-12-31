#version 300 es
precision highp float;

uniform vec4 g;
uniform float flipX;

out mediump vec2 d;
out highp vec2 n;

void main() {
    int i = gl_VertexID;
    int k = i % 3;
    float a = (float(i / 3) + float(k) + 0.5) * 0.7853982;
    vec2 p = g.xy + (k == 0 ? vec2(0.0) : vec2(cos(a), sin(a)) * 0.974) * g.zw;
    d = (p - g.xy) / g.zw;
    n = p / 256.0;
    gl_Position = vec4((p.x / 960.0 - 1.0) * flipX, 1.0 - p.y / 540.0, 0.0, 1.0);
}
