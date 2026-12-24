#version 300 es
in vec2 v; out vec2 q;
void main(){ q=v*.5+.5; gl_Position=vec4(v,0,1); }
