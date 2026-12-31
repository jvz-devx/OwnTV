#version 300 es
precision mediump float;

in highp vec2 uv;

uniform mediump sampler2D T;

out vec4 o;

void main() {
    o = vec4(texture(T, uv).rgb, 0.0);
}
