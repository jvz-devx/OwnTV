#version 300 es
precision highp float;

in vec2 uv;
out vec4 o;

uniform mediump sampler2D noise;
uniform vec4 d0;
uniform vec4 d1;
uniform vec4 left_;
uniform vec4 fa;
uniform vec4 fb;
uniform vec4 fc;
uniform vec4 ds;
uniform float time;

float outp(float z, float h) {
    return 0.6 * exp(-pow(max(z, 0.0) / h, 0.82));
}

float smin(float a, float b, float k) {
    float h = max(k - abs(a - b), 0.0) / k;
    return min(a, b) - h * h * k * 0.25;
}

void main() {
    vec2 X = uv * vec2(2160.0, 1280.0) - vec2(120.0, 100.0);
    vec2 n = X / 1080.0;
    vec2 w = texture(noise, n * 0.375 + vec2(0.31 + time * 0.011, 0.77 - time * 0.009)).rg * 2.0 - 1.0;
    float s = texture(noise, n * vec2(0.65, 0.55) + w * 0.16 + vec2(time * 0.0075, -time * 0.0175)).r * 2.0 - 1.0;
    vec2 q = X + w * 46.0;

    float a = length((q - d0.xy) * vec2(1.0, ds.x)) - d0.z;
    float b = length((q - d1.xy) * vec2(1.0, ds.y)) - d1.z;
    float z = smin(a, b, 90.0);
    float h = a < b ? d0.w : d1.w;
    float R = a < b ? d0.z : d1.z;
    float op = smoothstep(40.0, 215.0, R);
    float p0 = mix(0.46, 0.6, op);
    float p = z > 0.0 ? outp(z, h) * p0 / 0.6 : p0 + (1.0 - p0) * (1.0 - exp(z / min(h * 1.2, 6.0 + 0.30 * max(R, 0.0))));

    vec2 el = (q - left_.xy) / vec2(300.0, 250.0);
    p = max(p, left_.z * exp(-dot(el, el)));
    p += s * 0.34 * p * (1.0 - p) * (1.0 - smoothstep(0.45, 0.6, p));

    vec2 e = q - fa.xy;
    float half_ = fa.z * (1.0 - fb.z * e.y * e.y / 1166400.0) + fb.w * e.y / 1080.0;
    float zc = abs(e.x + fc.w * e.y) - half_;
    float cop = smoothstep(40.0, 300.0, fa.z);
    float cp0 = mix(0.47, 0.6, cop);
    float r = zc > 0.0 ? outp(zc, fb.x) * cp0 / 0.6 : cp0 + (1.0 - cp0) * (1.0 - exp(zc / min(fb.y, 6.0 + 0.34 * max(fa.z, 0.0))));
    float ey = e.y / fc.x;
    float amp = fc.y * exp(-ey * ey) * (zc < 0.0 ? exp(zc / 58.0) : 1.0) * (1.0 - fc.z * smoothstep(0.10, 0.42, p));
    r += s * 0.45 * r * (1.0 - r) * (1.0 - smoothstep(0.45, 0.6, r));

    o = vec4(clamp(p, 0.0, 1.0), clamp(r, 0.0, 1.0), clamp(amp, 0.0, 1.0), 1.0);
}
