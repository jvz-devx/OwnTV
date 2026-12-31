#version 300 es
// Glow level 0 tile fragment shader (two active planet edges while the old planet fades).
precision highp float;

in highp vec2 P;

uniform highp sampler2D S;
uniform mediump sampler2D L;
uniform mediump sampler2D G;
uniform highp vec4 eA[2];
uniform highp vec4 eL;
uniform vec4 eB[2];

out vec4 o;

float ed(highp vec2 pt, highp vec4 a, highp vec2 l) {
    highp vec2 p = pt - a.xy;
    highp float sq = dot(p, p) * a.z + 2.0 * dot(p, l);
    return sq / (sqrt(max(1.0 + sq * a.z, 0.0)) + 1.0);
}

void main() {
    highp vec2 uv = vec2(P.x / 1920.0, 1.0 - P.y / 1080.0);
    vec4 s = texture(S, uv);
    highp float d = ed(P, eA[0], eL.xy);
    float e = clamp(d * 0.8 + 0.5, 0.0, 1.0);
    float ad = abs(d);
    float ln = exp(-ad * eB[0].z) * eA[0].w;
    float v = mix(s.r, s.g, e)
        + s.a * (mix(0.60, 0.50, e) * exp(-ad * (d < 0.0 ? eB[0].x : eB[0].y)) * eA[0].w + eB[0].w * ln);
    highp float d2 = ed(P, eA[1], eL.zw);
    float a2 = abs(d2);
    v += s.a * (0.5 * exp(-a2 * (d2 < 0.0 ? eB[1].x : eB[1].y)) + eB[1].w * exp(-a2 * eB[1].z));
    float r = texelFetch(G, ivec2(P) & 255, 0).r;
    float g = r * 2.0 - 1.0;
    v *= smoothstep(0.001, 0.024, v);
    v = max(v + g * (1.0 - 0.6 * ln) * 1.25 * v * (0.1 / (v + 0.1) + 0.11), 0.0);
    vec3 c = texture(L, vec2(v * 0.3333333, s.b)).rgb;
    // One step of the screen of noise per channel, so slow dark light shows no steps and no patches of colour.
    vec3 n = fract(r * vec3(9.7, 13.3, 17.9)) - 0.5;
    o = vec4(c + n * min(c + 0.0039, 0.0078), 0.0);
}
