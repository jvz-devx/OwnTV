#version 300 es
// Glow on its way: look_glow.frag with the patterns mixed before they get their color, so it is one band all the time.
precision mediump float;

uniform mediump sampler2D pattern0;
uniform mediump sampler2D pattern1;
uniform mediump sampler2D pattern2;
uniform mediump sampler2D pattern3;
uniform mediump sampler2D colors;
uniform mediump sampler2D noise;
uniform highp vec4 shares;
uniform highp vec4 rows;   // from a place in the list to a row of the colors: times, then plus; the same for the column
uniform float column; // how much of the panel the column has here

in highp vec2 inPattern0;
in highp vec2 inPattern1;
in highp vec2 inPattern2;
in highp vec2 inPattern3;
in highp vec2 inNoise;
in highp float inDither;
in float shown;
in float light;
#ifdef FRONT
uniform mediump sampler2D colors1;
uniform mediump sampler2D colors2;
#else
out vec4 color;
#endif

vec3 painted(mediump sampler2D from, highp vec2 at) {
    vec3 full = texture(from, vec2(at.x, at.y * rows.x + rows.y)).bgr;
    if (column > 0.0) full = mix(full, textureLod(from, vec2(at.x, at.y * rows.z + rows.w), 0.0).bgr, column);
    return full * 1.0029412;
}

// Where in the colors: the grain turns the hue and moves the place in the list.
highp vec2 grained(vec2 here, vec2 grain) {
    float place = here.r * 1.0029412 + here.g * (grain.r * 0.9990235 - 0.5014706);
    return vec2(grain.g * 0.98837209 + 0.00193798, clamp(place - 0.0019608, 0.0, 1.0));
}

void main() {
    vec2 here = shares.x * texture(pattern0, inPattern0).rg + shares.y * texture(pattern1, inPattern1).rg;
    // Only when somebody turned back halfway.
    if (shares.z > 0.0) here += shares.z * texture(pattern2, inPattern2).rg + shares.w * texture(pattern3, inPattern3).rg;
    here *= shown * light;
    vec2 grain = texture(noise, vec2(inNoise.x + floor(inNoise.y) * 0.37890625, inNoise.y)).rg;
    float dither = fract(52.9829189 * fract(inDither));
#ifdef FRONT
    vec2 come = front(0, here.r);
    vec3 mixed = painted(colors, grained(here * vec2(come.y, 1.0), grain));
    if (coats > 0) { vec2 f = front(1, here.r); mixed = mix(mixed, painted(colors1, grained(here * vec2(f.y, 1.0), grain)), f.x); }
    if (coats > 1) { vec2 f = front(2, here.r); mixed = mix(mixed, painted(colors2, grained(here * vec2(f.y, 1.0), grain)), f.x); }
    finish(mixed, come.x, vec3(dither));
#else
    color = vec4(painted(colors, grained(here, grain)) + (dither * 0.0038 - 0.0019), 1.0);
#endif
}
