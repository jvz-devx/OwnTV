#version 300 es
// Where every cell of the moving pattern is, and where in the pattern it reads. See LookScene.kt and LookRenderer.kt.
precision highp float;

uniform vec4 area;       // left, top, width and height of the surface, in pixels of the picture
uniform vec2 picture;    // width and height of the whole picture
uniform vec4 toPattern;  // from a pixel of the picture to a place in the pattern: times, then plus
uniform vec3 waves[3];   // across, down, and where the wave is now
uniform vec2 reaches[3]; // how far it pushes, in pixels
uniform vec2 origin;    // where the picture is on the screen: the grain belongs to the screen
uniform float skip;      // half a pixel where grain is drawn at half size, so it is the same grain
uniform vec4 gleam;      // across, down, where the light is now, and how much darker it is without it
uniform vec2 dither;     // the size of the surface in pixels, times what the dither goes on per pixel
uniform float side;      // -1 in a right-to-left language

layout(location = 0) in vec3 corner;  // where, in pixels of the picture, and how free it is to move
out vec2 inPattern;
out vec2 inNoise;
out float light;
out float inDither;

void main() {
    vec2 place = corner.xy;
    vec2 moved = vec2(0.0);
    for (int i = 0; i < 3; i++) moved += reaches[i] * sin(dot(place, waves[i].xy) + waves[i].z);
    // At the edge of the picture nothing is pushed over it: there is no pattern behind it.
    moved *= corner.z * smoothstep(vec2(0.0), vec2(160.0, 100.0), min(place, picture - place));
    inPattern = (place + moved - skip) * toPattern.xy + toPattern.zw;
    inNoise = (place + origin - skip) / 256.0;
    light = 1.0 - gleam.w * (0.5 + 0.5 * sin(dot(place + origin, gleam.xy) + gleam.z));
    vec2 at = (place - area.xy) / area.zw * 2.0 - 1.0;
    gl_Position = vec4(at.x * side, -at.y, 0.0, 1.0);
    // As dot(gl_FragCoord.xy, ...) in the fragment shader, but a straight line costs that nothing.
    inDither = dot(gl_Position.xy * 0.5 + 0.5, dither);
}
