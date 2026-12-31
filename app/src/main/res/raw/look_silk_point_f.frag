#version 300 es
precision mediump float;

in highp vec2 uv;

uniform highp vec4 g;
uniform vec4 col;

out vec4 o;

void main() {
    highp vec2 d = (uv * vec2(1920.0, 1080.0) - g.xy) / g.zw;
    float l = dot(d, d);
    float f = max(0.0, 1.0 - l);
    o = vec4(col.rgb * col.a * (f * f * f * 0.20 + exp(-l * 22.0) * 0.30 * f + exp(-l * 160.0) * 0.9), 0.0);
}
