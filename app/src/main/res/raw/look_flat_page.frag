#version 300 es
// The page without a pattern, coming in over what is there. Always with look_front.frag.
uniform vec3 page;
in highp float inDither;

void main() {
    float line = fract(inDither);
    finish(page, front(0, 0.0).x, fract(52.9829189 * line + vec3(0.0, 0.33, 0.67)));
}
