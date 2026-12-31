#version 300 es
precision mediump float;

in highp vec2 uv;

uniform sampler2D S;
uniform highp vec2 px;

out vec4 o;

void main() {
    highp vec2 g = vec2(uv.x, 1.0 - uv.y);
    vec3 c = texture(S, g).rgb * 0.5 + (
        texture(S, g + px).rgb +
        texture(S, g - px).rgb +
        texture(S, g + vec2(px.x, -px.y)).rgb +
        texture(S, g - vec2(px.x, -px.y)).rgb
    ) * 0.125;
    o = vec4(c, 1.0);
}
