#version 300 es
// Glow level 1 old-edge tile vertex shader: lit tiles at the fading old edge and away from the new edge.
precision highp float;
precision mediump sampler2D;

layout(location = 0) in vec2 q;
layout(location = 1) in vec2 c;

uniform sampler2D M;
uniform float side;

out highp vec2 P;
flat out mediump float w;

void main() {
    vec4 m = texelFetch(M, ivec2(c), 0);
    bool on = m.b > 0.5 && m.g < 0.5;
    w = m.a;
    P = (c + q) * 40.0;
    vec2 g = on ? P : vec2(-400.0);
    gl_Position = vec4((g.x / 960.0 - 1.0) * side, 1.0 - g.y / 540.0, 0.0, 1.0);
}
