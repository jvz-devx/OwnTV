#version 300 es
// Glow level 1 finished color in the small picture (240x135 RGB10_A2, square root so the dark end keeps its steps), read
// once by far tiles. No noise here: a pixel of this picture is 8 pixels of the screen.
precision highp float;
precision mediump sampler2D;

uniform sampler2D S;
uniform sampler2D L;
uniform vec4 eA[2];
uniform vec4 eL;
uniform vec4 eB[2];

in vec2 s;
out vec4 o;

float ed(highp vec2 P, highp vec4 a, highp vec2 l) {
    highp vec2 p = P - a.xy;
    highp float sq = dot(p, p) * a.z + 2.0 * dot(p, l);
    return sq / (sqrt(max(1.0 + sq * a.z, 0.0)) + 1.0);
}

void main() {
    vec2 P = vec2(s.x, 1.0 - s.y) * vec2(1920.0, 1080.0);
    vec4 c = texture(S, s);
    c.rg *= c.rg * 2.0;
    c.a *= 1.5;
    float d = ed(P, eA[0], eL.xy);
    float e = clamp(d * 0.12 + 0.5, 0.0, 1.0);
    float ad = abs(d);
    float v = mix(c.r, c.g, e) + c.a * mix(0.60, 0.50, e) * exp(-ad * (d < 0.0 ? eB[0].x : eB[0].y)) * eA[0].w;
    if (eA[1].w > 0.5) {
        float d2 = ed(P, eA[1], eL.zw);
        float a2 = abs(d2);
        v += c.a * (0.5 * exp(-a2 * (d2 < 0.0 ? eB[1].x : eB[1].y)) + 0.24 * exp(-a2 * 0.14));
    }
    v *= smoothstep(0.001, 0.024, v);
    o = vec4(sqrt(texture(L, vec2(v * 0.3333333, c.b)).rgb), 1.0);
}
