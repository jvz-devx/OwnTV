#version 300 es
precision mediump float;

in highp vec4 gq;
in vec4 gd;
flat in vec4 gk;
in vec4 v2;
in vec4 v3;
in vec3 pale;
flat in vec4 fb;
in vec3 room;

uniform mediump sampler2D F;
uniform mediump sampler2D U;
uniform mediump sampler2D grain;
uniform mediump sampler2D E;

out vec4 o;

void main() {
    float c = v2.x;
    float bd = c * (0.7 + 1.2 * c * c) * gd.z;
    vec3 f = texture(F, gq.xy + vec2(bd * gk.x - c * gk.y, bd * gk.z)).rgb;
    vec3 L = texture(U, vec2(f.x, v3.x)).rgb * (v2.z * gd.w);
    L += texture(U, vec2(f.y, v3.x)).rgb * (f.z * v3.y * gd.w);
    float t0 = clamp(c * 1.54 + 0.23, 0.0, 1.0);
    float shade = 1.0 - 0.42 * t0 * t0 * (3.0 - 2.0 * t0);
    L = L * (shade * fb.w) + room;
    float bright = dot(L, vec3(0.3, 0.6, 0.1));
    vec3 el = texture(E, vec2(gd.x, 0.5)).rgb;
    float err = exp2(gd.y * -120.0);
    L += pale * (el.r * 0.6 * (bright * 0.30 * v3.w + v2.w) * fb.w + err * 0.12 * v2.w);
    vec3 m = clamp(L - 0.58, 0.0, 0.7);
    L = min(L, 0.58) + m * (0.873 - 0.622 * m);
    float g = texture(grain, gq.zw).r - 0.5;
    L += g * (0.011 + 0.05 * L) * min(dot(L, vec3(50.0)), 1.0);
    o = vec4(max(L, 0.0), 0.0);
}
