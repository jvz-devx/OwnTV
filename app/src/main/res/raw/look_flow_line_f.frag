#version 300 es
// Flow ribbon fragment shader: soft (1 - x^2)^4 core with dark edge, no textures, mediump.
precision mediump float;

in vec4 A;
in vec2 D;
uniform vec4 page;
out vec4 o;

void main() {
    float f = 1.0 - D.x * D.x;
    float c = f * f;
    c *= c;
    o = A * c + page * (D.y * (f - c));
}
