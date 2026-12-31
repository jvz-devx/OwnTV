#version 300 es
precision mediump float;

in highp vec2 uv;
in highp float xPx;

uniform highp float time;
uniform mediump float a;
uniform mediump sampler2D T;

out vec4 o;

void main() {
    highp float r = floor(xPx / 18.5);
    highp float y = uv.y + (sin(time * 0.55 + r * 1.7) * 0.6 + sin(time * 0.31 + r * 2.9) * 0.4) * 0.045;
    o = vec4(texture(T, vec2(uv.x, clamp(y, 0.001, 0.999))).rgb, 1.0) * a;
}
