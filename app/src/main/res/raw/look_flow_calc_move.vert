#version 300 es
// Flow step 1 (moving / transition): evaluates every line midpoint via transform feedback.
precision highp float;
precision highp int;

layout(location = 0) in vec4 s0; // u along current, line c, strand, along line itself
layout(location = 1) in vec4 s1; // light, width, rank, random
layout(location = 2) in vec4 s2; // opacity (< 0 = deep), soft ends, random2, length
layout(location = 3) in vec2 s3; // running light phase (cos, sin)

uniform vec4 H[3];
uniform vec4 Z;
uniform highp sampler2D colors;
uniform vec4 P[6];
uniform float px;
uniform vec4 Q[6];
uniform vec4 O[6];
uniform vec4 U[36];
uniform vec4 K;
uniform vec4 S[3];
uniform vec4 F[10];
uniform float AIR;
uniform vec4 T0;
uniform vec4 FIN;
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
    vec4 G[6];
    int B = 0;
    float al = 1.0;

    bool old = false;
    float T = 0.11;
    float T1 = 0.11;
    if (K.y < 1.5) {
        float q = min(1.0, 0.12 + abs(c - F[4].x) * 6.0);
        T = T0.x + (T0.y + K.z * s2.z) * q;
        T1 = T0.x + S[2].z * q;
    }
    if (K.y > 0.5) {
        old = K.x < T;
        if (K.y > 1.5) {
            al = old ? 1.0 - smoothstep(0.0, 0.11, K.x) : smoothstep(0.11, 0.22, K.x);
        } else if (old) {
            float e = mix(s0.w, 1.0 - s0.w, K.w);
            float W = min(0.10, T);
            float g = clamp(1.0 + (K.x - T) / W, 0.0, 1.0);
            float z = clamp((e - 1.25 + g * 1.6) * 2.8571429, 0.0, 1.0);
            al = (1.0 - z * z * (3.0 - 2.0 * z)) * (1.0 - g * g * 0.6);
        } else {
            al = clamp((K.x - T + 0.001) * S[2].y, 0.0, 1.0);
            al *= al * (3.0 - 2.0 * al);
        }
    }
    float wu = 1.0 - u;
    for (int i = 0; i < 6; i++) G[i] = mix(Q[i], P[i], wu);
    if (old) {
        B = 18;
        float w = K.y > 1.5 ? 0.0 : clamp(K.x / T1, 0.0, 1.0);
        // Preserve the outgoing arc while the new fan opens. Opposing tangents
        // can cancel if we morph the old path halfway into the new one.
        w = w * w * (0.90 - 0.60 * w);
        for (int i = 0; i < 6; i++) G[i] = mix(O[i], G[i], w);
    }

    vec2 A = G[0].xy;
    vec2 C = G[0].zw;
    vec2 D = G[1].xy;
    vec2 E4 = G[1].zw;
    float v1 = 1.0 - u;
    vec2 p = v1 * v1 * v1 * A + 3.0 * v1 * v1 * u * C + 3.0 * v1 * u * u * D + u * u * u * E4;
    vec2 t = v1 * v1 * (C - A) + 2.0 * v1 * u * (D - C) + u * u * (E4 - D);
    float tl = max(length(t), 1.0);
    vec2 dd = v1 * (D - 2.0 * C + A) + u * (E4 - 2.0 * D + C);
    float turnk = 0.667 * (t.x * dd.y - t.y * dd.x) / (tl * tl * tl);
    t /= tl;
    vec2 n = vec2(-t.y, t.x);

    vec4 w = G[2];
    float q = u - w.w;
    float side = smoothstep(-0.12, 0.12, q);
    q = q * q / (q * q + 0.075);
    float rw = w.y + (mix(w.x, w.z, side) - w.y) * q * 1.24;
    vec3 k = T2 * vec3(1.15, 2.45, 4.6);
    vec3 am = vec3(G[3].z, G[4].x, G[4].z);
    vec3 ph = k * c + T2 * vec3(0.62, -0.85, 1.35) * u + vec3(G[3].w, G[4].y, G[4].w);
    float o = rw * (c + dot(am / k, sin(ph)));
    float rv = rw * (1.0 + dot(am, cos(ph)));
    float h = (u - G[5].y) / max(G[5].z, 0.01);
    h *= h;
    h = exp(-h * h) * G[5].x;
    float x = (c - G[5].w) / 0.075;
    float m = 1.0 / sqrt(1.0 + x * x);
    o += h * x * m;
    rv += h * m * m * m / 0.075;
    o += G[3].x * sin(T2 * 1.1 * u + G[3].y);
    p += n * o;

    bend(U[B], p, t);
    bend(U[B + 1], p, t);
    rv /= max(length(t), 0.3);
    float light = 0.0;
    float rim = 0.0;

    if (!old) {
        if (U[11].z != 0.0) {
            vec2 d = p - U[12].xy;
            float sw = U[11].z * exp(-dot(d, d) * U[11].w);
            float cs = cos(sw);
            float sn = sin(sw);
            p = U[12].xy + vec2(cs * d.x - sn * d.y, sn * d.x + cs * d.y);
        }
        if (S[1].w > 0.001) {
            vec2 d = p - S[0].xy;
            float sd = dot(d, S[0].zw);
            float sy = d.y * S[0].z - d.x * S[0].w;
            float sz = sd * (sd < 0.0 ? S[1].x : S[1].y);
            sz *= sz;
            sz *= sz;
            float hh = S[1].w / (1.0 + sz);
            float Y = hh * S[1].z;
            float yy = sy * sy;
            float Y2 = S[1].z * S[1].z;
            float y2 = sqrt(yy + Y * Y / (1.0 + 0.15 * yy / Y2));
            p += vec2(-S[0].w, S[0].z) * (sy < 0.0 ? -y2 - sy : y2 - sy);
            float f = abs(sy) / max(y2, 1.0);
            rv *= max(f, 0.10);
            float h2 = S[1].w / (1.0 + sz * 0.05);
            float f2 = abs(sy) / sqrt(yy + h2 * h2 * Y2 + 1.0);
            al *= mix(1.0, smoothstep(0.16, 0.42, f2), smoothstep(0.02, 0.25, h2));
            rim = hh * exp(-max(y2 - Y, 0.0) / 70.0);
        }
    }

    bool deep = s2.x < 0.0;
    float keep = smoothstep(-0.06, 0.16, rv / 500.0 * U[B + 10].x / (3.5 * px) - s1.z);
    vec2 la = (c - U[B + 8].xz) / max(U[B + 8].yw, vec2(1e-4));
    keep *= min(smoothstep(0.55, 1.15, abs(la.x)), smoothstep(0.55, 1.15, abs(la.y)));
    float close = rv / max(1.0, (w.x + w.y + w.z) * 0.3333333);
    float meet = 1.0 - smoothstep(0.22, 0.95, close);
    float far = smoothstep(1.2, 2.6, close);
    float E = 1.0 - (1.0 - hill(p, U[B + 2], U[B + 3])) * (1.0 - hill(p, U[B + 4], U[B + 5])) * (1.0 - hill(p, U[B + 6], U[B + 7]));
    E = max(0.0, (E - 0.05) / 0.95);

    float zt = abs(fract(s0.z + U[B + 9].z) * 2.0 - 1.0);
    float turn = deep ? 1.0 : 0.58 + 0.74 * zt * zt * (3.0 - 2.0 * zt);
    float cap = 1.0;
    float dim = 1.0;

    int R = old ? 5 : 0;
    if (F[R + 3].z > 0.5) {
        float fin = old ? FIN.y : FIN.x;
        fin = smoothstep(0.0, 0.35, fin * 1.65 - 0.3 * s2.z - abs(u - (old ? FIN.w : FIN.z)));
        float dc = c - F[R + 4].x;
        float lat = dc < 0.0 ? -dc * F[R + 4].y : dc * F[R + 4].z;
        float near = exp(-lat * lat);
        float d = (u - F[R].x + (fract(s2.z * 7.3 + s1.w) - 0.5) * 0.13) * F[R].y;
        float rf = 1.0 - F[R + 1].x * (s2.z - 0.22);
        float z = min(F[R].z * rf - d, F[R].w * rf + d)
            - s2.z * (F[R + 1].y + 150.0) * min(1.0, 0.25 + lat)
            - min(lat, 3.5) * F[R + 4].w;
        float lit = max(smoothstep(0.0, F[R + 1].y, z), fin);
        z = max(z, 0.0);
        near *= 1.0 - fin;
        float gf = F[R + 2].x * exp(-z / F[R + 2].y) * near;
        E = 1.0 - (1.0 - E) * (1.0 - gf);
        al *= lit;
        light = F[R + 1].z * near * (deep ? 0.10 : 0.08 + 1.18 * s1.x * turn) * exp(-z / F[R + 1].w);
        if (AIR > 0.0 && !old) {
            float w1 = AIR * min(1.0, near * 1.6);
            float h1 = fract(s1.w * 17.3 + s0.z);
            al *= 1.0 - w1 * (deep ? 0.72 : (h1 < 0.42 ? 0.92 * smoothstep(-0.26, -0.10, dc) : 0.0));
            light *= 1.0 + w1 * 0.7 * step(0.93, h1);
        }
        al *= max(max(min(1.0, near * 3.0), clamp((z - T0.z) * T0.w, 0.0, 1.0)), fin);
        cap = max(max(smoothstep(0.0, 1.4, z / F[R + 2].z - 0.1), F[R + 2].w), fin);
        al *= max(smoothstep(F[R + 3].x, F[R + 3].x + F[R + 3].y * (0.25 + 0.75 * s2.z), p.x), fin);
        dim = F[R + 3].w;
        al *= max(smoothstep(0.12, 0.5, 1.0 - turnk * o), fin);
    }

    float own = 0.76 * s1.w * (0.55 + 0.45 * min(1.0, s1.x * 1.7));
    float here = smoothstep(own, own + 0.22, E);
    float gather = U[B + 11].x;
    float v = s1.x * turn * mix(1.0, 0.6, far) * (1.0 - 0.30 * gather)
        + (deep ? 0.10 : 0.62) * gather * meet * (0.30 + s1.x) * turn;
    v *= U[B + 10].z * mix(0.30, 1.0, smoothstep(0.0, 0.8, E));
    v = v * 1.75 / (1.0 + v * 1.15);

    float two = abs(s0.y + (s1.w - 0.5) * 0.15 - U[B + 9].x);
    two = 1.0 - smoothstep(U[B + 9].y - 0.006, U[B + 9].y + 0.006, two);
    v *= mix(1.0, abs(two * 2.0 - 1.0), 0.9);
    v += light;
    if (Z.w > 0.0) {
        float rp = (abs(u - Z.x) - Z.y) * Z.z * (1.0 + 0.3 * (s2.z - 0.5));
        rp = rp > 0.0 ? rp * 3.0 : rp;
        v += Z.w * (deep ? 0.06 : 0.10 + 0.9 * s1.x * turn) * exp(-rp * rp) * E;
    }
    if (!old) v += S[2].x * rim * (deep ? 0.08 : 0.25 + s1.x);

    float so = U[B + 9].w * (0.45 + 1.7 * fract(s1.w * 7.3 + s0.z));
    float stay = box(p, U[B + 14], U[B + 17].y, so);
    float lim = min(
        min(box(p, U[B + 13], U[B + 17].x, so), stay),
        min(box(p, U[B + 15], U[B + 17].z, so), box(p, U[B + 16], U[B + 17].w, so))
    );
    float yv = v / lim;
    yv *= yv;
    yv *= yv;
    v *= mix(1.0, 1.0 / sqrt(sqrt(1.0 + yv)), cap) * dim;
    if (F[R + 3].z > 1.5) v = min(v, stay);

    al *= abs(s2.x) * s2.y * here * keep * (deep ? U[B + 11].y : 1.0);
    float sh = U[B + 10].w * (1.0 - 0.7 * meet);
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
    float wide = s1.y * U[B + 10].y * mix(0.7, 1.0, s2.y) * (deep ? 1.0 : mix(0.92, 1.12, meet));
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
