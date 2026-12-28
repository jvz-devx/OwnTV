#version 300 es
// Glow: place in the color list and how far the grain moves it. The grain itself stands still. LookPainter.glow is the same.
precision highp float;

uniform highp sampler2D pattern;
uniform highp sampler2D colors;
uniform highp sampler2D noise;
uniform vec2 rows;   // from a place in the list to a row of the colors: times, then plus

in vec2 inPattern;
in vec2 inNoise;
in float light;   // see gleam in look_place.vert
out vec4 color;

void main() {
    vec2 here = texture(pattern, inPattern).rg * light;
    // The square of noise is laid with a jump per row of squares, so the eye finds no rows in it.
    vec2 grain = texture(noise, vec2(inNoise.x + floor(inNoise.y) * 0.37890625, inNoise.y)).rg;
    float place = here.r * 1.0029412 + here.g * 0.5014706 * (grain.r * 1.9921875 - 1.0);
    // Half a row back: the still picture takes the row itself and never mixes it with the next one.
    vec3 full = texture(colors, vec2((grain.g * 255.0 + 0.5) / 258.0, clamp(place - 0.0019608, 0.0, 1.0) * rows.x + rows.y)).bgr;
    float dither = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715))));
    color = vec4(full * 1.0029412 + (dither - 0.5) * 0.0038, 1.0);
}
