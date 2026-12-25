#version 300 es
precision highp float;
// Peaking, first step: how much the brightness changes at every point, over one pixel and over three, each across and down.
uniform sampler2D T; uniform vec2 px;
in vec2 q; out vec4 o;
float A(float x,float y){ return texture(T,q+vec2(x,y)*px).a; }      // the display brightness, see in.frag
vec4 pack(vec4 g){ return (sign(g)*sqrt(min(abs(g),1.))*127.+127.)/255.; }
void main(){
  float a=A(1.,-1.),b=A(1.,1.),c=A(-1.,-1.),d=A(-1.,1.);
  float nx=.25*(a+b-c-d)+.5*(A(1.,0.)-A(-1.,0.)), ny=.25*(d+b-c-a)+.5*(A(0.,1.)-A(0.,-1.));
  float wx=.25*(A(3.,-1.)+A(3.,1.)-A(-3.,-1.)-A(-3.,1.))+.5*(A(3.,0.)-A(-3.,0.));
  float wy=.25*(A(-1.,3.)+A(1.,3.)-A(-1.,-3.)-A(1.,-3.))+.5*(A(0.,3.)-A(0.,-3.));
  o=pack(vec4(nx,ny,wx,wy));
}
