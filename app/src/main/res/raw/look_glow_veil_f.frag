#version 300 es
// Glow text-safe cushion veil fragment shader (MAX blend).
precision mediump float;

in highp vec2 q;
flat in highp vec3 h;
out vec4 o;

void main() {
    vec2 d = max(abs(q) - h.xy, 0.0);
    float k = 1.0 - clamp(length(d), 0.0, 1.0);
    o = vec4(h.z * k * k * (3.0 - 2.0 * k));
}
