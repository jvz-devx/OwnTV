#version 300 es
// Dummy fragment shader for Flow transform feedback programs (GL_RASTERIZER_DISCARD is enabled).
precision lowp float;
out vec4 o;
void main() {
    o = vec4(0.0);
}
