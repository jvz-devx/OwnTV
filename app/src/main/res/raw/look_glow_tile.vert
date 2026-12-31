#version 300 es
// Glow level 0 tile vertex shader: 48x27 grid of 40x40 tiles, culling empty tiles off-screen.
precision highp float;
precision highp sampler2D;

layout(location = 0) in vec2 q;
layout(location = 1) in vec2 c;

uniform sampler2D S;
uniform vec4 eA[2];
uniform vec4 eL;
uniform float side;

out highp vec2 P;

float ed(highp vec2 pt, highp vec4 a, highp vec2 l) {
    highp vec2 p = pt - a.xy;
    highp float sq = dot(p, p) * a.z + 2.0 * dot(p, l);
    return sq / (sqrt(max(1.0 + sq * a.z, 0.0)) + 1.0);
}

void main() {
    float m = 0.0;
    for (int j = 0; j < 3; j++) {
        for (int i = 0; i < 3; i++) {
            vec2 p = (c + vec2(float(i), float(j)) * 0.5) * 40.0;
            vec4 s = textureLod(S, vec2(p.x / 1920.0, 1.0 - p.y / 1080.0), 0.0);
            float d = ed(p, eA[0], eL.xy);
            float e = ed(p, eA[1], eL.zw);
            m = max(m, d < -1.0 ? s.r : d > 1.0 ? s.g : max(s.r, s.g));
            if (abs(d) < 34.0) m = max(m, s.a);
            if (eA[1].w > 0.003 && abs(e) < 34.0) m = 1.0;
        }
    }
    P = (c + q) * 40.0;
    vec2 g = m > 0.0036 ? P : vec2(-400.0);
    gl_Position = vec4((g.x / 960.0 - 1.0) * side, 1.0 - g.y / 540.0, 0.0, 1.0);
}
