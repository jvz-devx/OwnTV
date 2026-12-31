#version 300 es
// Glow transition spark fragment shader: point of light with a long soft foot.
precision mediump float;

in highp vec2 uv;

uniform highp vec4 b;
uniform vec2 k;
uniform mediump sampler2D L;
uniform mediump sampler2D G;

out vec4 o;

void main() {
    highp vec2 P = uv * vec2(1920.0, 1080.0);
    highp vec2 q = (P - b.xy) * b.z;
    q.y *= k.y;
    float r = length(q);
    float v = b.w * (1.5 * exp(-r * r * 1.2) + 0.42 * exp(-r * 0.9) + 0.05 * exp(-r * 0.32)) * clamp(2.2 - r * 0.14, 0.0, 1.0);
    v += (texelFetch(G, ivec2(P) & 255, 0).r - 0.5) * 0.25 * v;
    o = vec4(texture(L, vec2(v * 0.3333333, k.x)).rgb, 0.0);
}
