#version 300 es
// Glow level 0 soft light (480x270 RGBA16F): r = inside light+smoke, g = outside light, b = hue, a = edge litness.
precision highp float;
precision highp sampler2D;

const vec2 D0 = vec2(-64.0, -36.0);
const vec2 DS = vec2(2048.0, 1152.0);

uniform vec4 U[10];
uniform float t;
uniform sampler2D T;
uniform sampler2D N;
uniform sampler2D W;
uniform vec4 z1;
uniform vec4 z2;
uniform vec4 bump;
uniform vec4 halo;
uniform vec4 hr;
uniform vec4 kR[2];
uniform vec4 far[2];
uniform float pan;
uniform float rail;
uniform vec2 colX;

in vec2 s;
out vec4 o;

#define bA(b) U[b]
#define bB(b) U[2 + b]
#define bC(b) U[4 + b]
#define bO(b) U[8 + b]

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

void main() {
    vec2 P = vec2(s.x, 1.0 - s.y) * vec2(1920.0, 1080.0);
    float I = 0.0;
    float O = 0.0;
    float hi = 0.0;
    float ho = 0.0;
    float A = 0.0;
    float d0 = 9e3;
    float ng = texture(N, P / 1720.0 + vec2(0.0, -t * 0.02)).g;
    for (int b = 0; b < 2; b++) {
        if (bA(b).w < 0.003) continue;
        vec2 e;
        float k;
        float lit;
        float d = body(b, P, e, k, lit);
        float hd;
        float h = fire(b, e, d, ng, hd);
        float D = max(d, 0.0);
        float m = min(d, 0.0);
        float kk = k * (1.0 + 0.2 * k);
        vec4 z = b == 0 ? z1 : z2;
        float ou = far[b].z * exp(-kk * far[b].x - D * z.x) + far[b].w * exp(-kk * far[b].y - D * z.y);
        float in1 = lit * 0.22 * exp(m * z.z);
        float i3 = mix(exp(m * z.w), 1.0, kR[b].x);
        vec2 Pi = P - e * max(d + 5.0, 0.0);
        vec2 dy = texture(T, (Pi - D0) / DS).xy;
        float hw = smoothstep(0.3, 0.72, bB(0).w) * smoothstep(4.0, 40.0, -d);
        dy.x *= 1.0 - 0.97 * max(h, hw);
        h = max(h, hw);
        float den = (dy.x + dy.y) * kR[b].w;
        float dh = dy.y / max(dy.x + dy.y, 1e-3);
        float ki = i3 * (1.0 - kR[b].z * exp(m / 26.0));
        if (b == 1) den *= 1.0 - smoothstep(-3.3, 3.3, d);
        float sm1 = den * ki * (1.0 - 3.9 * dh * (1.0 - dh));
        float g1 = in1 * mix(1.0, i3, 0.85) + hd * bA(b).w * 0.9;
        if (b == 0) {
            I += sm1 + g1;
            hi += sm1 * dh + g1 * mix(h, max(h, dh), clamp(-d / 75.0, 0.0, 0.8) * step(0.02, den));
            O += ou + hd * bA(b).w * 0.9;
            ho += (ou + hd * bA(b).w * 0.9) * h;
            A = lit;
            d0 = abs(d);
        } else {
            float v = mix(sm1 + g1, ou, smoothstep(-3.3, 3.3, d));
            I += v;
            O += v;
            hi += v * h;
            ho += v * h;
            A = mix(A, lit, clamp(2.8 - abs(d) * 0.025, 0.0, 1.0));
        }
    }
    if (bump.y > 0.003) {
        float g = (P.x - bump.x) * bump.z;
        g = exp(-g * g) * bump.y;
        float v = g * bA(0).w * (0.55 * exp(-d0 / 34.0) + 0.22 * exp(-d0 / 110.0));
        I += v;
        O += v;
        A *= 1.0 + 0.7 * g;
    }
    if (halo.z > 0.002) {
        vec2 q = P - halo.xy;
        q = vec2(dot(q, hr.xy), dot(q, hr.zw));
        float r = dot(q, q);
        r = halo.z * exp(-r * r);
        I += r;
        O += r;
    }
    float hue = smoothstep(0.12, 0.88, (hi + ho) / max(I + O, 1e-3));
    float c = 1.0 - texture(W, s).r;
    float co = mix(1.0, mix(0.24, 1.0, smoothstep(colX.y - 146.0, colX.y + 204.0, P.x)), pan);
    c *= co;
    A *= co * co;
    c *= mix(rail, 1.0, clamp((P.x - (colX.x - 38.0)) / 65.0, 0.0, 1.0));
    o = vec4(I * c, O * c, hue, A * c);
}
