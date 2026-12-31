#version 300 es
// Glow level 1 far-tile vertex shader: lit tiles away from both crisp edges read precomputed color + grain.
precision highp float;
precision mediump sampler2D;

layout(location = 0) in vec2 q;
layout(location = 1) in vec2 c;

uniform sampler2D M;
uniform sampler2D S;
uniform float side;

out highp vec2 P;
out mediump vec2 w;

void main() {
    vec4 m = texelFetch(M, ivec2(c), 0);
    bool on = m.r > 0.5 && m.g < 0.5 && m.b < 0.5;
    P = (c + q) * 40.0;
    vec3 a = textureLod(S, vec2(P.x / 1920.0, 1.0 - P.y / 1080.0), 0.0).rgb;
    float n = 0.125 / (max(a.r, a.g) + 0.11) + 0.12;
    w = vec2(2.0 * n, 1.0 - n);
    vec2 g = on ? P : vec2(-400.0);
    gl_Position = vec4((g.x / 960.0 - 1.0) * side, 1.0 - g.y / 540.0, 0.0, 1.0);
}
