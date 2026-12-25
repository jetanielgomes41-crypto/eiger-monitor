#version 300 es
precision highp float;
// Turns what the capture adapter sends into full range RGB.
uniform sampler2D T, U;  // T: YUY2 packed in RGBA (half width), or the Y plane, or RGB. U: the UV plane of NV12.
uniform int fmt;         // 0 YUY2, 1 NV12, 2 RGB, 3 UYVY
uniform float full;      // 1 = the picture already uses the full range
uniform float W;
uniform int curve;       // log curve of the camera, see view.frag
in vec2 q; out vec4 o;
float dec(float x){
  if(curve==0) return x<.100686685 ? (x-.092864)/8.799461 : (pow(10.,(x-.384316)/.245281)-.064829)/5.555556;           // F-Log2, F-Log2 C
  if(curve==1) return x<.100537775 ? (x-.092864)/8.735631 : (pow(10.,(x-.790453)/.344676)-.009468)/.555556;              // F-Log
  if(curve==2) return x>=.167361 ? pow(10.,(x*1023.-420.)/261.5)*.19-.01 : (x*1023.-95.)*.01125/76.2102946929;          // S-Log3
  if(curve==3){ if(x<.097465473) return -.9*(pow(10.,(.12783901-x)/.36726845)-1.)/14.98325;
                if(x<=.15277891) return .9*(x-.12512219)/1.9754798;
                return .9*(pow(10.,(x-.12240537)/.36726845)-1.)/14.98325; }                                              // C-Log3
  if(curve==4) return x<.181 ? (x-.125)/5.6 : pow(10.,(x-.598206)/.241514)-.00873;                                      // V-Log
  if(curve==5){ float c=x*1023.; return c<452. ? pow(c/650.,3.)-.0075 : exp((c-619.)/150.); }                            // N-Log
  return pow(max(x,0.),2.4);                                                                                             // normal picture (Rec.709)
}
// brightness as the eye sees it on the screen, kept in the alpha for peaking
float seen(vec3 c){ float l=dot(c,vec3(.2126,.7152,.0722)); if(curve>5) return l; float a=max(dec(l),0.)*.82; return pow(clamp((a*(2.51*a+.03))/(a*(2.43*a+.59)+.14),0.,1.),.4545); }
void main(){
  vec3 y;
  if(fmt==2){ vec3 c=texture(T,q).rgb; c=full>.5?c:clamp((c-16./255.)*255./219.,0.,1.); o=vec4(c,seen(c)); return; }
  if(fmt==1){ y=vec3(texture(T,q).r,texture(U,q).rg); }
  else { ivec2 s=ivec2(q*vec2(textureSize(T,0))); vec4 t=texelFetch(T,s,0); bool odd=fract(q.x*W*.5)>=.5;
         y=fmt==0 ? vec3(odd?t.b:t.r,t.g,t.a) : vec3(odd?t.a:t.g,t.r,t.b); }
  float l; vec2 c=y.yz-128./255.;
  if(full>.5) l=y.x; else { l=(y.x-16./255.)*255./219.; c*=255./224.; }
  vec3 r=clamp(vec3(l+1.5748*c.y, l-.1873*c.x-.4681*c.y, l+1.8556*c.x),0.,1.); o=vec4(r,seen(r));
}
