#version 300 es
// Ribbed glass on its way between the menu and the whole screen. The ribs stay where they are: the glass comes in from the
// menu, rib after rib, and the light behind it comes up from the foot of the screen.
precision highp float;

uniform vec4 area;          // left, top, width and height of the surface, in pixels of the screen
uniform float share;        // 0: only the menu, 1: the whole screen
uniform vec4 pictures[2];   // left, top, width and height of the menu and of the whole
uniform vec4 toPatterns[2]; // from a pixel of the screen to a place in the pattern: times, then plus
uniform float across;       // pixels of the picture of the menu in one pixel of the screen
uniform vec3 waves[3];      // the same waves as in look_place.vert
uniform vec2 reaches[3];
uniform vec4 gleam;      // across, down, where the light is now, and how much darker it is without it
uniform vec2 dither;     // the size of the surface in pixels, times what the dither goes on per pixel
uniform float side;

layout(location = 0) in vec3 corner;  // where on the screen, and where the menu or the corner is: 1 and how free it is to move
out vec2 inMenu;
out vec2 inWhole;
out float whole;
out float light;
out float inDither;
flat out float hasMenu;
#ifdef FRONT
uniform float lift;         // how much higher the light stands at the top of the screen; at the foot it stays where it is
out vec2 on;
#endif

const float LATER = 1.1;    // how much later the last rib is than the first
const float RISE = 420.0;   // how far the light comes up

vec2 read(vec2 place, vec4 picture) {
    vec2 moved = vec2(0.0);
    for (int i = 0; i < 3; i++) moved += reaches[i] * sin(dot(place, waves[i].xy) + waves[i].z);
    return moved * smoothstep(vec2(0.0), vec2(160.0, 100.0), min(place, picture.zw - place));
}

void main() {
    vec2 place = corner.xy;
    whole = smoothstep(0.0, 1.0, share * (1.0 + LATER) - LATER * place.x / 1920.0);
    vec2 inOne = vec2(place.x * across, place.y);
    inMenu = (place + read(inOne, pictures[0]) * max(corner.z - 1.0, 0.0) + vec2(0.0, -RISE * whole)) * toPatterns[0].xy + toPatterns[0].zw;
    inWhole = (place + read(place, pictures[1]) + vec2(0.0, -RISE * (1.0 - whole))) * toPatterns[1].xy + toPatterns[1].zw;
#ifdef FRONT
    inWhole.y += lift * (1.0 - place.y / 1080.0) * toPatterns[1].y;
    on = place;
#endif
    hasMenu = corner.z;
    light = 1.0 - gleam.w * (0.5 + 0.5 * sin(dot(place, gleam.xy) + gleam.z));
    vec2 at = (place - area.xy) / area.zw * 2.0 - 1.0;
    gl_Position = vec4(at.x * side, -at.y, 0.0, 1.0);
    // As dot(gl_FragCoord.xy, ...) in the fragment shader, but a straight line costs that nothing.
    inDither = dot(gl_Position.xy * 0.5 + 0.5, dither);
}
