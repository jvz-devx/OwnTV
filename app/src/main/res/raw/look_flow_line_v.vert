#version 300 es
// Flow step 2 (level 0, SUB = 3): instanced Catmull-Rom ribbon strip drawn straight to screen.
precision highp float;
precision highp int;

layout(location = 0) in vec2 p0;
layout(location = 1) in vec4 p1;
layout(location = 2) in vec4 p2;
layout(location = 3) in vec2 p3;
layout(location = 4) in vec4 b1;
layout(location = 5) in vec4 b2;
layout(location = 6) in float q1;
layout(location = 7) in float q2;

uniform float px;
uniform vec4 ed;
uniform float side;

out mediump vec4 A;
out mediump vec2 D;

void main() {
    int e1 = int(q1);
    int e2 = int(q2);
    A = vec4(0.0);
    D = vec2(0.0);
    gl_Position = vec4(2.0, 2.0, 0.0, 1.0);
    if ((e1 & 2) != 0 || max(p1.w, p2.w) < 0.006) return;

    float t = float(gl_VertexID >> 1) * 0.333333;
    float s = float(gl_VertexID & 1) * 2.0 - 1.0;
    float t2 = t * t;
    float t3 = t2 * t;
    vec2 m1 = (e1 & 1) != 0 ? (p2.xy - p1.xy) : (p2.xy - p0) * 0.5;
    vec2 m2 = (e2 & 2) != 0 ? (p2.xy - p1.xy) : (p3 - p1.xy) * 0.5;
    vec2 p = (2.0 * t3 - 3.0 * t2 + 1.0) * p1.xy
        + (t3 - 2.0 * t2 + t) * m1
        + (3.0 * t2 - 2.0 * t3) * p2.xy
        + (t3 - t2) * m2;
    vec2 d = 6.0 * (t2 - t) * (p1.xy - p2.xy)
        + (3.0 * t2 - 4.0 * t + 1.0) * m1
        + (3.0 * t2 - 2.0 * t) * m2;

    vec2 wa = mix(p1.zw, p2.zw, t);
    vec4 b = mix(b1, b2, t);
    float w = max(wa.x * min(1.0, 0.35 + wa.y * 4.0), 0.8 * px);
    float R = w * 2.10;
    A = vec4(b.rgb, wa.y);
    D = vec2(s, wa.y * b.w);
    float k = clamp((p.y - ed.x) * ed.y, 0.0, 1.0);
    k *= k * (3.0 - 2.0 * k) * ed.z;
    A *= k;
    D.y *= k;
    p += vec2(-d.y, d.x) * (s * R * inversesqrt(max(dot(d, d), 1e-6)));
    gl_Position = vec4((p.x / 960.0 - 1.0) * side, 1.0 - p.y / 540.0, 0.0, 1.0);
}
