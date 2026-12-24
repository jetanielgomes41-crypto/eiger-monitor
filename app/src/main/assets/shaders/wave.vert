#version 300 es
precision highp float;
uniform sampler2D T; uniform vec2 lim; uniform float ps; uniform vec4 M;
out float keep;
void main(){
  int W=320,H=136; int x=gl_VertexID%W, j=gl_VertexID/W;
  vec2 u=(vec2(x,j)+.5)/vec2(W,H);
  float l=dot(textureLod(T,.5+vec2(dot(M.xy,u-.5),dot(M.zw,u-.5)),0.).rgb,vec3(.2126,.7152,.0722));
  keep=(u.x>=lim.x&&u.x<=lim.y)?1.:0.;
  gl_Position=vec4(u.x*2.-1.,-1.+l*2.,0,1); gl_PointSize=ps;
}
