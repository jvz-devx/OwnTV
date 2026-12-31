#version 300 es
// Glow text-safe cushion veil (120x68 R8), instanced and rendered only when the screen layout changes.
precision highp float;

layout(location = 0) in vec4 r;
layout(location = 1) in float a;
layout(location = 2) in vec2 PD;

out vec2 q;
flat out vec3 h;

void main() {
    int i = gl_VertexID;
    vec2 c = vec2(i == 1 || i > 3 ? 1.0 : 0.0, i == 2 || i == 3 || i == 5 ? 1.0 : 0.0) * 2.0 - 1.0;
    vec2 m = r.zw * 0.5;
    vec2 p = r.xy + m + c * (m + PD);
    q = c * (m + PD) / PD;
    h = vec3(m / PD, a);
    gl_Position = vec4(p.x / 960.0 - 1.0, 1.0 - p.y / 540.0, 0.0, 1.0);
}
