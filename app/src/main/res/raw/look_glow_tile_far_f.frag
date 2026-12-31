#version 300 es
// Glow level 1 far-tile fragment shader: 1 read of precomputed color + 1 read of grain.
precision mediump float;

in highp vec2 P;
in mediump vec2 w;

uniform mediump sampler2D C;
uniform mediump sampler2D G;

out vec4 o;

void main() {
    vec3 c = texture(C, vec2(P.x / 1920.0, 1.0 - P.y / 1080.0)).rgb;
    o = vec4(c * (texelFetch(G, ivec2(P) & 255, 0).r * w.x + w.y), 0.0);
}
