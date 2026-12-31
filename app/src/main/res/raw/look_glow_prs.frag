#version 300 es
// Glow level 0 double-round Jacobi pressure pass (160x90 R16F).
precision highp float;
precision highp sampler2D;

uniform sampler2D Q;
uniform sampler2D G;

in vec2 s;
out vec4 o;

#define qAt(i, j) textureOffset(Q, s, ivec2(i, j)).x

void main() {
    float p = (
        4.0 * qAt(0, 0)
        + 2.0 * (qAt(1, 1) + qAt(1, -1) + qAt(-1, 1) + qAt(-1, -1))
        + qAt(2, 0) + qAt(-2, 0) + qAt(0, 2) + qAt(0, -2)
    ) * 0.0625 - texture(G, s).x;
    o = vec4(p, 0.0, 0.0, 0.0);
}
