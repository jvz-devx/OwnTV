#version 300 es
// The page without a pattern, coming in over what is there. Always with look_front.frag.
uniform vec3 page;

void main() {
    float dither = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715))));
    finish(page, front(0, 0.0).x, fract(dither + vec3(0.0, 0.33, 0.67)));
}
