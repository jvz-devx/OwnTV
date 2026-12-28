#version 300 es
// Silk on its way: look_shaded.frag with the patterns mixed before they get their color, so it is one cloth all the time.
precision highp float;

uniform highp sampler2D pattern0;
uniform highp sampler2D pattern1;
uniform highp sampler2D pattern2;
uniform highp sampler2D pattern3;
uniform highp sampler2D colors;
uniform vec4 shares;
uniform vec4 rows;    // from a lightness to a row of the colors: times, then plus; the same for the column
uniform float page;   // the lightness of the page
uniform float column; // how much of the panel the column has here

in vec2 inPattern0;
in vec2 inPattern1;
in vec2 inPattern2;
in vec2 inPattern3;
in float shown;
in float light;
#ifdef FRONT
uniform highp sampler2D colors1;
uniform highp sampler2D colors2;
#else
out vec4 color;
#endif

// The place in the list and the share of the color count for as much as there is to see of them. A plain mean would turn
// a cloth that fades to the page gray on its way.
vec4 sum = vec4(0.0);  // lightness, place, share, and how much the last two count for
const float BARE = 0.15;

void add(vec3 here, float much) {
    float counts = much * (abs(here.r - page) + 0.3 * here.b + BARE);
    sum += vec4(here.r * much, here.gb * counts, counts);
}

vec3 colored(highp sampler2D from, vec3 here, vec2 row) {
    float y = here.r * row.x + row.y;
    vec3 full = texture(from, vec2((here.g * 255.75 + 0.5) / 258.0, y)).bgr;
    vec3 bare = texture(from, vec2(257.0 / 258.0, y)).bgr;
    return mix(bare, full, min(here.b * 1.0029412, 1.0));
}

vec3 painted(highp sampler2D from, vec3 here) {
    vec3 mixed = colored(from, here, rows.xy);
    if (column > 0.0) mixed = mix(mixed, colored(from, here, rows.zw), column);
    return mixed * 1.0029412;
}

#ifdef FRONT
vec3 brighter(vec3 here, float much) { return vec3(clamp(page + (here.r - page) * much, 0.0, 1.0), here.gb); }
#endif

void main() {
    add(texture(pattern0, inPattern0).rgb, shares.x);
    add(texture(pattern1, inPattern1).rgb, shares.y);
    // Only when somebody turned back halfway.
    if (shares.z > 0.0) add(texture(pattern2, inPattern2).rgb, shares.z);
    if (shares.w > 0.0) add(texture(pattern3, inPattern3).rgb, shares.w);
    // A bright fold that was below the screen passes by on the way: a little calmer, or it would flash.
    float rest = dot(shares, shares);
    float calm = 0.9 + 0.1 * rest * rest * rest;
    vec3 here = vec3(mix(page, sum.x, shown * calm * light), sum.y / sum.w, sum.z / sum.w);
    here.b *= shown * sum.w / (shown * sum.w + (1.0 - shown) * BARE);
    float dither = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715))));
#ifdef FRONT
    float bright = min(abs(here.r - page) * 2.2, 1.0);
    vec2 come = front(0, bright);
    vec3 mixed = painted(colors, brighter(here, come.y));
    if (coats > 0) { vec2 f = front(1, bright); mixed = mix(mixed, painted(colors1, brighter(here, f.y)), f.x); }
    if (coats > 1) { vec2 f = front(2, bright); mixed = mix(mixed, painted(colors2, brighter(here, f.y)), f.x); }
    finish(mixed, come.x, fract(dither + vec3(0.0, 0.33, 0.67)));
#else
    color = vec4(painted(colors, here) + (fract(dither + vec3(0.0, 0.33, 0.67)) - 0.5) * 0.0038, 1.0);
#endif
}
