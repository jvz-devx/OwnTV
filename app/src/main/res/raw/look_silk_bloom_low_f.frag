#version 300 es
precision mediump float;

in highp vec2 uv;

uniform sampler2D S;

out vec4 o;

float ign(highp vec2 p) {
    return fract(52.9829189 * fract(dot(p, vec2(0.06711056, 0.00583715))));
}

void main() {
    vec3 b = texture(S, vec2(uv.x, 1.0 - uv.y)).rgb;
    // One step of the screen of noise around the colour itself: a little extra on top showed as a step of its own.
    b += (ign(gl_FragCoord.xy) - 0.5) * 0.0039;
    o = vec4(max(b, 0.0), 0.0);
}
