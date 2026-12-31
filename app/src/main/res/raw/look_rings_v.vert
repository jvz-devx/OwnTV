#version 300 es
precision highp float;
layout(location=0) in vec3 at;
uniform vec4 b0[5], b1[5], b2[5];
uniform vec4 stand;
uniform vec4 pose;
uniform vec4 reach;
uniform vec4 lamp;
uniform vec4 hot;
uniform vec4 calm;
uniform vec4 calmBy;
uniform vec4 glint;
uniform vec4 foot;
uniform vec4 view;
uniform vec4 turn;
out highp vec2 uv;
out mediump float turnU;
out mediump vec4 m;
out mediump vec4 n;
out mediump vec4 k;
out mediump vec2 fast;

float fall(float s) {
    s = clamp(s, 0.0, 1.0);
    return 1.0 - s * s * (3.0 - 2.0 * s);
}

void main() {
    int i = clamp(int(at.x + 0.5), 0, 4);
    vec4 a = b0[i];
    vec4 b = b1[i];
    vec4 c = b2[i];
    float r = a.x + a.y * at.y;
    float th = pose.w + reach.w * at.z;
    float R = stand.z;
    float along = (th - pose.z) * R;
    float late = along + foot.w * (at.x + at.y - 1.0);
    float rr = r + b.w * cos(th - c.w);
    vec2 e = vec2(cos(th), sin(th) * stand.w) * rr - vec2(cos(pose.z), sin(pose.z) * stand.w) * R;
    vec2 p = stand.xy + vec2(e.x * pose.x - e.y * pose.y, e.x * pose.y + e.y * pose.x);
    gl_Position = vec4((p.x / 960.0 - 1.0) * view.x, (1.0 - p.y / 540.0) * view.y, 0.0, 1.0);
    float u = 1.0 - at.z;
    uv = vec2((a.z + a.y * at.y * 1.18) / 1024.0, th * 0.63661977 + a.w);
    turnU = (turn.x - u - at.x * 0.07) * turn.y + turn.z;
    vec2 q = max(max(calm.xy - p, p - calm.xy - calm.zw), 0.0);
    float still = 1.0 - calmBy.x * (1.0 - smoothstep(0.0, calmBy.y, length(q)));
    q = max(max(vec2(1672.0, 26.0) - p, p - vec2(1900.0, 126.0)), 0.0);
    still *= 1.0 - view.w * (1.0 - smoothstep(0.0, 64.0, length(q)));
    q = max(max(vec2(600.0, 976.0) - p, p - vec2(foot.x, 1080.0)), 0.0);
    still *= 1.0 - foot.y * (1.0 - smoothstep(0.0, calmBy.y, length(q)));
    still *= 1.0 - foot.z * (1.0 - smoothstep(calmBy.w, calmBy.w + calmBy.y, p.x));
    still *= 1.0 - turn.w * (1.0 - smoothstep(0.0, 0.22, u));
    float lag = 1.0 + 0.16 * (fract(at.x * 0.4 + 0.2) * 2.0 - 1.0) + 0.05 * at.y;
    float s = (late < 0.0 ? -late * reach.x : late * reach.y) * lag;
    float env = mix(reach.z, 1.0, fall(s));
    float h = fall(late < 0.0 ? -late * hot.y : late * hot.z) * step(0.001, hot.x);
    float out1 = 1.0 - env;
    float trim = out1 * out1 * 0.14 * a.y;
    m = vec4(b.x * still, (a.y * at.y - trim) * b.y, (a.y * (1.0 - at.y) - trim) * b.z, mix(c.x, c.y, at.y));
    float px = length(vec2(cos(th), sin(th) / stand.w)) * calmBy.z;
    float W = lamp.w * (0.35 + 0.65 * h);
    float V = max(W, 0.8 * px);
    float half_ = (late - lamp.x) * 0.5 / R;
    n = vec4(
        2.0 * R * sin(half_) * lamp.y,
        (r - lamp.z) / V,
        h * hot.x * still * still * mix(1.0, W / V, 0.5),
        hot.w * sqrt(max(env, 0.0)) * still * still
    );
    k = vec4(
        (r - glint.x) * 0.55 / max(1.0, px * 0.8),
        (along - glint.y) * glint.z,
        glint.w * still * still,
        env
    );
    fast = vec2(c.z, cos(half_));
}
