#version 300 es
precision mediump float;

in vec2 d;

uniform vec3 col;

out vec4 o;

void main() {
    float f = max(0.0, 1.0 - dot(d, d));
    f *= f;
    o = vec4(col * f, 0.0);
}
