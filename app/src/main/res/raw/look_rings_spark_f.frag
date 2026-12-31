#version 300 es
precision mediump float;
precision mediump sampler2D;
in highp vec2 uv;
uniform sampler2D G;
uniform highp vec4 at;
uniform vec4 ink;
uniform vec4 core;
out vec4 o;

void main() {
    highp vec2 p = uv * vec2(1920.0, 1080.0) - at.xy;
    highp float l = dot(p, at.zw);
    highp float c = dot(p, vec2(-at.w, at.z));
    l *= l > 0.0 ? 1.15 : 0.55;
    float r2 = (l * l + c * c) * 0.030;
    float f = max(0.0, 1.0 / (1.0 + r2) - 0.030);
    float g = texture(G, gl_FragCoord.xy * 0.001953125).r;
    f *= ink.a * (0.30 + 1.25 * g) * min(1.0, 0.25 + f * 3.0);
    float k = clamp((core.a - length(p)) * 0.55, 0.0, 1.0);
    o = vec4(mix(ink.rgb, core.rgb, k), 1.0) * max(f, k) * min(1.0, ink.a * 1.8);
}
