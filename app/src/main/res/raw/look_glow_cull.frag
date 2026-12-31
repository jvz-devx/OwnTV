#version 300 es
// Glow level 1 tile list (48x27): one pixel per tile of 40x40, read by the tile vertex shaders.
// r = the finished colour can be seen, g = at the crisp edge, b = at the fading old edge, a = the side of the crisp edge.
precision highp float;
precision mediump sampler2D;

uniform sampler2D S;
uniform sampler2D C;
uniform vec4 eA[2];
uniform vec4 eL;

out vec4 o;

float ed(highp vec2 pt, highp vec4 a, highp vec2 l) {
    highp vec2 p = pt - a.xy;
    highp float sq = dot(p, p) * a.z + 2.0 * dot(p, l);
    return sq / (sqrt(max(1.0 + sq * a.z, 0.0)) + 1.0);
}

void main() {
    vec2 c = floor(gl_FragCoord.xy);
    vec2 x = (c + 0.5) * 40.0;
    vec4 m = vec4(0.0);
    vec3 n = vec3(0.0);
    for (int j = 0; j < 3; j++) {
        for (int i = 0; i < 3; i++) {
            vec2 p = (c + vec2(float(i), float(j)) * 0.5) * 40.0;
            p = vec2(p.x / 1920.0, 1.0 - p.y / 1080.0);
            m = max(m, textureLod(S, p, 0.0));
            n = max(n, textureLod(C, p, 0.0).rgb);
        }
    }
    float d = ed(x, eA[0], eL.xy);
    // The light itself reaches over nearly the whole screen, far too weak to see. C is a square root: a tenth of a step.
    float seen = step(0.02, max(n.r, max(n.g, n.b)));
    float lit = step(0.004, max(m.r, max(m.g, m.a)));
    float near = eA[0].w > 0.5 && abs(d) < 56.0 ? lit : 0.0;
    float old = eA[1].w > 0.5 && abs(ed(x, eA[1], eL.zw)) < 56.0 ? lit : 0.0;
    o = vec4(seen, near, old, step(0.0, d));
}
