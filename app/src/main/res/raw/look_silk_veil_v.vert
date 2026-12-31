#version 300 es
precision highp float;
precision highp int;

layout(location = 0) in vec2 q;

uniform highp sampler2D R;
uniform mediump sampler2D CM;
uniform int row;
uniform float side;
uniform float flipX;
uniform float padScale;
uniform vec4 cw;

out highp vec3 st;
out mediump vec4 k;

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
    float e = 1.0 - f;
    vec4 a0 = atR(i - 1, 0);
    vec4 b0 = atR(i, 0);
    vec4 c0 = atR(i + 1, 0);
    vec4 d0 = atR(i + 2, 0);
    p = (a0 * e * e * e + b0 * (3.0 * f * f * f - 6.0 * f * f + 4.0) + c0 * (3.0 * e * e * e - 6.0 * e * e + 4.0) + d0 * f * f * f) / 6.0;
    t = (-a0 * e * e + b0 * (3.0 * f * f - 4.0 * f) + c0 * (1.0 + 2.0 * f - 3.0 * f * f) + d0 * f * f).xy * -0.5;
    t = length(t) < 1e-3 ? vec2(1.0, 0.0) : normalize(t);
}

void main() {
    vec4 p;
    vec2 t;
    line(q.x, p, t);
    vec4 r1 = linR(min(q.x, NN - 1e-3), 1);
    vec2 n = vec2(-t.y, t.x) * side;
    float c = cos(p.w);
    float b = r1.x;
    float w = p.z * c;
    vec2 X = p.xy + (n * cos(b) - t * sin(b)) * w * (1.0 - q.y);
    float cm = 1.0 - dot(textureLod(CM, X / vec2(1920.0, 1080.0), 0.0), cw);
    st = vec3(q.x / NN, (float(row) + 0.5 + (q.y - 0.5) / padScale) * 0.25, (1.0 - q.y) * w * cos(b));
    k = vec4(r1.z * cm * smoothstep(1.0, 9.0, w), smoothstep(3.0, 46.0, p.z * 0.5), 1.0, q.y * 2.0 - 1.0);
    gl_Position = vec4((X.x / 960.0 - 1.0) * flipX, 1.0 - X.y / 540.0, 0.0, 1.0);
}
