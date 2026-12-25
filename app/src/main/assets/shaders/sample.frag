#version 300 es
precision highp float;
// The practice picture: a rendered scene at five focus distances, with a real exposure change in F-Log2.
uniform sampler2D A, B; uniform float m, g, r;   // r: the camera is on its side, for testing
in vec2 q; out vec4 o;
void main(){
  vec2 v=q; if(r!=0.){ vec2 k=(q-.5)*vec2(16,9); k=r*vec2(k.y,-k.x)/vec2(16,9)+.5; k=abs(k); v=mix(k,2.-k,step(1.,k)); }
  vec3 l=mix(texture(A,v).rgb,texture(B,v).rgb,m);
  vec3 x=clamp((pow(vec3(10.),(l-.384316)/.245281)-.064829)/5.555556,0.,60.)*g;
  x=min(x,vec3(4.07));
  float b=dot(x,vec3(.2126,.7152,.0722))*.82; b=pow(clamp((b*(2.51*b+.03))/(b*(2.43*b+.59)+.14),0.,1.),.4545);      // brightness on the screen, for peaking
  o=vec4(mix(8.799461*x+.092864,.245281*log(5.555556*x+.064829)/2.302585+.384316,step(.000889,x)),b);
}
