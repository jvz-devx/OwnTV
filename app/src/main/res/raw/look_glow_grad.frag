#version 300 es
// Glow level 0 pressure gradient subtraction (160x90 RG16F).
precision highp float;
precision highp sampler2D;

uniform sampler2D V;
uniform sampler2D Q;

in vec2 s;
out vec4 o;

void main() {
    vec2 dx = vec2(1.0 / 160.0, 0.0);
    vec2 dy = vec2(0.0, 1.0 / 90.0);
    vec2 v = texture(V, s).xy - 0.5 * vec2(
        texture(Q, s + dx).x - texture(Q, s - dx).x,
        texture(Q, s + dy).x - texture(Q, s - dy).x
    );
    o = vec4(v, 0.0, 0.0);
}
