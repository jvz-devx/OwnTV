#version 300 es
precision mediump float;

in highp vec2 uv;

uniform mediump sampler2D T;

out vec4 o;

// One step of the screen of noise per channel, so slow dark light shows no steps and no patches of colour.
vec3 steps(vec3 c) {
    float n = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715))));
    return c + (fract(n * vec3(1.0, 5.3, 9.7)) - 0.5) * min(c + 0.0039, 0.0078);
}

void main() {
    o = vec4(steps(texture(T, uv).rgb), 0.0);
}
