#version 300 es
precision mediump float;

in highp vec2 uv;

uniform sampler2D S;
uniform sampler2D G;
uniform highp vec2 px;
uniform float k;

out vec4 o;

void main() {
    highp vec2 g = vec2(uv.x, 1.0 - uv.y);
    vec3 c = (
        texture(S, g + px).rgb +
        texture(S, g - px).rgb +
        texture(S, g + vec2(px.x, -px.y)).rgb +
        texture(S, g - vec2(px.x, -px.y)).rgb
    ) * 0.1667 + (
        texture(S, g + vec2(px.x * 2.0, 0.0)).rgb +
        texture(S, g - vec2(px.x * 2.0, 0.0)).rgb +
        texture(S, g + vec2(0.0, px.y * 2.0)).rgb +
        texture(S, g - vec2(0.0, px.y * 2.0)).rgb
    ) * 0.0833;
    c += texture(G, g).rgb;
    if (k > 0.0) {
        c *= k;
        c /= 1.0 + c * 0.55;
    }
    o = vec4(c, 1.0);
}
