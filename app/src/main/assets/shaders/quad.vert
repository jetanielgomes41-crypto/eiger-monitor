#version 300 es
in vec2 v; out vec2 q;
void main(){ q=vec2(v.x*.5+.5,.5-v.y*.5); gl_Position=vec4(v,0,1); }
