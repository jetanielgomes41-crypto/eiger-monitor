#version 300 es
precision highp float;
precision highp sampler3D;
// The picture and every tool. The same file runs on the phone and in the browser test page.
uniform sampler2D T;      // log picture, full range RGB
uniform sampler3D L;      // the .cube LUT
uniform vec2 px;          // size of one source pixel
uniform int curve;        // log curve of the camera, see decode()
uniform mat3 gam;         // camera gamut to Rec.709
uniform float lutN;       // 0 = no LUT, else its size
uniform float ma, mb, p, d;  // tool A, tool B, wipe amount, wipe direction
uniform float fc, pk;     // how much false color / peaking is showing by itself
uniform float clipC;      // code value where the camera clips
uniform vec2 zo;          // centre of what is shown larger
uniform float zm;         // how much larger, 1 = the whole picture
uniform float sh;         // how sharp an edge must be for peaking
uniform vec4 M;           // which part of the camera's picture is shown, and how it is turned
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
vec3 lin(vec3 c){ return max(gam*vec3(dec(c.r),dec(c.g),dec(c.b)),0.); }
vec3 tone(vec3 c){
  if(curve>5) return c;
  vec3 a=lin(c)*.82; vec3 t=clamp((a*(2.51*a+.03))/(a*(2.43*a+.59)+.14),0.,1.);
  return pow(t,vec3(.4545));
}
vec3 look(vec3 c){ return lutN>1. ? texture(L,clamp(c,0.,1.)*(lutN-1.)/lutN+.5/lutN).rgb : tone(c); }
// display brightness for peaking, from the brightness alone, which is several times less work than the full colour
float Y(vec2 u){ float l=dot(texture(T,u).rgb,vec3(.2126,.7152,.0722)); if(curve>5) return l; float a=max(dec(l),0.)*.82; return pow(clamp((a*(2.51*a+.03))/(a*(2.43*a+.59)+.14),0.,1.),.4545); }
vec3 fcol(vec3 c){
  float s=log2(max(dot(lin(c),vec3(.2126,.7152,.0722)),1e-5)/.18);
  vec3 k=vec3(58,30,96);
  if(s>-6.)k=vec3(28,62,170); if(s>-4.)k=vec3(30,130,190); if(s>-2.5)k=vec3(70); if(s>-.5)k=vec3(40,165,70);
  if(s>.5)k=vec3(238,140,160); if(s>1.5)k=vec3(175); if(s>3.)k=vec3(245,205,40);
  if(max(c.r,max(c.g,c.b))>=clipC)k=vec3(230,20,20);
  return k/255.*(.88+.24*dot(tone(c),vec3(.3333)));
}
// Sharp or only contrasty? The brightness step over one pixel is compared with the step over three. On a sharp edge they are alike, on a soft one the wide step is far larger, however strong the contrast is.
float peak(vec2 u){
  vec2 e=px*max(1.,.0008/px.x); vec2 a=vec2(0),b=vec2(0);
  for(int i=-1;i<2;i++){ float w=i==0?.5:.25, t=float(i);
    a+=w*vec2(Y(u+vec2(e.x,t*e.y))-Y(u+vec2(-e.x,t*e.y)), Y(u+vec2(t*e.x,e.y))-Y(u+vec2(t*e.x,-e.y))); }
  float n=length(a); if(n<.03) return 0.;      // most of a picture is flat
  for(int i=-1;i<2;i++){ float w=i==0?.5:.25, t=float(i);
    b+=w*vec2(Y(u+vec2(3.*e.x,t*e.y))-Y(u+vec2(-3.*e.x,t*e.y)), Y(u+vec2(t*e.x,3.*e.y))-Y(u+vec2(t*e.x,-3.*e.y))); }
  return smoothstep(.03,.066,n)*smoothstep(sh,sh+.12,n/max(length(b),n*.6+1e-4));
}
void main(){
  bool B=d>0. ? q.x<p : q.x>1.-p;
  float m=B?mb:ma; vec2 u=q;
  float g=m>3.5?max(2.5,zm):zm; if(g>1.){ vec2 z=clamp(zo,vec2(.5/g),vec2(1.-.5/g)); u=z+(q-.5)/g; }
  u=.5+vec2(dot(M.xy,u-.5),dot(M.zw,u-.5));
  vec3 c=texture(T,u).rgb, k=look(c);
  float f=abs(m-1.)<.5?1.:(abs(m-2.)<.5?fc:0.), e=abs(m-3.)<.5?1.:(abs(m-2.)<.5?pk:0.);
  if(f>0.)k=mix(k,fcol(c),f);
  if(e>0.)k=mix(k,vec3(1,0,0),peak(u)*e);
  if(m<.5)k*=1.-.78*smoothstep(.46,.6,q.y);
  o=vec4(k,1);
}
