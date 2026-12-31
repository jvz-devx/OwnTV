#version 300 es
precision mediump float;

in highp vec3 st;
in vec4 k;

uniform sampler2D S;
uniform vec3 hal;
uniform vec3 den;

out vec4 o;

float ign(highp vec2 p) {
    return fract(52.9829189 * fract(dot(p, vec2(0.06711056, 0.00583715))));
}

void main() {
    vec3 c = texture(S, st.xy).rgb;
    float far = clamp((k.w + 1.0) * mix(2.0, den.x, k.y), 0.0, 1.0);
    far *= far * (3.0 - 2.0 * far);
    float a = far * far * (2.88 - 1.92 * far) * k.x;
    float dp = st.z;
    // Fade the inner edge over 1 px since the look surface runs without MSAA.
    a *= min(1.0, dp + 0.15);
    float e = 1.0 / (1.0 + dp * 0.043);
    c += hal * (e * e * 0.32 * k.y);
    c += (ign(gl_FragCoord.xy) - 0.5) * 0.0055;
    o = vec4(max(c, 0.0), min(1.0, den.y + den.z * c.r)) * a;
}
