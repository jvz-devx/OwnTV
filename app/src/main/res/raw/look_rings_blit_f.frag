#version 300 es
precision mediump float;
precision mediump sampler2D;
in highp vec2 uv;
uniform sampler2D T;
out vec4 o;

void main() {
    o = texture(T, uv);
}
