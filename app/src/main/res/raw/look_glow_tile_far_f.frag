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
    float g = texelFetch(G, ivec2(P) & 255, 0).r;
    c *= c * (g * w.x + w.y);
    // One step of the screen of noise per channel, so slow dark light shows no steps and no patches of colour.
    vec3 n = fract(g * vec3(9.7, 13.3, 17.9)) - 0.5;
    o = vec4(c + n * min(c + 0.0039, 0.0078), 0.0);
}
