#version 300 es
precision highp float;
// Turns what the capture adapter sends into full range RGB.
uniform sampler2D T, U;  // T: YUY2 packed in RGBA (half width), or the Y plane, or RGB. U: the UV plane of NV12.
uniform int fmt;         // 0 YUY2, 1 NV12, 2 RGB, 3 UYVY
uniform float full;      // 1 = the picture already uses the full range
uniform float W;
in vec2 q; out vec4 o;
void main(){
  vec3 y;
  if(fmt==2){ vec3 c=texture(T,q).rgb; o=vec4(full>.5?c:clamp((c-16./255.)*255./219.,0.,1.),1); return; }
  if(fmt==1){ y=vec3(texture(T,q).r,texture(U,q).rg); }
  else { ivec2 s=ivec2(q*vec2(textureSize(T,0))); vec4 t=texelFetch(T,s,0); bool odd=fract(q.x*W*.5)>=.5;
         y=fmt==0 ? vec3(odd?t.b:t.r,t.g,t.a) : vec3(odd?t.a:t.g,t.r,t.b); }
  float l; vec2 c=y.yz-128./255.;
  if(full>.5) l=y.x; else { l=(y.x-16./255.)*255./219.; c*=255./224.; }
  o=vec4(clamp(vec3(l+1.5748*c.y, l-.1873*c.x-.4681*c.y, l+1.8556*c.x),0.,1.),1);
}
