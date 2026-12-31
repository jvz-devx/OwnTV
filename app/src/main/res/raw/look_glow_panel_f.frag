#version 300 es
// Flat column panel fill (premultiplied alpha).
precision mediump float;

uniform vec4 col;
out vec4 o;

void main() {
    o = col;
}
