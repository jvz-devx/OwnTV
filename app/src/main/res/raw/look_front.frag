// What a look needs to come in and to go: put in front of the other shaders for the introduction, see LookProgram. A front is
// a circle with a soft edge that starts somewhere on the screen. In its edge the pattern is brighter, and what is bright
// comes a little before the rest. The first front is that of the look itself, the others are those of colors over it.
#define FRONT
precision mediump float;

uniform highp vec4 fronts[3];  // its middle, how far it has come and how soft its edge is, in pixels of the screen
uniform highp vec2 crests[3];  // how much brighter the edge is, and how far what is bright runs ahead
uniform int coats;       // how many colors there are over the first
uniform float much;      // how much there is of the look as a whole
uniform vec4 dawn;       // a color the edge takes, and how much of it
uniform vec4 panel;      // the panel over the column, and how much of it there is here

in highp vec2 on;        // where on the screen
out vec4 color;

// How much of it there is here, and how much brighter it is.
vec2 front(int i, float bright) {
    highp vec4 f = fronts[i];
    highp float far = length(on - f.xy) - bright * crests[i].y;
    highp float crest = (far - f.z + 0.62 * f.w) / (0.4 * f.w);
    return vec2(1.0 - smoothstep(f.z - f.w, f.z, far), 1.0 + crests[i].x * exp(-crest * crest));
}

void finish(vec3 mixed, float share, vec3 dither) {
    vec3 out1 = mix(mix(mixed, panel.rgb, panel.a), dawn.rgb, dawn.a * (1.0 - smoothstep(0.15, 0.95, share)));
    color = vec4(out1 + (dither * 0.0038 - 0.0019), share * much);
}
