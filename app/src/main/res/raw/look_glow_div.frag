#version 300 es
// Glow level 0 divergence (160x90 R16F), prepared for two-round pressure relaxation.
precision highp float;
precision highp sampler2D;

uniform sampler2D V;

in vec2 s;
out vec4 o;

#define vAt(i, j) texture(V, s + vec2(i, j) / vec2(160.0, 90.0)).xy

void main() {
    vec2 a = vAt(1.0, 1.0);
    vec2 b = vAt(-1.0, 1.0);
    vec2 c = vAt(1.0, -1.0);
    vec2 d = vAt(-1.0, -1.0);
    float div = 0.15625 * (vAt(1.2, 0.0).x - vAt(-1.2, 0.0).x + vAt(0.0, 1.2).y - vAt(0.0, -1.2).y)
        + 0.03125 * (a.x - b.x + c.x - d.x + a.y + b.y - c.y - d.y);
    ivec2 p = ivec2(gl_FragCoord.xy);
    if (p.x == 0 || p.y == 0 || p.x == 159 || p.y == 89) {
        div += 0.03125 * (vAt(1.0, 0.0).x - vAt(-1.0, 0.0).x + vAt(0.0, 1.0).y - vAt(0.0, -1.0).y);
    }
    o = vec4(div, 0.0, 0.0, 0.0);
}
