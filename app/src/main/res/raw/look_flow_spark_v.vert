#version 300 es
// Flow spark ribbon: 8 instanced streaks running along a 40-point path into the current.
precision highp float;
precision highp int;

uniform vec4 Q[40];
uniform vec4 K;
uniform vec4 R;
uniform float px;
uniform vec3 PG;
uniform float side;
uniform highp sampler2D colors;

out mediump vec4 A;
out mediump vec2 D;

float h(float n) {
    return fract(sin(n * 12.9898 + 4.1) * 43758.547);
}

void main() {
    int i = gl_VertexID >> 1;
    float n = float(gl_InstanceID);
    float e = float(gl_VertexID & 1) * 2.0 - 1.0;
    float s = float(i) / 39.0;
    float r = h(n);
    float r2 = h(n + 31.0);
    vec4 q = Q[i];
    float z = K.x - s * K.y - r2 * 90.0 - abs(n - 3.5) * 12.0;
    float l = smoothstep(0.0, 40.0, z)
        * smoothstep(0.0, 0.11, s)
        * exp(-max(z, 0.0) / (K.z * (0.6 + 0.8 * r)))
        * (1.0 - smoothstep(0.58, 0.84, s))
        * K.w
        * (abs(n - 3.5) < 1.0 ? 0.95 : 0.34 + 0.42 * r);
    float o = (n - 3.5 + (r - 0.5) * 0.9) / 8.0;
    float w = s < 0.5 ? mix(R.x, R.y, smoothstep(0.0, 0.5, s)) : mix(R.y, R.z, (s - 0.5) * (s - 0.5) * 4.0);
    vec2 N = vec2(-q.w, q.z);
    float wd = max(0.8 * px, 0.8 + 0.6 * r);
    float al = clamp(l * 1.6, 0.0, 0.92);
    vec3 c = textureLod(colors, vec2(clamp(l, 0.0, 0.96) * al + 0.002, 0.02 + 0.46 * r2 + R.w), 0.0).rgb;
    float alEff = al;
    if (al > 0.0) {
        vec3 need = max(vec3(0.0), 1.0 - c / max(PG, vec3(1e-4)));
        alEff = clamp(max(al, max(need.r, max(need.g, need.b))), 0.0, 1.0);
    }
    A = vec4(max(c - PG * (1.0 - alEff), vec3(0.0)), alEff);
    D = vec2(e, 0.0);
    vec2 p = q.xy + N * (o * w + (al < 0.004 ? 0.0 : e * wd * 2.1));
    gl_Position = vec4((p.x / 960.0 - 1.0) * side, 1.0 - p.y / 540.0, 0.0, 1.0);
}
