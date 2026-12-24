#version 300 es
precision highp float;
// The practice picture: a rendered scene at five focus distances, with a real exposure change in F-Log2.
uniform sampler2D A, B; uniform float m, g;
in vec2 q; out vec4 o;
void main(){
  vec3 l=mix(texture(A,q).rgb,texture(B,q).rgb,m);
  vec3 x=clamp((pow(vec3(10.),(l-.384316)/.245281)-.064829)/5.555556,0.,60.)*g;
  x=min(x,vec3(4.07));
  o=vec4(mix(8.799461*x+.092864,.245281*log(5.555556*x+.064829)/2.302585+.384316,step(.000889,x)),1);
}
