#version 300 es
precision mediump float;
precision mediump sampler2D;
in highp vec2 uv;
in mediump float turnU;
in mediump vec4 m;
in mediump vec4 n;
in mediump vec4 k;
in mediump vec2 fast;
uniform sampler2D disc, paper;
uniform highp sampler2D colors;
uniform vec4 film;
uniform vec4 fine;
uniform vec2 cut;
uniform vec3 rows;
uniform vec2 cover;
out vec4 o;

void main() {
    vec4 d = texture(disc, uv);
    vec4 p = texture(paper, gl_FragCoord.xy * 0.001953125);
    float a1 = clamp(m.y, 0.0, 1.0);
    float a2 = clamp(m.z, 0.0, 1.0);
    float e = a1 * (2.0 - a1) * a2 * (2.0 - a2);
    float q = m.x * e * (0.90 + 0.20 * p.g) * clamp(k.w * 1.26 - d.a * 0.26, 0.0, 1.0);
    q *= 1.0 - (1.0 - d.r) * cut.x * min(1.0, q * 1.25);
    float full = min(1.0, q * 1.12);
    float tooth = mix(p.r, p.b, cut.y);
    float dry = smoothstep(-film.y, film.y, q * (1.0 + film.y) - film.y * 0.5 - tooth) * min(1.0, q * 14.0);
    float load = mix(full, dry * (0.46 + 0.54 * full), film.x * (1.0 - 0.88 * full * full));
    float x = n.x + (d.a - 0.5) * fine.x * fast.y;
    float s = 1.0 / (1.0 + x * x);
    s *= s;
    float tone = load * (film.z + (p.r - 0.5) * 0.085 + (p.b - 0.5) * 0.03) + s * film.w * load * load * (0.09 + 0.27 * d.a);
    float hair = mix(d.g, d.b * 0.62, fast.x) * (fine.w + s) * n.w * min(1.0, e * 3.0) * (0.30 + 0.70 * min(1.0, q * 3.0));
    float c = 1.0 / (1.0 + n.y * n.y);
    float c2 = c * c;
    float hotv = n.z * e * (c * (0.12 + 0.30 * d.b) + c2 * (0.12 + 0.90 * d.b) + c2 * c2 * 0.70);
    float g = max(0.0, 1.0 - k.x * k.x);
    float t = k.y;
    float tp = clamp(1.0 + t, 0.0, 1.0);
    g *= g * k.z * min(1.0, e * 4.0) * tp * tp * clamp(1.0 - t * 14.0, 0.0, 1.0);
    tone += (1.0 - tone) * min((hair + hotv + g) * (0.74 + 0.38 * p.r), 1.0);
    float place = clamp(m.w + (d.a - 0.5) * fine.y + (tooth - 0.5) * fine.z, 0.0, 1.0);
    highp vec2 at = vec2(min(tone, 1.0) * 0.99609375 + 0.001953125, place * 0.24609375 + 0.001953125 + rows.x);
    float a = min(1.0, tone * cover.x);
    a *= a * (3.0 - 2.0 * a) * cover.y;
    o = vec4(texture(colors, at).rgb + (p.a - 0.5) * 0.0039, 1.0) * a;
}
