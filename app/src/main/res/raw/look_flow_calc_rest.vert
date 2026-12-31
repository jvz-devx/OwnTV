#version 300 es
// Flow step 1 (at rest): lighter transform feedback vertex pass with no transition fronts or stones.
precision highp float;
precision highp int;

layout(location = 0) in vec4 s0;
layout(location = 1) in vec4 s1;
layout(location = 2) in vec4 s2;
layout(location = 3) in vec2 s3;

uniform vec4 H[3];
uniform vec4 Z;
uniform highp sampler2D colors;
uniform vec4 P[6];
uniform float px;
uniform vec4 U[18];
uniform vec3 PG;

out vec4 a;
out vec4 b;

const float T2 = 6.2831853;

float hill(vec2 p, vec4 m, vec4 n) {
    vec2 d = p - m.xy;
    d = vec2(dot(d, m.zw), dot(d, n.xy));
    float r = dot(d, d);
    return min(n.z, 1.0) * exp(-r * (0.45 + 0.45 * r));
}

void bend(vec4 k, inout vec2 p, inout vec2 t) {
    float f = dot(p, k.xy) + k.z;
    vec2 d = vec2(-k.y, k.x) * k.w;
    p += d * sin(f);
    t += d * cos(f) * dot(k.xy, t);
}

float box(vec2 p, vec4 r, float limit, float own) {
    vec2 d = max(max(r.xy - p, p - r.zw), 0.0);
    float q = 1.0 - smoothstep(0.0, own, max(0.0, length(d) - 12.0));
    return 1.0 / mix(0.7, 1.0 / limit, q * q);
}

void main() {
    float u = s0.x;
    float c = s0.y;
    float al = 1.0;

    vec2 A = P[0].xy;
    vec2 C = P[0].zw;
    vec2 D = P[1].xy;
    vec2 E4 = P[1].zw;
    float v1 = 1.0 - u;
    vec2 p = v1 * v1 * v1 * A + 3.0 * v1 * v1 * u * C + 3.0 * v1 * u * u * D + u * u * u * E4;
    vec2 t = v1 * v1 * (C - A) + 2.0 * v1 * u * (D - C) + u * u * (E4 - D);
    t /= max(length(t), 1.0);
    vec2 n = vec2(-t.y, t.x);

    vec4 w = P[2];
    float q = u - w.w;
    float side = smoothstep(-0.12, 0.12, q);
    q = q * q / (q * q + 0.075);
    float rw = w.y + (mix(w.x, w.z, side) - w.y) * q * 1.24;
    vec3 k = T2 * vec3(1.15, 2.45, 4.6);
    vec3 am = vec3(P[3].z, P[4].x, P[4].z);
    vec3 ph = k * c + T2 * vec3(0.62, -0.85, 1.35) * u + vec3(P[3].w, P[4].y, P[4].w);
    float o = rw * (c + dot(am / k, sin(ph)));
    float rv = rw * (1.0 + dot(am, cos(ph)));
    float h = (u - P[5].y) / max(P[5].z, 0.01);
    h *= h;
    h = exp(-h * h) * P[5].x;
    float x = (c - P[5].w) / 0.075;
    float m = 1.0 / sqrt(1.0 + x * x);
    o += h * x * m;
    rv += h * m * m * m / 0.075;
    o += P[3].x * sin(T2 * 1.1 * u + P[3].y);
    p += n * o;

    bend(U[0], p, t);
    bend(U[1], p, t);
    rv /= max(length(t), 0.3);

    bool deep = s2.x < 0.0;
    float keep = smoothstep(-0.06, 0.16, rv / 500.0 * U[10].x / (3.5 * px) - s1.z);
    vec2 la = (c - U[8].xz) / max(U[8].yw, vec2(1e-4));
    keep *= min(smoothstep(0.55, 1.15, abs(la.x)), smoothstep(0.55, 1.15, abs(la.y)));
    float close = rv / max(1.0, (w.x + w.y + w.z) * 0.3333333);
    float meet = 1.0 - smoothstep(0.22, 0.95, close);
    float far = smoothstep(1.2, 2.6, close);
    float E = 1.0 - (1.0 - hill(p, U[2], U[3])) * (1.0 - hill(p, U[4], U[5])) * (1.0 - hill(p, U[6], U[7]));
    E = max(0.0, (E - 0.05) / 0.95);

    float zt = abs(fract(s0.z + U[9].z) * 2.0 - 1.0);
    float turn = deep ? 1.0 : 0.58 + 0.74 * zt * zt * (3.0 - 2.0 * zt);

    float own = 0.76 * s1.w * (0.55 + 0.45 * min(1.0, s1.x * 1.7));
    float here = smoothstep(own, own + 0.22, E);
    float gather = U[11].x;
    float v = s1.x * turn * mix(1.0, 0.6, far) * (1.0 - 0.30 * gather)
        + (deep ? 0.10 : 0.62) * gather * meet * (0.30 + s1.x) * turn;
    v *= U[10].z * mix(0.30, 1.0, smoothstep(0.0, 0.8, E));
    v = v * 1.75 / (1.0 + v * 1.15);

    float two = abs(s0.y + (s1.w - 0.5) * 0.15 - U[9].x);
    two = 1.0 - smoothstep(U[9].y - 0.006, U[9].y + 0.006, two);
    v *= mix(1.0, abs(two * 2.0 - 1.0), 0.9);
    if (Z.w > 0.0) {
        float rp = (abs(u - Z.x) - Z.y) * Z.z * (1.0 + 0.3 * (s2.z - 0.5));
        rp = rp > 0.0 ? rp * 3.0 : rp;
        v += Z.w * (deep ? 0.06 : 0.10 + 0.9 * s1.x * turn) * exp(-rp * rp) * E;
    }

    float so = U[9].w * (0.45 + 1.7 * fract(s1.w * 7.3 + s0.z));
    float stay = box(p, U[14], U[17].y, so);
    float lim = min(
        min(box(p, U[13], U[17].x, so), stay),
        min(box(p, U[15], U[17].z, so), box(p, U[16], U[17].w, so))
    );
    float yv = v / lim;
    yv *= yv;
    yv *= yv;
    v /= sqrt(sqrt(1.0 + yv));

    al *= abs(s2.x) * s2.y * here * keep * (deep ? U[11].y : 1.0);
    float sh = U[10].w * (1.0 - 0.7 * meet);
    float lc = dot(s3, H[0].xy);
    float ls = s3.y * H[0].x - s3.x * H[0].y;
    float lw = clamp(0.5 + 0.5 * lc, 0.0, 1.0);
    lw = lw * lw * (1.0 + 0.35 * ls) * 0.88;
    float gl = 1.0 + H[0].z * (lw * 1.12 - 0.42);
    float dl = abs(s1.w - H[1].x);
    dl = min(dl, 1.0 - dl);
    if (!deep) gl += H[1].y * (1.0 - smoothstep(0.004, 0.016, dl)) * smoothstep(0.35, 1.0, lw);
    v *= min(gl, 1.30);

    if (H[2].w > 0.0) {
        al *= clamp(0.30 + 0.75 * smoothstep(0.10, 0.55, v), 0.0, 1.0) * H[2].w;
    }

    vec2 at = vec2(
        clamp(v * 1.12 / (1.2 + 0.5 * sh), 0.0, 1.0) * 0.99609375 + 0.001953125,
        clamp((mix(0.13, 0.87, two) + (s1.w - 0.5) * 0.26) * 0.5, 0.02, 0.48) + H[1].w
    );
    float wide = s1.y * U[10].y * mix(0.7, 1.0, s2.y) * (deep ? 1.0 : mix(0.92, 1.12, meet));
    float full = min(1.0, wide / (0.8 * px));
    al *= full;
    float vv = at.x;
    at.x = (vv - 0.001953125) * al + 0.001953125;
    vec3 col = textureLod(colors, at, 0.0).rgb;
    if (H[1].z < 1.0) {
        float kk = H[0].w > 1.5
            ? clamp((H[2].z - distance(p, H[2].xy) + (s1.w - 0.5) * 90.0) * 0.0034, 0.0, 1.0)
            : (H[0].w > 0.5 ? smoothstep(0.0, 1.0, H[1].z) : smoothstep(0.0, 0.3, H[1].z * 1.3 - s1.w));
        col = mix(textureLod(colors, vec2(at.x, fract(at.y + 0.5)), 0.0).rgb, col, kk);
    }
    float alEff = al;
    if (al > 0.0) {
        vec3 need = max(vec3(0.0), 1.0 - col / max(PG, vec3(1e-4)));
        alEff = clamp(max(al, max(need.r, max(need.g, need.b))), 0.0, 1.0);
        sh *= al / max(alEff, 1e-4);
    }
    col = max(col - PG * (1.0 - alEff), vec3(0.0));

    a = vec4(p, wide, alEff);
    b = vec4(col, sh);
    gl_Position = vec4(0.0);
}
