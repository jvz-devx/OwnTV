#version 300 es
precision highp float;
precision highp int;

layout(location = 0) in vec2 q;

uniform highp sampler2D R;
uniform mediump sampler2D CM;
uniform mediump sampler2D LUT;
uniform int row;
uniform float side;
uniform float flipX;
uniform float lum;
uniform float hw;
uniform vec4 cw;
uniform vec3 flashCol;
uniform vec3 coreCol;
uniform vec3 glintCol;

out mediump vec3 c;
out highp float e;
out mediump float r;
out mediump float hf;

const float NN = 71.0;

vec4 atR(int i, int idx) {
    return texelFetch(R, ivec2(clamp(i, 0, 71), row * 3 + idx), 0);
}

vec4 linR(float g, int idx) {
    int i = int(g);
    return mix(atR(i, idx), atR(i + 1, idx), g - float(i));
}

void line(float g, out vec4 p, out vec2 t) {
    int i = int(min(g, NN - 1e-3));
    float f = g - float(i);
    float ee = 1.0 - f;
    vec4 a0 = atR(i - 1, 0);
    vec4 b0 = atR(i, 0);
    vec4 c0 = atR(i + 1, 0);
    vec4 d0 = atR(i + 2, 0);
    p = (a0 * ee * ee * ee + b0 * (3.0 * f * f * f - 6.0 * f * f + 4.0) + c0 * (3.0 * ee * ee * ee - 6.0 * ee * ee + 4.0) + d0 * f * f * f) / 6.0;
    t = (-a0 * ee * ee + b0 * (3.0 * f * f - 4.0 * f) + c0 * (1.0 + 2.0 * f - 3.0 * f * f) + d0 * f * f).xy * -0.5;
    t = length(t) < 1e-3 ? vec2(1.0, 0.0) : normalize(t);
}

vec3 lutc(float t, float hue) {
    t = clamp(t, 0.004, 0.996);
    float h = smoothstep(0.25, 0.75, hue);
    float bd = 4.0 * hue * (1.0 - hue);
    bd *= bd;
    return textureLod(LUT, vec2(t, 0.25 + 0.5 * h), 0.0).rgb * (1.0 - 0.4 * bd) + flashCol * bd * (0.06 + 0.42 * t);
}

void main() {
    vec4 p;
    vec2 t;
    line(q.x, p, t);
    float g = min(q.x, NN - 1e-3);
    vec4 r1 = linR(g, 1);
    vec4 r2 = linR(g, 2);
    vec2 n = vec2(-t.y, t.x) * side;
    float dt = r2.y;
    float cm = 1.0 - dot(textureLod(CM, p.xy / vec2(1920.0, 1080.0), 0.0), cw);
    float w = p.z * 0.5;
    float thin = 1.0 - smoothstep(1.6, 9.0, w);
    float core = exp(-dt / 22.0);
    float tr = exp(-dt / 170.0) * 0.35;
    float E = (0.74 + 0.5 * r1.w) * mix(1.10, 1.22, thin) * lum * mix(0.40, 1.0, smoothstep(0.0, 60.0, dt)) *
        (1.0 + r1.y * (0.16 - 0.40 * (0.5 + 0.5 * sin(p.w * 2.4 + r2.x * 0.0052))));
    vec3 ec = lutc(0.66, r1.y);
    c = ec * E + (lutc(0.92, r1.y) * (core * 1.5 + tr * 1.9) + coreCol * core * core) * r2.z +
        (lutc(0.92, r1.y) * 1.3 + glintCol) * r2.w;
    c *= r1.z * cm;
    hf = smoothstep(0.0, 40.0, dt);
    r = 0.85;
    e = q.y * hw;
    vec2 X = p.xy + n * e;
    gl_Position = vec4((X.x / 960.0 - 1.0) * flipX, 1.0 - X.y / 540.0, 0.0, 1.0);
}
