#version 300 es
precision mediump float;

in vec3 c;
in highp float e;
in float r;
in float hf;

out vec4 o;

float ign(highp vec2 p) {
    return fract(52.9829189 * fract(dot(p, vec2(0.06711056, 0.00583715))));
}

void main() {
    float d = abs(e);
    float k = clamp(r + 0.5 - d, 0.0, 1.0);
    float g = (exp(-d * 0.42) * 0.26 + exp(-d * 0.13) * 0.10) * hf;
    g *= clamp((17.0 - d) * 0.12, 0.0, 1.0);
    vec3 x = c * (k + g * (1.0 - k));
    x += (ign(gl_FragCoord.xy) - 0.5) * 0.004 * min(1.0, g * 40.0);
    x = max(x, 0.0);
    vec3 y = mix(x, 0.62 + 0.38 * (1.0 - exp(-(x - 0.62) / 0.38)), step(0.62, x));
    float a = min(1.0, max(y.r, max(y.g, y.b))) * k;
    o = vec4(y, a);
}
