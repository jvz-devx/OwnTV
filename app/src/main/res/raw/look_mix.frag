#version 300 es
// Two tables of colors mixed into a third, a pixel for every color in them: the way to the hue of a title. See LookTintMix.
precision highp float;

uniform highp sampler2D from;
uniform highp sampler2D to;
uniform float share;

out vec4 color;

void main() {
    ivec2 at = ivec2(gl_FragCoord.xy);
    color = mix(texelFetch(from, at, 0), texelFetch(to, at, 0), share);
}
