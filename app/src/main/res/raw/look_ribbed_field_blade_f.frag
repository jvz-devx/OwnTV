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
    float zd = smin(a, b, 90.0);
    float h = a < b ? d0.w : d1.w;
    float R = a < b ? d0.z : d1.z;
    float op = smoothstep(40.0, 215.0, R);
    float p0 = mix(0.46, 0.6, op);
    float p = zd > 0.0 ? outp(zd, h) * p0 / 0.6 : p0 + (1.0 - p0) * (1.0 - exp(zd / min(h * 1.2, 6.0 + 0.30 * max(R, 0.0))));

    vec2 el = (q - left_.xy) / vec2(300.0, 250.0);
    p = max(p, left_.z * exp(-dot(el, el)));
    p += s * 0.34 * p * (1.0 - p) * (1.0 - smoothstep(0.45, 0.6, p));

    // Falling blade around fa.xy; fc.xy dims the inner/left end first so the sweep finishes in the bottom-right corner.
    vec2 e = q - fa.xy;
    float L = length(e);
    float t = min(L / 1950.0, 1.1);
    float u = 1.0 - t;
    float f = fb.x * u * u * u + 3.0 * fb.y * u * u * t + 3.0 * fb.z * u * t * t + fb.w * t * t * t;
    float th = atan(e.x, -e.y);
    if (th < -2.2) th += 6.2831853;
    float zb = (th - f) * L;
    float hh = 34.0 + L * 0.085;
    float r = zb > 0.0 ? outp(zb, hh) : 0.6 + 0.4 * (1.0 - exp(zb / (hh * 0.9)));
    float amp = fa.w * (zb < 0.0 ? exp(zb / (26.0 + L * 0.07)) : 1.0) *
        smoothstep(fc.x, fc.y, L) * (1.0 - smoothstep(fa.z * 0.55, fa.z, L)) * smoothstep(-26.0, 12.0, zd);
    r += s * 0.45 * r * (1.0 - r) * (1.0 - smoothstep(0.45, 0.6, r));

    o = vec4(clamp(p, 0.0, 1.0), clamp(r, 0.0, 1.0), clamp(amp, 0.0, 1.0), 1.0);
}
