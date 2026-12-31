#version 300 es
// Glow level 1 far-tile culling vertex shader: tiles away from both crisp edges read precomputed color + grain.
precision highp float;
precision mediump sampler2D;

layout(location = 0) in vec2 q;
layout(location = 1) in vec2 c;

uniform sampler2D S;
uniform vec4 eA[2];
uniform vec4 eL;
uniform float side;

out highp vec2 P;
out mediump vec2 w;

float ed(highp vec2 pt, highp vec4 a, highp vec2 l) {
    highp vec2 p = pt - a.xy;
    highp float sq = dot(p, p) * a.z + 2.0 * dot(p, l);
    return sq / (sqrt(max(1.0 + sq * a.z, 0.0)) + 1.0);
}

void main() {
    vec2 x = (c + 0.5) * 40.0;
    bool near = eA[0].w > 0.5 && abs(ed(x, eA[0], eL.xy)) < 56.0;
    bool other = eA[1].w > 0.5 && abs(ed(x, eA[1], eL.zw)) < 56.0;
    vec4 m = vec4(0.0);
    for (int j = 0; j < 3; j++) {
        for (int i = 0; i < 3; i++) {
            vec2 p = (c + vec2(float(i), float(j)) * 0.5) * 40.0;
            m = max(m, textureLod(S, vec2(p.x / 1920.0, 1.0 - p.y / 1080.0), 0.0));
        }
    }
    bool on = !near && !other && max(m.r, max(m.g, m.a)) > 0.004;
    vec2 y = (c + q) * 40.0;
    vec3 a = textureLod(S, vec2(y.x / 1920.0, 1.0 - y.y / 1080.0), 0.0).rgb;
    float n = 0.125 / (max(a.r, a.g) + 0.11) + 0.12;
    w = vec2(2.0 * n, 1.0 - n);
    P = y;
    vec2 g = on ? P : vec2(-400.0);
    gl_Position = vec4((g.x / 960.0 - 1.0) * side, 1.0 - g.y / 540.0, 0.0, 1.0);
}
