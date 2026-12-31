#version 300 es
precision mediump float;

in vec3 c;
in highp float e;

uniform highp float invHw2;
uniform float gain;

out vec4 o;

void main() {
    float k = max(0.0, 1.0 - e * e * invHw2);
    o = vec4(c * (gain * k * k), 0.0);
}
