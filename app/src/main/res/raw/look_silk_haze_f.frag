#version 300 es
precision mediump float;

in vec2 d;
in highp vec2 n;

uniform vec3 col;
uniform sampler2D G;

out vec4 o;

void main() {
    float f = max(0.0, 1.0 - dot(d, d));
    f *= f;
    vec3 c = col * f + (texture(G, n).r - 0.5) * 0.008 * min(1.0, f * 20.0);
    o = vec4(max(c, 0.0), 0.0);
}
