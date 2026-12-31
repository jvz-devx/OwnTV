#version 300 es
// Silk and ribbed glass: lightness, place in the color list and share of the color. LookPainter.shaded is the same.
// Half precision is enough for lightness and color; a place in a texture and in the dither need all of it.
precision mediump float;

uniform mediump sampler2D pattern0;
uniform mediump sampler2D colors;
uniform float page;       // the lightness of the page
uniform highp vec2 rows;  // from a lightness to a row of the colors: times, then plus

in highp vec2 inPattern;
in highp float inDither;
in float light;      // see gleam in look_place.vert
out vec4 color;

void main() {
    vec3 here = texture(pattern0, inPattern).rgb;
    here.r = mix(page, here.r, light);
    highp float row = here.r * rows.x + rows.y;
    vec3 full = texture(colors, vec2(here.g * 0.99127907 + 0.00193798, row)).bgr;
    vec3 bare = texture(colors, vec2(0.99612403, row)).bgr;
    // A dither smaller than one step of the screen that stands still: slow dark gradients show no stripes.
    float line = fract(inDither);
    vec3 dither = fract(52.9829189 * line + vec3(0.0, 0.33, 0.67)) * 0.0038 - 0.0019;
    color = vec4(mix(bare, full, min(here.b * 1.0029412, 1.0)) * 1.0029412 + dither, 1.0);
}
