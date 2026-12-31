#version 300 es
precision mediump float;

in highp vec3 st;
in vec4 k;

uniform sampler2D S;

out vec4 o;

void main() {
    o = vec4(texture(S, st.xy).rgb * 0.05 * k.x * smoothstep(-1.0, 0.2, k.w), 0.0);
}
