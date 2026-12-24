"""Test sequences for TurnSense: the camera is put on its side in several ways, and things that must not look like it."""
import cv2,numpy as np,sys,os
sys.argv=[sys.argv[0],sys.argv[1]]; src=open(os.path.join(os.path.dirname(os.path.abspath(__file__)),'sequences.py')).read().split('seqs={}')[0]; exec(src)
def view(ang,f=1,ev=0,dx=0,dy=0,z=1,pic=None):
    """what a camera sees after rolling by ang degrees: a wide scene, sampled through a 1280x720 window"""
    x=F[f] if pic is None else pic; big=cv2.copyMakeBorder(x,560,560,280,280,cv2.BORDER_REFLECT)
    m=cv2.getRotationMatrix2D((920+dx,920+dy),ang,z); m[0,2]+=640-920-dx; m[1,2]+=360-920-dy
    y=cv2.warpAffine(big,m,(1280,720)); return np.clip((log(lin(y)*2**ev) if ev else y)+rng.normal(0,.006,(720,1280,1)).astype('f4'),0,1)
HZ=15; T=np.arange(90)/HZ; q={}
roll=lambda a,b,t0,d,**k:(stat(view(smooth(a,b,t,t0,t0+d),**k)) for t in T)
q['R_roll_right']=roll(0,90,2,.8); q['L_roll_left']=roll(0,-90,2,.8); q['R_slow']=roll(0,90,1.5,2.5); q['R_other_focus']=roll(0,90,2,1,f=3); q['R_not_exact']=roll(2,86,2,1)
# taken off the plate and put back on its side: another place, another height, a hand in front
q['R_replaced']=(stat(view(0)) if t<2 else stat(np.full((720,1280,3),.2,'f4')) if t<3 else stat(view(88,dx=45,dy=-40,z=1.05,ev=.3)) for t in T)
q['L_replaced']=(stat(view(0,dy=30)) if t<2 else stat(view((t-2)*200,dx=300)) if t<3 else stat(view(-91,dx=-40,dy=25,z=.95)) for t in T)
q['R_stops_halfway']=(stat(view(smooth(0,45,t,1.5,2)+smooth(0,45,t,3.4,4))) for t in T)
q['RL_there_and_back']=(stat(view(smooth(0,90,t,1,1.5)-smooth(0,90,t,3.4,4))) for t in T)
q['N_still']=(stat(view(0)) for t in T); q['N_pan']=(stat(view(0,dx=smooth(0,420,t,1.5,2.2))) for t in T); q['N_whip_and_back']=(stat(view(0,dx=smooth(0,400,t,1,1.3)-smooth(0,400,t,3,3.4))) for t in T)
q['N_tilt']=(stat(view(0,dy=smooth(0,300,t,1.5,2.4))) for t in T); q['N_dutch']=roll(0,25,2,.8)
w=np.cumsum(rng.normal(0,1.2,(90,2)),0); q['N_handheld']=(stat(view(0,dx=a,dy=b)) for a,b in w)
q['N_person']=(stat(np.clip(person((t-1)/2)(view(0)),0,1)) for t in T); q['N_cut_focus']=(stat(view(0,f=1 if t<2 else 4)) for t in T); q['N_light']=(stat(view(0,ev=0 if t<2 else -1.5)) for t in T)
flat=np.full((720,1280,3),.4,'f4'); q['N_wall']=roll(0,90,2,.6,pic=flat)
q['N_zoom']=(stat(view(0,z=1+smooth(0,.8,t,1.5,3))) for t in T)
def bar(x,w): x=x.copy(); k=int((1280-w)/2); x[:,:k]=0; x[:,1280-k:]=0; return x
q['P_vertical_hdmi']=(stat(bar(view(0),405) if t>2 else view(0)) for t in T); q['N_open_gate']=(stat(bar(view(0),1080) if t>2 else view(0)) for t in T); q['N_black']=(stat(np.zeros((720,1280,3),'f4')) if 1<t<4 else stat(view(0)) for t in T)
os.makedirs(out,exist_ok=True)
for k,v in q.items(): np.stack(list(v)).tofile(f'{out}/{k}.raw')
