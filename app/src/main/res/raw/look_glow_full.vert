#version 300 es
// Full-screen triangle for Glow offscreen simulation and soft-light passes.
out highp vec2 s;

void main() {
    vec2 a = vec2(float(gl_VertexID & 1), float(gl_VertexID >> 1)) * 2.0;
    s = a;
    gl_Position = vec4(a * 2.0 - 1.0, 0.0, 1.0);
}
