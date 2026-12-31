#version 300 es
// Tileable 256x256 noise texture for Glow: r, g = warped clouds; b, a = divergence-free curl field. Built once.
precision highp float;

in vec2 s;
out vec4 o;

float h2(vec2 p) {
    vec3 q = fract(vec3(p.xyx) * 0.1031);
    q += dot(q, q.yzx + 33.33);
    return fract((q.x + q.y) * q.z);
}

vec2 g2(vec2 p) {
    float a = h2(p) * 6.2831853;
    return vec2(cos(a), sin(a));
}

float vn(vec2 p, float n, float z) {
    vec2 i = floor(p);
    vec2 f = p - i;
    vec2 w = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);
    vec2 a = mod(i, n) + z;
    vec2 b = mod(i + 1.0, n) + z;
    return 0.5 + 0.72 * mix(
        mix(dot(g2(a), f), dot(g2(vec2(b.x, a.y)), f - vec2(1.0, 0.0)), w.x),
        mix(dot(g2(vec2(a.x, b.y)), f - vec2(0.0, 1.0)), dot(g2(b), f - 1.0), w.x),
        w.y
    );
}

float fb(vec2 p, float z) {
    float a = 0.52;
    float r = 0.0;
    float n = 5.0;
    for (int i = 0; i < 5; i++) {
        r += a * vn(p * n, n, z + float(i) * 17.0);
        n *= 2.0;
        a *= 0.5;
    }
    return r;
}

float fw(vec2 p, float z) {
    vec2 w = vec2(fb(p, z + 31.0), fb(p, z + 57.0)) - 0.5;
    return fb(p + w * 0.34, z);
}

float ps(vec2 p) {
    return vn(p * 10.0, 10.0, 71.0) + 0.5 * vn(p * 20.0, 20.0, 93.0);
}

void main() {
    float k = 0.004;
    o = vec4(
        fw(s, 3.0),
        fw(s, 140.0),
        clamp((ps(s + vec2(0.0, k)) - ps(s - vec2(0.0, k))) * 2.2 + 0.5, 0.0, 1.0),
        clamp((ps(s - vec2(k, 0.0)) - ps(s + vec2(k, 0.0))) * 2.2 + 0.5, 0.0, 1.0)
    );
}
