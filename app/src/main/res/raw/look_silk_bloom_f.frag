#version 300 es
precision mediump float;

in highp vec2 uv;

uniform sampler2D S;
uniform sampler2D G;
uniform highp vec2 go;

out vec4 o;

void main() {
    vec3 b = texture(S, vec2(uv.x, 1.0 - uv.y)).rgb;
    float n = texture(G, uv * vec2(7.5, 4.21875) + go).r - 0.5;
    b += b * n * 0.34;
    float peak = max(b.r, max(b.g, b.b));
    b += (n * 0.0075 + 0.0021) * min(1.0, peak * 160.0);
    o = vec4(max(b, 0.0), 0.0);
}
