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
    float n = ign(gl_FragCoord.xy) - 0.5;
    float peak = max(b.r, max(b.g, b.b));
    b += (n * 0.0042 + 0.0021) * min(1.0, peak * 160.0);
    o = vec4(max(b, 0.0), 0.0);
}
