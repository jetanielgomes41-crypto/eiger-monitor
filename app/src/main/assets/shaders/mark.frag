#version 300 es
precision highp float;
// Peaking, second step: what is marked. An edge counts when it stands clear of the noise of this very picture, when the step over
// one pixel and the step over three agree (noise does not), and when it is nearly as sharp as the sharpest things in the picture.
uniform sampler2D E, T; uniform vec2 px;
uniform vec4 n0, n1;     // the noise for eight steps of brightness, see Peaks
uniform float th, k;     // how sharp, and how far above the noise
in vec2 q; out vec4 o;
vec3 g(float x,float y){ vec4 v=(texture(E,q+vec2(x,y)*px)*255.-127.)/127.; v=v*abs(v); return vec3(dot(v.xy,v.xy),dot(v.zw,v.zw),dot(v.xy,v.zw)); }
void main(){
  vec3 c=g(0.,0.), s=g(1.,0.)+g(-1.,0.)+g(0.,1.)+g(0.,-1.), d=g(1.,1.)+g(-1.,1.)+g(1.,-1.)+g(-1.,-1.);
  vec3 f=g(2.,0.)+g(-2.,0.)+g(0.,2.)+g(0.,-2.)+g(2.,2.)+g(-2.,2.)+g(2.,-2.)+g(-2.,-2.);
  vec3 L=(c+s+d+f)/17., N=(4.*c+2.*s+d)/16.;
  float A=texture(T,q).a, i=clamp(A*8.-.5,0.,7.);
  float noise=dot(n0,max(vec4(0),1.-abs(i-vec4(0,1,2,3))))+dot(n1,max(vec4(0),1.-abs(i-vec4(4,5,6,7))));
  float n=sqrt(L.x), u=n/max(.02,k*noise), rho=L.z/sqrt(L.x*L.y+1e-9), need=.62-.4*smoothstep(1.3,2.4,u);
  float m=sqrt(N.x), r=m/max(sqrt(N.y),m*.8+.0001), ok=smoothstep(1.,1.4,u)*smoothstep(need,need+.15,rho);
  vec2 b=min(q,1.-q)/px; if(min(b.x,b.y)<4.)ok=0.;
  o=vec4(ok*smoothstep(th,th+.07,r)*smoothstep(.7,1.,sqrt(c.x)/max(n,.00001)), min(1.,n*8.), ok>.5?min(1.,r*.8):0., A);
}
