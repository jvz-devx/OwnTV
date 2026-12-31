#version 300 es
// Glow level 0 smoke dye step (480x270 RG16F): x = base color, y = film tint.
precision highp float;
precision highp sampler2D;

const vec2 D0 = vec2(-64.0, -36.0);
const vec2 DS = vec2(2048.0, 1152.0);

uniform vec4 U[10];
uniform float t;
uniform sampler2D V;
uniform sampler2D T;
uniform sampler2D N;
uniform float dt;
uniform float fade;
uniform float give;
uniform float rest;
uniform float outk;
uniform vec2 turn;
uniform vec4 puff;
uniform vec4 off;
uniform vec4 lo;

in vec2 s;
out vec4 o;

#define bA(b) U[b]
#define bB(b) U[2 + b]
#define bC(b) U[4 + b]
#define bO(b) U[8 + b]

float ed(highp vec2 P, highp vec4 a, highp vec2 l) {
    highp vec2 p = P - a.xy;
    highp float sq = dot(p, p) * a.z + 2.0 * dot(p, l);
    return sq / (sqrt(max(1.0 + sq * a.z, 0.0)) + 1.0);
}

float body(int b, vec2 P, out vec2 e, out float k, out float lit) {
    vec2 p = P - bA(b).xy;
    vec2 l = bB(b).xy;
    float c = bA(b).z;
    float a = dot(p, l);
    float sq = dot(p, p) * c + 2.0 * a;
    float d = sq / (sqrt(max(1.0 + sq * c, 0.0)) + 1.0);
    float z = 1.0 / max(1.0 + d * c, 1e-4);
    e = (p * c + l) * z;
    k = max(c * (d - a) * z, 0.0);
    lit = exp(-2.0 * k * (1.0 + 0.2 * k) * bB(b).z) * bA(b).w;
    return d;
}

float fire(int b, vec2 e, float d, float n, out float head) {
    float h = bB(b).w;
    head = 0.0;
    if (h < 0.001) return 0.0;
    if (h > 0.999) return 1.0;
    float a = abs(d);
    float z = 1.0 - dot(e, bC(b).xy);
    float g = sqrt(max(2.0 * z * (1.0 + 0.35 * z), 0.0));
    float q = (g - (h * 4.1 - 0.2)) / 0.13;
    head = exp(-q * q) * exp(-a / 14.0) * 4.0 * h * (1.0 - h);
    float q2 = bO(b).w;
    g += (n - 0.5) * q2 * smoothstep(0.0, 150.0, a);
    float f = 0.54 - 0.133 * q2 + a / 210.0;
    return smoothstep(-f, f, h * (3.9 + 2.0 * f) - f - g);
}

vec2 cr(vec2 uv) {
    vec2 z = vec2(480.0, 270.0);
    vec2 p = uv * z - 0.5;
    vec2 i = floor(p);
    vec2 f = p - i;
    vec2 w0 = f * (-0.5 + f * (1.0 - 0.5 * f));
    vec2 w1 = 1.0 + f * f * (-2.5 + 1.5 * f);
    vec2 w2 = f * (0.5 + f * (2.0 - 1.5 * f));
    vec2 w3 = f * f * (-0.5 + 0.5 * f);
    vec2 w = w1 + w2;
    vec2 a = (i - 0.5) / z;
    vec2 b = (i + 0.5 + w2 / w) / z;
    vec2 c = (i + 2.5) / z;
    vec4 r = texture(T, vec2(b.x, a.y)) * w.x * w0.y
        + texture(T, vec2(a.x, b.y)) * w0.x * w.y
        + texture(T, b) * w.x * w.y
        + texture(T, vec2(c.x, b.y)) * w3.x * w.y
        + texture(T, vec2(b.x, c.y)) * w.x * w3.y;
    float wt = w.x * w0.y + w0.x * w.y + w.x * w.y + w3.x * w.y + w.x * w3.y;
    return max(r.xy / wt, 0.0);
}

void main() {
    vec2 P = D0 + s * DS;
    vec2 c = cr(s - dt * texture(V, s).xy / DS);
    float near = 0.0;
    float out1 = 0.0;
    float deep = 0.0;
    vec2 pl = P - bA(0).xy;
    vec2 ll = bB(0).xy;
    pl = vec2(dot(pl, vec2(-ll.y, ll.x)) * 0.62, dot(pl, ll) * 1.25);
    vec4 nz = texture(N, pl / 1720.0 + off.xy + 0.16 * (texture(N, P / 2400.0 + t * 0.009).ba - 0.5) + vec2(t * 0.009, t * 0.022));
    float n = smoothstep(0.16, 0.80, nz.r);
    for (int b = 0; b < 2; b++) {
        if (bA(b).w < 0.01) continue;
        vec2 e;
        float k;
        float lit;
        float d = body(b, P, e, k, lit);
        float R = 1.0 / max(abs(bA(b).z), 1e-6);
        float spd = bC(b).w;
        float S = clamp(R * 0.25, 5.0, 135.0) * bC(b).z * (0.3 + 0.7 * min(lit, 1.0)) + spd * 0.5;
        near = max(near, exp(-max(-d - S * 0.6, 0.0) / (S * 0.8)) * step(d, 0.0) * min(lit * 1.6, 1.0));
        out1 = max(out1, smoothstep(0.0, 30.0, d) * exp(-max(d, 0.0) / 700.0) * min(bA(b).w * 2.0, 1.0));
        deep = max(deep, smoothstep(95.0, 260.0, -d));
        float emit = 0.0;
        vec2 oldDir = b == 0 ? lo.xy : lo.zw;
        for (int j = 0; j < 4; j++) {
            float f = (float(j) + 0.5) * 0.25;
            float dj = ed(P, mix(bO(b), bA(b), f), normalize(mix(oldDir, bB(b).xy, f)));
            float l = (dj + S * 0.1) / S;
            emit += dj <= 0.0 ? exp(-l * l * 1.6) : exp(-dj / (3.0 + spd * 0.22));
        }
        float yo = smoothstep(90.0, 380.0, R);
        emit *= lit * n * 0.3125 * mix(0.5, 1.0, yo) * clamp(1.6 + 1.6 * d * bA(b).z, 0.0, 1.0);
        float hd;
        float h = fire(b, e, d, nz.g, hd);
        float D = c.x + c.y;
        float g = max(emit - D, 0.0) * (1.0 - exp(-dt * give * mix(0.3, 1.0, yo)));
        c += g * vec2(1.0 - h, h);
        float m = (1.0 - exp(-dt * 9.0)) * exp(-abs(d) / (S * 1.6)) * min(lit, 1.0);
        D = c.x + c.y;
        c = mix(c, D * vec2(1.0 - h, h), m);
    }
    c = mix(c, (c.x + c.y) * vec2(1.0 - turn.x, turn.x), 1.0 - exp(-dt * turn.y));
    c *= exp(-dt * (mix(fade, 0.55, near) + out1 * outk + rest * deep * 2.4));
    vec2 dp = P - puff.xy;
    c += dt * puff.w * exp(-dot(dp, dp) / 8100.0) * vec2(1.0, 0.0);
    o = vec4(clamp(c - dt * 0.012, 0.0, 4.0), 0.0, 0.0);
}
