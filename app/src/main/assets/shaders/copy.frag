#version 300 es
precision highp float;
// What the phone records: the picture as the camera sent it, without the look, only turned upright.
uniform sampler2D T; uniform vec4 M;
in vec2 q; out vec4 o;
void main(){ vec2 u=q-.5; o=vec4(texture(T,.5+vec2(dot(M.xy,u),dot(M.zw,u))).rgb,1); }
