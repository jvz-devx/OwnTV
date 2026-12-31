#version 300 es
// One triangle over the whole surface, for a page without a pattern.
precision highp float;

uniform vec2 dither;  // see look_place.vert
uniform float side;  // -1 in a right-to-left language
out vec2 on;
out float inDither;

void main() {
    vec2 at = vec2(float(gl_VertexID & 1), float(gl_VertexID >> 1)) * 2.0;
    on = at * vec2(1920.0, 1080.0);
    gl_Position = vec4((at.x * 2.0 - 1.0) * side, 1.0 - at.y * 2.0, 0.0, 1.0);
    inDither = dot(gl_Position.xy * 0.5 + 0.5, dither);
}
