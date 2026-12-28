#version 300 es
// Ribbed glass on its way: look_shaded.frag with the two patterns mixed before they get their color.
precision highp float;

uniform highp sampler2D pattern0;
uniform highp sampler2D pattern1;
uniform highp sampler2D colors;
uniform vec4 rows;   // from a lightness to a row of the colors: times, then plus
uniform float page;  // the lightness of the page
#ifdef FRONT
uniform highp sampler2D colors1;
uniform highp sampler2D colors2;
#else
uniform vec4 panel;  // the panel of the column, and how much of it there is here
out vec4 color;
#endif

in vec2 inMenu;
in vec2 inWhole;
in float whole;
in float light;
flat in float hasMenu;

vec3 painted(highp sampler2D from, vec3 here) {
    float row = here.r * rows.x + rows.y;
    vec3 full = texture(from, vec2((here.g * 255.75 + 0.5) / 258.0, row)).rgb;
    vec3 bare = texture(from, vec2(257.0 / 258.0, row)).rgb;
    return mix(bare, full, min(here.b * 1.0029412, 1.0)).bgr * 1.0029412;
}

#ifdef FRONT
// The edge of a front is half as bright on glass: the rim of the light is bright already.
vec3 brighter(vec3 here, float much) { return vec3(clamp(page + (here.r - page) * mix(1.0, much, 0.5), 0.0, 1.0), here.gb); }
#endif

void main() {
    vec3 menu = hasMenu > 0.5 ? texture(pattern0, inMenu).rgb : vec3(page, 0.0, 0.0);
    vec3 all = texture(pattern1, inWhole).rgb;
    // As in look_glide_silk.frag: what is bare counts for little, so the light does not turn gray when it fades.
    vec2 counts = vec2(1.0 - whole, whole) * (abs(vec2(menu.r, all.r) - page) + 0.3 * vec2(menu.b, all.b) + 0.15);
    vec3 here = vec3(mix(menu.r, all.r, whole), (menu.gb * counts.x + all.gb * counts.y) / (counts.x + counts.y));
    here.r = mix(page, here.r, light);
    float dither = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715))));
#ifdef FRONT
    float bright = min(here.g * here.b * 1.4, 1.0);
    vec2 come = front(0, bright);
    vec3 mixed = painted(colors, brighter(here, come.y));
    if (coats > 0) { vec2 f = front(1, bright); mixed = mix(mixed, painted(colors1, brighter(here, f.y)), f.x); }
    if (coats > 1) { vec2 f = front(2, bright); mixed = mix(mixed, painted(colors2, brighter(here, f.y)), f.x); }
    finish(mixed, come.x, fract(dither + vec3(0.0, 0.33, 0.67)));
#else
    color = vec4(mix(painted(colors, here), panel.rgb, panel.a) + (fract(dither + vec3(0.0, 0.33, 0.67)) - 0.5) * 0.0038, 1.0);
#endif
}
