"""Makes test sequences for AutoSense from the rendered practice pictures: focus pulls, exposure changes, and the things that must NOT trigger it."""
import cv2, numpy as np, sys, os
S='app/src/main/assets/sample/'; out=sys.argv[1]; os.makedirs(out,exist_ok=True); rng=np.random.default_rng(int(os.environ.get('SEED','3')))
F=[cv2.imread(S+'f%d.jpg'%i)[...,::-1].astype('f4')/255 for i in range(5)]; HZ=30
lin=lambda l:np.clip((10**((l-.384316)/.245281)-.064829)/5.555556,0,60)
log=lambda a:.245281*np.log10(5.555556*np.minimum(a,4.07)+.064829)+.384316
def frame(f,ev=0,T=None,extra=None,noise=.006):
    f=min(3.999,max(0,f));i=int(f);x=F[i]*(1-(f-i))+F[i+1]*(f-i)
    if ev: x=log(lin(x)*2**ev)
    else: x=np.minimum(x,log(np.float32(4.07)))
    if T is not None: x=cv2.warpAffine(x,np.float32([[1,0,T[0]],[0,1,T[1]]]),(1280,720),borderMode=cv2.BORDER_REFLECT)
    if extra is not None: x=extra(x.copy())
    return np.clip(x+rng.normal(0,noise,(720,1280,1)).astype('f4'),0,1)
def stat(x):
    x=np.round(x*255)/255; y=x@np.float32([.2126,.7152,.0722]); s=1.5
    k=lambda dx,dy:cv2.warpAffine(y,np.float32([[1,0,dx],[0,1,dy]]),(1280,720),flags=cv2.INTER_LINEAR,borderMode=cv2.BORDER_REPLICATE)
    lap=np.abs(4*y-k(s,0)-k(-s,0)-k(0,s)-k(0,-s)); yy,xx=np.mgrid[0:90,0:160]; a=g=0; m=np.zeros((90,160),'f4'); mx=x.max(2)
    for i in range(5):
        for j in range(5):
            u=np.clip(((xx+.5+(i-2)*.2)*8).astype(int),0,1279); v=np.clip(((yy+.5+(j-2)*.2)*8).astype(int),0,719); a=a+y[v,u]; g=g+lap[v,u]; m=np.maximum(m,mx[v,u])
    return (np.stack([a/25,np.minimum(1,g/25*6),m,np.ones_like(m)],2)*255+.5).astype('u1')
def person(t):
    def e(x):
        cx=int(-250+t*620); cv2.ellipse(x,(cx,430),(130,420),0,0,360,(.33,.28,.26),-1); cv2.circle(x,(cx,60),90,(.5,.42,.38),-1); return x
    return e
def smooth(a,b,t,t0,t1): u=np.clip((t-t0)/(t1-t0),0,1); return a+(b-a)*(u*u*(3-2*u))
N=90; T=np.arange(N)/HZ
seqs={}
for n,(a,b,d) in {'focus_cup_to_back':(1,4,1.2),'focus_back_to_cup':(3.4,1,.8),'focus_slow':(1,2.4,2.2),'focus_small':(1,1.6,.5),'focus_near':(1.9,.1,.9)}.items(): seqs['F_'+n]=(lambda a,b,d:(stat(frame(smooth(a,b,t,.6,.6+d))) for t in T))(a,b,d)
for n,(a,b,d) in {'stop_up':(0,1,.6),'third_click':(0,.34,.1),'two_down':(0,-2,1.2),'click_down':(.5,.16,.1)}.items(): seqs['E_'+n]=(lambda a,b,d:(stat(frame(1,smooth(a,b,t,.6,.6+d))) for t in T))(a,b,d)
seqs['E_slow_nd']=(stat(frame(1,smooth(0,-1.4,t,.3,3))) for t in T)
seqs['N_static']=(stat(frame(1)) for t in T)
seqs['N_static_noisy']=(stat(frame(1,noise=.02)) for t in T)
seqs['N_soft_static']=(stat(frame(3.2,noise=.012)) for t in T)
w=np.cumsum(rng.normal(0,.8,(N,2)),0); seqs['N_handheld']=(stat(frame(1,T=w[i]*1.5)) for i in range(N))
seqs['N_breathing']=(stat(frame(1,T=(3*np.sin(t*2),5*np.sin(t*1.3)))) for t in T)
seqs['N_pan']=(stat(frame(1,T=(smooth(0,500,t,.5,2.4),0))) for t in T)
seqs['N_tilt_slow']=(stat(frame(1,T=(0,smooth(0,90,t,.4,2.8)))) for t in T)
seqs['N_person']=(stat(frame(1,extra=person(t))) for t in T)
seqs['N_person_soft']=(stat(frame(3,extra=person(t))) for t in T)
seqs['N_cloud']=(stat(frame(1,-.25*np.clip((t-.5)/2.5,0,1))) for t in T)
def lamp(t):
    def e(x):
        m=np.zeros((720,1280,1),'f4'); cv2.circle(m,(900,350),420,1,-1); m=cv2.GaussianBlur(m,(0,0),90)[...,None]; return log(lin(x)*(1+m*(1.2 if t>1 else 0)))
    return e
seqs['N_lamp_on']=(stat(frame(1,extra=lamp(t))) for t in T)
# lens zoom, and the compressed picture of a camera used as a webcam
def zoomto(z,f=1): x=F[f]; m=cv2.getRotationMatrix2D((640,360),0,z); y=cv2.warpAffine(x,m,(1280,720)); return np.clip(y+rng.normal(0,.006,(720,1280,1)).astype('f4'),0,1)
for n,(a,b,d) in {'in':(1,1.8,1.2),'out':(1.9,1.05,.8),'slow':(1,1.5,2.2)}.items(): seqs['Z_'+n]=(lambda a,b,d:(stat(zoomto(smooth(a,b,t,.6,.6+d))) for t in T))(a,b,d)
def jpg(x,q=80): return cv2.imdecode(cv2.imencode('.jpg',(x[...,::-1]*255+.5).astype('u1'),[1,q])[1],1)[...,::-1].astype('f4')/255
seqs['F_webcam']=(stat(jpg(frame(smooth(1,4,t,.6,1.6)))) for t in T); seqs['F_webcam_af']=(stat(jpg(frame(smooth(3.2,1,t,.6,.95)))) for t in T)
seqs['E_webcam_click']=(stat(jpg(frame(1,smooth(0,-.67,t,.6,.8)))) for t in T); seqs['N_webcam']=(stat(jpg(frame(1))) for t in T); seqs['N_webcam_soft']=(stat(jpg(frame(3,noise=.012),70)) for t in T)
seqs['N_webcam_pan']=(stat(jpg(frame(1,T=(smooth(0,500,t,.5,2.4),0)))) for t in T); seqs['N_webcam_person']=(stat(jpg(frame(1,extra=person(t)))) for t in T); seqs['N_webcam_hand']=(stat(jpg(frame(1,T=w[i]*1.5))) for i in range(N))
# long and slow pulls, pulls that begin very soft, and what comes after a pull. P = how long a tool stays, checked frame by frame.
def soft(x,g): return x if g<.3 else cv2.GaussianBlur(x,(0,0),g)
def deep(a,b,t0,t1,f=1,nz=.006): 
    for t in T: x=soft(F[f],smooth(a,b,t,t0,t1)); yield stat(np.clip(x+rng.normal(0,nz,(720,1280,1)).astype('f4'),0,1))
seqs['F_deep']=deep(16,5,.6,1.6); seqs['F_deep_far']=deep(26,2,.6,2.2); seqs['F_deep_noisy']=deep(14,4,.6,1.5,1,.015); seqs['F_deep_out']=deep(4,18,.6,1.5)
def lng(fn,sec): return (stat(fn(i/HZ)) for i in range(int(sec*HZ)))
seqs['P_pull_6s']=lng(lambda t:frame(smooth(.8,3.8,t,.6,6.6)),7.2); seqs['P_pull_10s']=lng(lambda t:frame(smooth(3.6,1,t,.6,10.6)),11)
seqs['P_rack']=lng(lambda t:frame(2.2-1.4*np.cos(max(0,t-.6)*1.1)),8); seqs['P_deep_5s']=lng(lambda t:np.clip(soft(F[1],smooth(18,1,t,.6,5.6))+rng.normal(0,.006,(720,1280,1)).astype('f4'),0,1),6)
seqs['P_iris_5s']=lng(lambda t:frame(1,smooth(0,-2.5,t,.6,5.6)),6)
hw=np.cumsum(rng.normal(0,.7,(400,2)),0); seqs['P_hand_pull']=lng(lambda t:frame(smooth(.9,3.5,t,.6,5.6),T=hw[int(t*HZ)]*.8),6)
# a pull, then a person who talks and moves: the tool must go away
def talk(t):
    def e(x):
        dx=int(26*np.sin(t*3.1)+14*np.sin(t*7.3)); dy=int(10*np.sin(t*5.2)); cv2.ellipse(x,(640+dx//2,560),(170,260),0,0,360,(.33,.28,.26),-1); cv2.circle(x,(640+dx,250+dy),95,(.5,.42,.38),-1); cv2.ellipse(x,(640+dx,300+dy),(26,int(6+9*abs(np.sin(t*9)))),0,0,360,(.2,.15,.14),-1); return x
    return e
seqs['Q_talk_after']=lng(lambda t:frame(smooth(3,1,t,.6,1.4),extra=talk(t)),9); seqs['Q_hand_after']=lng(lambda t:frame(smooth(3,1,t,.6,1.4),T=hw[int(t*HZ)]*1.2),9); seqs['N_talk']=lng(lambda t:frame(1,extra=talk(t)),4); seqs['N_talk_soft']=lng(lambda t:frame(3,extra=talk(t)),4)
only=sys.argv[2].split(',') if len(sys.argv)>2 else None
for k,v in seqs.items():
  if only is None or any(k.startswith(o) for o in only): np.stack(list(v)).tofile(f'{out}/{k}.raw')
print(len(seqs),'sequences')
