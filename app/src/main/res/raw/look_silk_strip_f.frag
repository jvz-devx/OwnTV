#version 300 es
precision highp float;

in vec4 a;
in vec4 b;
in vec3 na;
in vec3 nb;
in vec3 nc;
in vec3 sh;
in vec3 wt;
in vec3 br;
in float v;
in float run;

uniform mediump sampler2D LUT;
uniform float T;
uniform float lum;
uniform vec3 flashCol;

out vec4 o;

vec2 fold(float ang, float k) {
    float c = cos(ang);
    float b0 = ang + k * c;
    float s = 0.5 + 0.5 * sin(b0);
    return vec2(s * s * (3.0 - 2.0 * s) * 0.45 + s * 0.55, (2.7 * s * (1.0 - s) + 0.55) * 0.5 * cos(b0) * (1.0 - k * sin(ang)));
}

vec2 rise(float a0, float b0, float x) {
    float t = clamp((x - a0) / (b0 - a0), 0.0, 1.0);
    return vec2(t * t * (3.0 - 2.0 * t), 6.0 * t * (1.0 - t) / (b0 - a0));
}

vec3 cloth(float u, float vv, vec3 a0, vec3 b0, vec3 c0, float more) {
    float x = u * 0.0017;
    vec2 big = fold(6.2832 * (1.15 * vv + x * 0.42 + 0.62 * (a0.x + 0.35 * b0.x)) + T * 0.10, 0.62);
    vec2 mid = fold(6.2832 * (2.35 * vv - x * 0.55 + 0.8 * (c0.x + 0.3 * a0.x) + 0.31) - T * 0.13, -0.45);
    vec2 fine = fold(6.2832 * (5.1 * vv + x * 0.9 + 1.1 * (b0.x + 0.4 * c0.x)), 0.3);
    vec2 m = rise(-0.4, 0.7, b0.x) * 0.32;
    vec2 f = rise(0.0, 0.9, c0.x) * 0.075;
    f.x += more;
    float g = (0.72 + 0.28 * c0.x) * 0.72;
    return vec3(
        big.x * g + mid.x * m.x + fine.x * f.x - 0.45,
        6.2832 * (
            big.y * g * (vec2(0.000714, 1.15) + 0.62 * (a0.yz + 0.35 * b0.yz)) +
            mid.y * m.x * (vec2(-0.000935, 2.35) + 0.8 * (c0.yz + 0.3 * a0.yz)) +
            fine.y * f.x * (vec2(0.00153, 5.1) + 1.1 * (b0.yz + 0.4 * c0.yz))
        ) + big.x * 0.2016 * c0.yz + mid.x * m.y * b0.yz + fine.x * f.y * c0.yz
    );
}

vec3 lutc(float t, float hue) {
    t = clamp(t, 0.004, 0.996);
    float h = smoothstep(0.25, 0.75, hue);
    float bd = 4.0 * hue * (1.0 - hue);
    bd *= bd;
    return textureLod(LUT, vec2(t, 0.25 + 0.5 * h), 0.0).rgb * (1.0 - 0.4 * bd) + flashCol * bd * (0.06 + 0.42 * t);
}

void main() {
    float u = b.x;
    float hw = b.y;
    float open = smoothstep(3.0, 46.0, hw);
    float C = a.z;
    float S = a.w;
    vec2 n = normalize(a.xy);
    vec2 T2 = vec2(n.y, -n.x);
    vec3 fo = cloth(u + 3.0, br.z + 0.006, na, nb, nc, b.z * 0.022);
    float h = fo.x;
    float hu = fo.y * max(hw, 1.0);
    float hv = fo.z;
    float rel = 0.72 * br.y;
    vec3 W = vec3(n * C, S);
    vec3 N0 = vec3(-n * S, C);
    vec3 T3 = vec3(T2, 0.0);
    float bow = v * 0.38;
    vec3 nn = normalize(N0 - W * (hv * rel * 0.62 - bow) - T3 * hu * rel * 0.8);
    nn *= nn.z < 0.0 ? -1.0 : 1.0;

    const vec3 L = vec3(-0.4378, -0.6880, 0.6463);
    const vec3 H = vec3(-0.2413, -0.3792, 0.9074);
    const vec3 L2 = vec3(0.8134, 0.3389, 0.4745);
    const vec3 H2 = vec3(0.4737, 0.1974, 0.8587);
    vec3 Hp = normalize(H - T3 * dot(H, T3) * 0.86);
    vec3 H2p = normalize(H2 - T3 * dot(H2, T3) * 0.8);

    float d = max(dot(nn, L), 0.0);
    float s1 = max(dot(nn, Hp), 0.0);
    float s2 = max(dot(nn, H2p), 0.0);
    float val = smoothstep(-0.42, 0.22, h);
    float sheen = (pow(s1, 7.0) * wt.x + pow(s1, 38.0) * wt.y) * run +
        (pow(s2, 8.0) * wt.x + pow(s2, 40.0) * wt.y) * (0.58 - 0.47 * run);
    float rim = pow(1.0 - nn.z, 2.5) * 0.20;

    float t = 0.07 + ((0.40 * d * d + 0.05) * wt.z + sheen * (0.62 + br.x * 0.55)) * mix(0.3, 1.0, val) + rim;
    t = 0.92 * (1.0 - exp(-t * 1.18));
    t *= lum;
    float far = smoothstep(-1.0, mix(-0.55, -0.12, open), v);
    t *= mix(1.0, 0.45 + 0.55 * far, open);

    vec3 c = lutc(t, b.z);
    c += sh * sheen;
    o = vec4(c, 1.0);
}
