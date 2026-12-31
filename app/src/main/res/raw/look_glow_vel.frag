#version 300 es
// Glow level 0 velocity step (160x90 RG16F): self-advection, planet edge drag, curl turbulence.
precision highp float;
precision highp sampler2D;

const vec2 D0 = vec2(-64.0, -36.0);
const vec2 DS = vec2(2048.0, 1152.0);

uniform vec4 U[10];
uniform float t;
uniform sampler2D V;
uniform sampler2D N;
uniform float dt;
uniform float stir;
uniform vec4 puff;

in vec2 s;
out vec4 o;

#define bA(b) U[b]
#define bB(b) U[2 + b]
#define bC(b) U[4 + b]
#define bV(b) U[6 + b]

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

void main() {
    vec2 P = D0 + s * DS;
    vec2 v = texture(V, s - dt * texture(V, s).xy / DS).xy * exp(-dt * 0.9);
    vec2 w1 = texture(N, P / 1900.0 + vec2(t * 0.013, -t * 0.021)).ba - 0.5;
    vec2 w2 = texture(N, P / 1050.0 + vec2(-t * 0.027, -t * 0.034)).ba - 0.5;
    vec2 cn = w1 * 1.2 + w2 * 0.9;
    float lift = texture(N, P / 1300.0 + vec2(t * 0.05, t * 0.03)).r - 0.42;
    for (int b = 0; b < 2; b++) {
        if (bA(b).w < 0.01) continue;
        vec2 e;
        float k;
        float lit;
        float d = body(b, P, e, k, lit);
        float c = bA(b).z;
        float R = 1.0 / max(abs(c), 1e-6);
        float spd = bC(b).w;
        float S = clamp(R * 0.13, 9.0, 70.0) + spd * 0.8;
        float q = (d + S * 0.5) / S;
        float sh = exp(-q * q) * min(lit, 1.0);
        vec2 g = (P - bA(b).xy - d * bB(b).xy) / max(1.0 + d * c, 0.02);
        vec2 w = bV(b).xy + bV(b).z * g + bV(b).w * vec2(-g.y, g.x);
        float l = length(w);
        w *= min(1.0, 3000.0 / max(l, 1.0));
        v = mix(v, w * 0.8, sh * (1.0 - exp(-dt * (5.0 + min(l, 2000.0) * 0.012))));
        q = (d + S * 1.2) / (S * 2.2);
        float in2 = exp(-q * q) * lit;
        v += dt * in2 * stir * (cn * 760.0 - e * (50.0 + 260.0 * lift));
    }
    vec2 dp = P - puff.xy;
    v += dt * puff.z * exp(-dot(dp, dp) / 16900.0) * vec2(0.3, -1.0);
    o = vec4(clamp(v, -6000.0, 6000.0), 0.0, 0.0);
}
