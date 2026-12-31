#version 300 es
// One picture on its way to another. A corner of the net has a place in each of them; it lies where the shares say, and
// the pattern of each picture is read at its own place there. See LookNet.kt.
precision highp float;

uniform vec4 area;          // left, top, width and height of the surface, in pixels of the screen
uniform vec4 shares;        // how much there is of each of the four pictures; together 1
uniform vec4 pictures[4];   // left, top, width and height of each
uniform vec4 toPatterns[4]; // from a pixel of the screen to a place in its pattern: times, then plus
uniform vec3 waves[3];      // the same waves as in look_place.vert
uniform vec2 reaches[3];
uniform vec2 edge;          // from where to where across a piece comes up that is on the screen in neither picture
uniform float skip;
uniform vec4 gleam;      // across, down, where the light is now, and how much darker it is without it
uniform vec2 dither;     // the size of the surface in pixels, times what the dither goes on per pixel
uniform float side;

// Where on the screen, whether it is on the screen in that picture at all, and how free it is to move.
layout(location = 0) in vec4 corner0;
layout(location = 1) in vec4 corner1;
layout(location = 2) in vec4 corner2;
layout(location = 3) in vec4 corner3;
out vec2 inPattern0;
out vec2 inPattern1;
out vec2 inPattern2;
out vec2 inPattern3;
out vec2 inNoise;
out float shown;
out float light;
out float inDither;
#ifdef FRONT
out vec2 on;
#endif

vec2 read(vec4 corner, vec4 picture, vec4 toPattern) {
    vec2 place = corner.xy - picture.xy;
    vec2 moved = vec2(0.0);
    for (int i = 0; i < 3; i++) moved += reaches[i] * sin(dot(place, waves[i].xy) + waves[i].z);
    moved *= corner.w * smoothstep(vec2(0.0), vec2(160.0, 100.0), min(place, picture.zw - place));
    return (corner.xy + moved) * toPattern.xy + toPattern.zw;
}

void main() {
    vec2 place = mat4x2(corner0.xy, corner1.xy, corner2.xy, corner3.xy) * shares;
    inPattern0 = read(corner0, pictures[0], toPatterns[0]);
    inPattern1 = read(corner1, pictures[1], toPatterns[1]);
    // Only when somebody turned back halfway.
    inPattern2 = shares.z > 0.0 ? read(corner2, pictures[2], toPatterns[2]) : vec2(0.0);
    inPattern3 = shares.w > 0.0 ? read(corner3, pictures[3], toPatterns[3]) : vec2(0.0);
    // The grain stands still on the screen, whatever moves under it.
    inNoise = (place - skip) / 256.0;
    // At rest everything on the screen shows. Halfway only what hangs in from the side does: no cloth across the page.
    float halfway = 1.0 - pow(dot(shares, shares), 5.0);
    shown = mix(dot(shares, vec4(corner0.z, corner1.z, corner2.z, corner3.z)), smoothstep(edge.x, edge.y, place.x), halfway);
    light = 1.0 - gleam.w * (0.5 + 0.5 * sin(dot(place, gleam.xy) + gleam.z));
#ifdef FRONT
    on = place;
#endif
    vec2 at = (place - area.xy) / area.zw * 2.0 - 1.0;
    gl_Position = vec4(at.x * side, -at.y, 0.0, 1.0);
    // As dot(gl_FragCoord.xy, ...) in the fragment shader, but a straight line costs that nothing.
    inDither = dot(gl_Position.xy * 0.5 + 0.5, dither);
}
