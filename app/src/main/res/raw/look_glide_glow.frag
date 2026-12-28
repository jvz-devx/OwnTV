#version 300 es
// Glow on its way: look_glow.frag with the patterns mixed before they get their color, so it is one band all the time.
precision highp float;

uniform highp sampler2D pattern0;
uniform highp sampler2D pattern1;
uniform highp sampler2D pattern2;
uniform highp sampler2D pattern3;
uniform highp sampler2D colors;
uniform highp sampler2D noise;
uniform vec4 shares;
uniform vec4 rows;   // from a place in the list to a row of the colors: times, then plus; the same for the column
uniform float column; // how much of the panel the column has here

in vec2 inPattern0;
in vec2 inPattern1;
in vec2 inPattern2;
in vec2 inPattern3;
in vec2 inNoise;
in float shown;
in float light;
out vec4 color;

void main() {
    vec2 here = shares.x * texture(pattern0, inPattern0).rg + shares.y * texture(pattern1, inPattern1).rg;
    // Only when somebody turned back halfway.
    if (shares.z > 0.0) here += shares.z * texture(pattern2, inPattern2).rg;
    if (shares.w > 0.0) here += shares.w * texture(pattern3, inPattern3).rg;
    here *= shown * light;
    vec2 grain = texture(noise, vec2(inNoise.x + floor(inNoise.y) * 0.37890625, inNoise.y)).rg;
    float place = here.r * 1.0029412 + here.g * 0.5014706 * (grain.r * 1.9921875 - 1.0);
    vec2 at = vec2((grain.g * 255.0 + 0.5) / 258.0, clamp(place - 0.0019608, 0.0, 1.0));
    vec3 full = texture(colors, vec2(at.x, at.y * rows.x + rows.y)).bgr;
    if (column > 0.0) full = mix(full, texture(colors, vec2(at.x, at.y * rows.z + rows.w)).bgr, column);
    float dither = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715))));
    color = vec4(full * 1.0029412 + (dither - 0.5) * 0.0038, 1.0);
}
