#version 300 es
precision highp float;

uniform float pa[56];
uniform vec3 c;
uniform vec2 colX;
uniform float flipX;

out mediump vec4 v;

void main() {
    int i = gl_VertexID;
    int r = gl_InstanceID;
    int x = i >> 1;
    int y = r + (i & 1);
    float px = mix(colX.x, colX.y, float(x) / 3.0);
    v = vec4(c, 1.0) * pa[y * 4 + x];
    gl_Position = vec4((px / 960.0 - 1.0) * flipX, 1.0 - float(y) / 6.5, 0.0, 1.0);
}
