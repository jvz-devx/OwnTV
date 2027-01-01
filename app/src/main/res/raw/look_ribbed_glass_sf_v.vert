#version 300 es
precision highp float;

uniform highp sampler2D grid;
uniform mediump sampler2D F;
uniform mediump sampler2D U;
uniform float sd[26];
uniform float rb[26];
uniform float le[26];
uniform vec2 span[25];
uniform vec4 dp;
uniform vec4 reg;
uniform vec4 line;
uniform vec4 fire;
uniform vec4 kk;
uniform vec3 paleT;
uniform vec3 paleF;
uniform vec2 kind;
uniform vec4 sh;
uniform vec4 sk;
uniform float lens;
uniform vec2 jit;
uniform float flipX;

out highp vec4 gq;
out mediump vec4 gd;
flat out mediump vec4 gk;
out mediump vec4 v2;
out mediump vec4 v3;
out mediump vec3 pale;
flat out mediump vec4 fb;
out mediump vec3 room;

float h1(vec2 p) {
    vec3 q = fract(vec3(p.xyx) * 0.1031);
    q += dot(q, q.yzx + 33.33);
    return fract((q.x + q.y) * q.z);
}

vec4 spl(int k, float y) {
    float s = y / 1080.0 * 40.0 - 0.5;
    float i = floor(s);
    float f = s - i;
    float g = 1.0 - f;
    int j = int(i);
    k = clamp(k, 0, 24);
    vec4 w = vec4(g * g * g, 4.0 - 6.0 * f * f + 3.0 * f * f * f, 4.0 - 6.0 * g * g + 3.0 * g * g * g, f * f * f) / 6.0;
    return texelFetch(grid, ivec2(clamp(j - 1, 0, 39), k), 0) * w.x +
        texelFetch(grid, ivec2(clamp(j, 0, 39), k), 0) * w.y +
        texelFetch(grid, ivec2(clamp(j + 1, 0, 39), k), 0) * w.z +
        texelFetch(grid, ivec2(clamp(j + 2, 0, 39), k), 0) * w.w;
}

void main() {
    int k = gl_InstanceID + int(reg.x + 0.5);
    int s = gl_VertexID & 1;
    int j = gl_VertexID >> 1;
    float y = mix(reg.y, reg.z, float(j) / reg.w);
    float a = sd[k];
    float b = sd[k + 1];
    float w = b - a;
    y = clamp(y, span[k].x, span[k].y);
    vec2 X = vec2(s == 0 ? a : b, y);

    vec4 g = spl(k, y);
    vec4 gn = (g + spl(s == 0 ? k - 1 : k + 1, y)) * 0.5;
    float own = h1(vec2(float(k), 7.0)) - 0.5;
    float wl = min(w, 100.0);
    float calm = 1.0 - smoothstep(190.0, 900.0, w);
    fb = vec4(rb[k], rb[k + 1], 0.0, smoothstep(3.0, 14.0, w));

    vec2 dd = (X - dp.xy) / dp.z;
    float S = 1.0 - dp.w * exp(-dot(dd, dd));
    vec4 v1 = vec4(
        (g.x * 2.4 * mix(0.5, 1.0, S) + own * 0.5 * mix(0.3, 1.0, S)) * wl,
        g.x * 150.0 * mix(0.5, 1.0, S),
        mix(0.25, 1.0, S),
        mix(1.0, smoothstep(100.0, 250.0, X.x), kk.y)
    );
    vec2 gx = (X + vec2(120.0, 100.0)) / vec2(2160.0, 1280.0);
    gq = vec4(gx + v1.xy * calm / vec2(2160.0, 1280.0), X / 256.0 + jit);
    gd = vec4((X.x - a) / 256.0, (b - X.x) / 256.0, v1.zw);
    gk = vec4(wl * calm * vec3(4.4, 1.0, lens) / vec3(2160.0, 2160.0, 1280.0), 0.0);

    float lo = le[k + s];
    float hi = line.z + (line.x - line.z) * (1.0 - 0.22 * h1(vec2(float(k + s), 3.0)));
    float al = smoothstep(hi - 6.0, hi + 150.0, y) * (1.0 - smoothstep(lo - 150.0, lo + 6.0, y));
    float d0 = (y - hi - 46.0) / 40.0;
    float d1 = (y - lo + 46.0) / 40.0;
    float dl = (y - line.z) / line.w;
    al *= mix(1.0, smoothstep(128.0, 143.0, X.x), kk.y);
    al *= 0.12 + 0.88 * exp(-dl * dl) + (exp(-d0 * d0) + exp(-d1 * d1)) * kk.x;

    float menu = mix(1.0, mix(0.30, 1.0, smoothstep(70.0, 270.0, X.x)), kk.y);
    float win = smoothstep(1240.0, 1340.0, X.x) * smoothstep(720.0, 800.0, y);
    win = kind.x > 0.0 ? 1.0 - win : kind.x < 0.0 ? -win * kind.x : 1.0;
    al *= clamp(gn.y, 0.0, 1.0);

    vec2 d = max(max(sh.xy - vec2(X.x, y), vec2(X.x, y) - sh.zw), 0.0) / sk.yz;
    float dk = 1.0 - sk.x * (1.0 - smoothstep(0.0, 1.0, length(d)));
    d = max(max(vec2(1692.0, -90.0) - vec2(X.x, y), vec2(X.x, y) - vec2(1864.0, 88.0)), 0.0) / vec2(250.0, 190.0);
    dk *= 1.0 - sk.w * (1.0 - smoothstep(0.0, 1.0, length(d)));
    // Use screen coordinates before mirroring. The rods move across the group and channel labels.
    float groups = 1.0 - smoothstep(590.0, 850.0, X.x);
    float channels = (1.0 - smoothstep(370.0, 620.0, y)) * (1.0 - smoothstep(1270.0, 1510.0, X.x));
    dk *= 1.0 - kk.w * max(0.86 * groups, 0.64 * channels);
    al *= dk;
    menu *= dk;
    win *= dk;

    v2 = vec4(float(s) - 0.5, al, gn.y * win * mix(1.0, mix(0.30, 1.0, smoothstep(70.0, 270.0, X.x)), kk.y) * kk.z, g.w * gn.y * win);
    float f = fire.x;
    if (fire.w > 0.5) {
        float dist = length(vec2(X.x, y) - fire.yz);
        f = fire.w < 1.5 ? 1.0 - smoothstep(-230.0, 230.0, dist - fire.x) : smoothstep(-110.0, 110.0, fire.x - dist);
    }
    v3 = vec4((f * 15.0 + 0.5) / 32.0, kind.x < 0.0 ? 0.0 : menu, gn.z, 1.0 + 2.2 * clamp(g.x * 2.0, -0.4, 1.0));
    pale = mix(paleT, paleF, f) + vec3(0.10, 0.09, 0.07) * 4.0 * f * (1.0 - f);

    // Wide soft room light evaluated per vertex (5 field taps) including active transition front.
    float qRoom = 0.0;
    for (int i = -2; i < 3; i++) {
        vec3 e = textureLod(F, gx + vec2(float(i) * w * 0.25 / 2160.0, 0.0), 0.0).rgb;
        vec2 gg = (e.xy - 0.56) / 0.24;
        gg = exp(-gg * gg);
        qRoom += (3.0 - abs(float(i))) / 9.0 * (gg.x * v2.z + gg.y * e.z * v3.y);
    }
    room = textureLod(U, vec2(0.56, v3.x + 0.5), 0.0).rgb * qRoom;

    gl_Position = vec4((X.x / 960.0 - 1.0) * flipX, (1.0 - y / 540.0) * kind.y, 0.0, 1.0);
}
