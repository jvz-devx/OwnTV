#version 300 es
precision highp float;
precision highp int;

layout(location = 0) in vec2 q;

uniform highp sampler2D R;
uniform mediump sampler2D LUT;
uniform int row;
uniform float side;
uniform float T;
uniform float seed;
uniform float pool;
uniform float padScale;
uniform vec2 roll;
uniform vec3 flashCol;

out vec4 a;
out vec4 b;
out vec3 na;
out vec3 nb;
out vec3 nc;
out vec3 sh;
out vec3 wt;
out vec3 br;
out float v;
out float run;

const float NN = 71.0;

float hs(vec2 p) {
    p = fract(p * vec2(0.1031, 0.1030));
    p += dot(p, p.yx + 33.33);
    return fract((p.x + p.y) * p.x);
}

float vn(vec2 p) {
    vec2 i = floor(p);
    vec2 f = p - i;
    f = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);
    return mix(
        mix(hs(i), hs(i + vec2(1.0, 0.0)), f.x),
        mix(hs(i + vec2(0.0, 1.0)), hs(i + vec2(1.0, 1.0)), f.x),
        f.y
    ) * 2.0 - 1.0;
}

vec3 slow(vec2 at, vec2 f, vec2 o) {
    vec2 p = at * f + o;
    vec2 i = floor(p);
    vec2 f0 = p - i;
    vec2 k = f0 * f0 * f0 * (f0 * (f0 * 6.0 - 15.0) + 10.0);
    vec2 d = 60.0 * f0 * f0 * (f0 * (f0 - 2.0) + 1.0) * f;
    float a0 = hs(i);
    float b0 = hs(i + vec2(1.0, 0.0));
    float c0 = hs(i + vec2(0.0, 1.0));
    float e0 = hs(i + vec2(1.0, 1.0));
    return vec3(
        mix(mix(a0, b0, k.x), mix(c0, e0, k.x), k.y) * 2.0 - 1.0,
        d * vec2(mix(b0 - a0, e0 - c0, k.y), mix(c0 - a0, e0 - b0, k.x))
    );
}

vec4 atR(int i, int k) {
    return texelFetch(R, ivec2(clamp(i, 0, 71), row * 3 + k), 0);
}

vec4 linR(float g, int k) {
    int i = int(g);
    return mix(atR(i, k), atR(i + 1, k), g - float(i));
}

void line(float g, out vec4 p, out vec2 t) {
    int i = int(min(g, NN - 1e-3));
    float f = g - float(i);
    float e = 1.0 - f;
    vec4 a0 = atR(i - 1, 0);
    vec4 b0 = atR(i, 0);
    vec4 c0 = atR(i + 1, 0);
    vec4 d0 = atR(i + 2, 0);
    p = (a0 * e * e * e + b0 * (3.0 * f * f * f - 6.0 * f * f + 4.0) + c0 * (3.0 * e * e * e - 6.0 * e * e + 4.0) + d0 * f * f * f) / 6.0;
    t = (-a0 * e * e + b0 * (3.0 * f * f - 4.0 * f) + c0 * (1.0 + 2.0 * f - 3.0 * f * f) + d0 * f * f).xy * -0.5;
    t = length(t) < 1e-3 ? vec2(1.0, 0.0) : normalize(t);
}

vec3 lutc(float t, float hue) {
    t = clamp(t, 0.004, 0.996);
    float h = smoothstep(0.25, 0.75, hue);
    float bd = 4.0 * hue * (1.0 - hue);
    bd *= bd;
    return textureLod(LUT, vec2(t, 0.25 + 0.5 * h), 0.0).rgb * (1.0 - 0.4 * bd) + flashCol * bd * (0.06 + 0.42 * t);
}

void main() {
    float g = q.x;
    float k = q.y;
    vec4 p;
    vec2 t;
    line(g, p, t);
    vec4 r1 = linR(min(g, NN - 1e-3), 1);
    vec4 r2 = linR(min(g, NN - 1e-3), 2);
    vec2 n = vec2(-t.y, t.x) * side;
    vec2 w = -n;
    a = vec4(w, cos(p.w), sin(p.w));
    b = vec4(r2.x, p.z * 0.5, r1.y, r1.w);
    v = (k * 2.0 - 1.0) * padScale;
    vec2 P = vec2(b.x + 3.0, v + 0.006);
    na = slow(P, vec2(0.00255, 0.55), vec2(seed, T * 0.05));
    nb = slow(P, vec2(0.00442, 0.85), vec2(8.0 + seed, -T * 0.07));
    nc = slow(P, vec2(0.00187, 0.65), vec2(21.0, seed + T * 0.04));
    run = 0.62 + 0.38 * vn(vec2(b.x * 0.0031 + seed * 2.0 + T * 0.06, v * 0.8));
    sh = lutc(0.62, b.z) * b.w * 0.22;
    wt = mix(vec3(0.36, 0.66, 1.0), vec3(0.24, 0.85, 1.25), b.z);
    wt.xy *= mix(1.0, smoothstep(-1.0, 0.3, v), b.z);
    float rx = (g / NN - roll.x - 0.10 * v) / 0.12;
    float ry = (g / NN - roll.x - 0.17 - 0.13 * v) / 0.07;
    br = vec3(
        (exp(-rx * rx) + 0.45 * exp(-ry * ry)) * roll.y,
        mix(1.0, mix(0.42, 1.0, smoothstep(8.0, 56.0, b.y)), b.z),
        v
    );
    if (pool > 0.0) {
        float px = (g / NN - roll.x) / 0.24;
        float B0 = exp(-px * px) * pool;
        float py = (v + 0.05 - 0.06 * px) / 0.42;
        float m = exp(-py * py);
        br.z = v - B0 * 0.25 * sin(clamp((v + 0.05) * 2.6, -3.1416, 3.1416));
        nb.x -= B0 * m * 0.75;
        nc.x -= B0 * 0.30 * smoothstep(0.1, 0.6, v);
        br.x *= 0.35 + 0.65 * m;
        wt.xy *= 1.0 - 0.8 * smoothstep(0.2, 0.7, px) * (1.0 - smoothstep(-0.7, 0.1, v));
    }
    gl_Position = vec4(g / NN * 2.0 - 1.0, (float(row) + k) * 0.25 * 2.0 - 1.0, 0.0, 1.0);
}
