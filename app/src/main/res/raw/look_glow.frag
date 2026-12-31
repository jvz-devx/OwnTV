#version 300 es
// Glow: place in the color list and how far the grain moves it. The grain itself stands still. LookPainter.glow is the same.
// Half precision is enough for lightness and color; a place in a texture and in the dither need all of it.
precision mediump float;

uniform mediump sampler2D pattern0;
uniform mediump sampler2D colors;
uniform mediump sampler2D noise;
uniform highp vec2 rows;   // from a place in the list to a row of the colors: times, then plus

in highp vec2 inPattern;
in highp vec2 inNoise;
in highp float inDither;
in float light;   // see gleam in look_place.vert
out vec4 color;

void main() {
    vec2 here = texture(pattern0, inPattern).rg * light;
    // The square of noise is laid with a jump per row of squares, so the eye finds no rows in it.
    vec2 grain = texture(noise, vec2(inNoise.x + floor(inNoise.y) * 0.37890625, inNoise.y)).rg;
    float place = here.r * 1.0029412 + here.g * (grain.r * 0.9990235 - 0.5014706);
    // Half a row back: the still picture takes the row itself and never mixes it with the next one.
    vec3 full = texture(colors, vec2(grain.g * 0.98837209 + 0.00193798, clamp(place - 0.0019608, 0.0, 1.0) * rows.x + rows.y)).bgr;
    float dither = fract(52.9829189 * fract(inDither));
    color = vec4(full * 1.0029412 + (dither * 0.0038 - 0.0019), 1.0);
}
