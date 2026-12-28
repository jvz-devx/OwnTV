#version 300 es
// Silk and ribbed glass: lightness, place in the color list and share of the color. LookPainter.shaded is the same.
precision highp float;

uniform highp sampler2D pattern;
uniform highp sampler2D colors;
uniform float page;  // the lightness of the page
uniform vec2 rows;   // from a lightness to a row of the colors: times, then plus

in vec2 inPattern;
in float light;      // see gleam in look_place.vert
out vec4 color;

void main() {
    vec3 here = texture(pattern, inPattern).rgb;
    here.r = mix(page, here.r, light);
    float row = here.r * rows.x + rows.y;
    vec3 full = texture(colors, vec2((here.g * 255.75 + 0.5) / 258.0, row)).rgb;
    vec3 bare = texture(colors, vec2(257.0 / 258.0, row)).rgb;
    // A dither smaller than one step of the screen that stands still: slow dark gradients show no stripes.
    float dither = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715))));
    vec3 mixed = mix(bare, full, min(here.b * 1.0029412, 1.0)).bgr * 1.0029412;
    color = vec4(mixed + (fract(dither + vec3(0.0, 0.33, 0.67)) - 0.5) * 0.0038, 1.0);
}
