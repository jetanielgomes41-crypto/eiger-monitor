#version 300 es
precision highp float;
// 160 x 90 small picture used to notice focus and exposure changes: brightness, fine detail, brightest channel.
uniform sampler2D T; uniform vec2 px;
in vec2 q; out vec4 o;
float y(vec2 u){ return dot(texture(T,u).rgb,vec3(.2126,.7152,.0722)); }
void main(){
  float s=0.,g=0.,mx=0.; vec2 c=1./vec2(160.,90.);
  for(int i=0;i<5;i++)for(int j=0;j<5;j++){
    vec2 u=q+(vec2(i,j)-2.)*c*.2; vec3 k=texture(T,u).rgb; float a=dot(k,vec3(.2126,.7152,.0722));
    s+=a; mx=max(mx,max(k.r,max(k.g,k.b)));
    g+=abs(4.*a-y(u+vec2(px.x*1.5,0))-y(u-vec2(px.x*1.5,0))-y(u+vec2(0,px.y*1.5))-y(u-vec2(0,px.y*1.5)));
  }
  o=vec4(s/25.,min(1.,g/25.*6.),mx,1);
}
