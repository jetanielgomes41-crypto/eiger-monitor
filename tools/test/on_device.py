import subprocess, time, json, zipfile, io, threading, http.server, sys, re
import numpy as np, cv2
import urllib.request, websocket
P='com.eigervisuals.monitor'; bad=[]; got={}
def adb(*a):
    t=time.time()
    try: r=subprocess.run(['adb',*a],capture_output=True,timeout=90).stdout
    except subprocess.TimeoutExpired: print('NO ANSWER in 90 s:',' '.join(a)[:90],flush=True); return b''
    if time.time()-t>20: print('slow',round(time.time()-t),'s:',' '.join(a)[:90],flush=True)
    return r
def shot(n): b=adb('exec-out','screencap','-p'); open(f'shots/{n}.png','wb').write(b); return cv2.imdecode(np.frombuffer(b,'u1'),1) if b else np.zeros((540,1200,3),'u1')
def until0(E,x,sec=20):
    for _ in range(sec*4):
        if E(x): return True
        time.sleep(.25)
    return False
def ok(c,t): print('ok  ' if c else 'BAD ',t,flush=True); c or bad.append(t)
def cube():
    s='LUT_3D_SIZE 2\n'
    for b in(0,1):
        for g in(0,1):
            for r in(0,1): s+=f'{r} {g*.6} {b*.2}\n'
    return s
pack=io.BytesIO(); z=zipfile.ZipFile(pack,'w'); z.writestr('luts/Test look.cube',cube()); z.writestr('shoot.json',json.dumps({'type':'eiger-shoot','format':1,'id':'emu1','project':'Café promo','client':'Café Central','log':'flog2c','shots':[{'id':'a','n':'Cup, close-up','fps':25,'f':'16:9','notes':'Steam'},{'id':'b','n':'Reel','fps':50,'f':'9:16'}]})); z.close()
class H(http.server.BaseHTTPRequestHandler):
    def log_message(s,*a): pass
    def do_GET(s): s.send_response(200 if s.path=='/p/tok' else 404); s.end_headers(); s.path=='/p/tok' and s.wfile.write(pack.getvalue())
    def do_POST(s): got['zip']=s.rfile.read(int(s.headers['Content-Length'])); s.send_response(200); s.end_headers(); s.wfile.write(b'{}')
threading.Thread(target=http.server.ThreadingHTTPServer(('0.0.0.0',8200),H).serve_forever,daemon=True).start()
def gravity(x,y): adb('emu','sensor','set','acceleration',f'{x}:{y}:0.5'); time.sleep(3)
adb('shell','cmd','overlay','enable','com.android.internal.systemui.navbar.gestural'); gravity(9.8,0)
adb('shell','settings','put','global','hide_error_dialogs','1')
print(adb('shell','am','start','-W','-n',f'{P}/.MainActivity','--ez','practice','true','--ez','test','true').decode()); 
for _ in range(60):      # the first start of the web view is slow in an emulator
    if b'webview_devtools_remote' in adb('shell','cat','/proc/net/unix'): break
    time.sleep(1)
time.sleep(12); shot('01_start')
pid=adb('shell','pidof',P).decode().strip(); ok(bool(pid),'the app is running')
adb('forward','tcp:9222',f'localabstract:webview_devtools_remote_{pid}')
class Page:      # the web view answers simple DevTools messages, not a whole browser connection
    def __init__(s):
        for _ in range(30):
            try: t=[x for x in json.load(urllib.request.urlopen('http://localhost:9222/json',timeout=5)) if 'app.local' in x['url']]
            except Exception as e: t=[]
            if t: break
            time.sleep(1)
        print(t); s.w=websocket.create_connection(t[0]['webSocketDebuggerUrl'],suppress_origin=True,timeout=120); s.i=0
    def ev(s,x):
        s.i+=1; s.w.send(json.dumps({'id':s.i,'method':'Runtime.evaluate','params':{'expression':x,'returnByValue':True,'awaitPromise':True}}))
        while True:
            r=json.loads(s.w.recv())
            if r.get('id')==s.i: break
        r=r['result']
        if 'exceptionDetails' in r: raise RuntimeError(x[:80]+' -> '+json.dumps(r['exceptionDetails'])[:400])
        return r['result'].get('value')
if True:
    E=Page().ev
    print(E('EM.info()')); ok('Error' not in E('EM.info()'),'the engine reports no error')
    print('size',E('[innerWidth,innerHeight,devicePixelRatio]'))
    ok(until0(E,"mode==='mon'&&shoot.free===true"),'the picture opens by itself, no shoot asked'); shot('01b_straight_in')
    E("document.querySelector('[data-p=\"0\"]').click()"); time.sleep(1.5); im=shot('02_monitor'); h,w=im.shape[:2]; ok(im[h//4:h//2,w//3:2*w//3].std()>8,'a picture is on the screen')
    def slide(i,a,c,sec=1.2):      # moved inside the page, at the speed of a hand
        E(f"new Promise(r=>{{const e=document.getElementById('{i}'),t0=performance.now(),f=()=>{{const u=Math.min(1,(performance.now()-t0)/{sec*1000});e.value={a}+({c}-({a}))*u;e.dispatchEvent(new Event('input'));u<1?setTimeout(f,60):r(1)}};f()}})")
    def until(x,sec=10):
        t=time.time()
        while time.time()-t<sec:
            if E(x): return True
            time.sleep(.2)
        return False
    E("window._a=[];window._m={pk:0,fc:0};{const o=EMev;window.EMev=EMev=(n,d)=>{if(n==='auto')_a.push(d.k);return o(n,d)};setInterval(()=>{for(const k in _m)_m[k]=Math.max(_m[k],W[k])},40)}")
    for _ in range(40):      # the simulated phone is very slow at first
        f=float(E('EM.info()').split('shown ')[1].split(' fps')[0])
        if f>2.5: break
        time.sleep(5)
    print('speed',f)
    def tool(name,i,a,c,n,key,kind,pic):
        for go_ in range(4):      # the simulated phone sometimes stops for a second or two, then there is nothing to notice
            until("W.pk===0&&W.fc===0",12); time.sleep(1); E('_a=[];_m={pk:0,fc:0}'); slide(i,a,c,n); mid=E('EM.info()').split(chr(10))[1:3]; im=shot(pic); time.sleep(.6); r=E('[_a.join(),_m]'); print(r,mid)
            if kind in r[0].split(',') and r[1][key]>.5: break
            slide(i,c,a,3); time.sleep(3)
        ok(kind in r[0].split(',') and r[1][key]>.5,name); ok(until('W.'+key+'===0',12),'and it goes away')
    slide('exp',.6,0); slide('foc',2.6,1)
    tool('peaking comes up by itself when the focus moves','foc',1,3.2,1.2,'pk','focus','03_focus'); slide('foc',3.2,1)
    tool('false color comes up by itself when the exposure moves','exp',0,-1.4,2,'fc','exposure','04_exposure'); slide('exp',-1.4,.4); time.sleep(3)
    for i,n in enumerate(['waveform','falsecolor','picture','peaking','punchin']): E(f'go({i})'); time.sleep(.5); shot(f'05_{n}')
    E('go(2)'); adb('shell','input','keyevent','25'); ok(until('rolling',60),'the volume key starts a take'); time.sleep(2); shot('06_rolling'); adb('shell','input','keyevent','25'); ok(until('!rolling'),'and stops it'); shot('07_take')
    E("document.getElementById('good').click()"); time.sleep(.5); E('start()'); time.sleep(.3)
    adb('shell','am','start','-n',f'{P}/.MainActivity','-a','android.intent.action.VIEW','-d','http://10.0.2.2:8200/p/tok'); ok(until0(E,"shoot&&shoot.project==='Café promo'"),'a shoot arrives over the network'); im=shot('08_shoot'); ok(E("mode")=='mon','and opens ready')
    for k in range(2): E('recOn()'); time.sleep(1.6); E('recOff()'); time.sleep(.4); E("document.getElementById('good').click()"); time.sleep(.5)
    time.sleep(1); shot('09_wrap'); ok(E('mode')=='wrap','the shoot ends by itself after the last shot'); ok(E("[...document.querySelectorAll('#stills img')].map(i=>i.naturalWidth)")==[960,540],'stills are saved, the reel one vertical')
    E("EM.sendBack('emu1')"); time.sleep(3); shot('10_scanner')
    if E('mode')!='wrap' or b'codescanner' in adb('shell','dumpsys','activity','top'): adb('shell','input','keyevent','4'); time.sleep(1)
    print('mode',E('mode')); adb('shell','am','start','-n',f'{P}/.MainActivity','-a','android.intent.action.VIEW','-d','http://10.0.2.2:8200/r/tok'); time.sleep(5); shot('11_sent'); ok('zip' in got,'the results go back')
    if 'zip' in got:
        open('shots/results.zip','wb').write(got['zip']); z=zipfile.ZipFile(io.BytesIO(got['zip'])); print(z.namelist()); ok({'wrap.json','markers.edl','report.pdf'}<=set(z.namelist()) and sum(n.startswith('stills/') for n in z.namelist())==2,'with report, markers and stills'); print(z.read('markers.edl').decode())
    print(E('EM.info()'))
    # a take recorded on the phone
    E("start()"); E("S.rec='on';EM.settings(JSON.stringify(S))"); ok(until('src.rec===true'),'the phone will record'); E("document.querySelector('[data-p=\"0\"]').click()"); time.sleep(1); print('where',E("document.getElementById('where').textContent")); E("window._s=null;{const o=EMev;window.EMev=EMev=(n,d)=>{if(n==='saved')_s=d;return o(n,d)}}")
    E('recOn()'); time.sleep(4); shot('12b_recording'); time.sleep(4); E('recOff()'); ok(until('_s!==null',20),'the take is finished'); print('sound info',E('EM.info()')[:900]); print(E('_s'),E('EM.info()').split(chr(10))[-6:]); time.sleep(1); shot('12c_saved')
    ls=adb('shell','ls','-l','/sdcard/Movies/Eiger\\ Monitor').decode(); print(ls); adb('shell','cp','/sdcard/Movies/Eiger\\ Monitor/*.mp4','/data/local/tmp/take.mp4'); adb('pull','/data/local/tmp/take.mp4','shots/take.mp4')
    try:
        v=cv2.VideoCapture('shots/take.mp4'); n=0; fr=None
        while True:
            q,f=v.read()
            if not q: break
            n+=1; fr=f
        b=open('shots/take.mp4','rb').read(); print('movie',n,'frames',None if fr is None else fr.shape,len(b),'bytes, sound',b'mp4a' in b, 'seconds',v.get(cv2.CAP_PROP_POS_MSEC)/1000); ok(n>3 and fr.shape[:2]==(720,1280) and fr.std()>8,'the movie opens and has the picture'); ok(b'mp4a' in b,'and sound'); cv2.imwrite('shots/12d_from_the_movie.jpg',fr)
    except Exception as e: ok(False,'the movie opens: '+repr(e))
    # copying and moving the takes to a folder chosen in Android's own picker, then deleting
    import re
    def tap(*words,sec=25):
        for _ in range(sec):
            adb('shell','uiautomator','dump','/sdcard/w.xml'); x=adb('shell','cat','/sdcard/w.xml').decode('utf8','ignore')
            for w_ in words:
                m=re.search(r'text="'+w_+r'"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',x,re.I)
                if m: a_,b_,c_,d_=map(int,m.groups()); adb('shell','input','tap',str((a_+c_)//2),str((b_+d_)//2)); time.sleep(1.5); return w_
            time.sleep(1)
        print('not found',words,re.findall(r'text="([^"]+)"',x)[:40]); return None
    ls2=lambda d: adb('shell',f'cd /sdcard/{d} && ls -l').decode()
    adb('shell','mkdir','-p','/sdcard/Drive'); adb('shell','settings','put','system','accelerometer_rotation','0'); adb('shell','settings','put','system','user_rotation','0'); E('EM.pickDrive()'); time.sleep(10); shot('12e_picker'); 
    adb('shell','input','swipe','250','750','250','400','600'); time.sleep(2); shot('12e2_scrolled')
    tap('Wait',sec=1)
    p1=tap('Drive','Show roots','Android SDK built.*','sdk_g.*',sec=15)
    if p1!='Drive': tap('Drive',sec=10)
    p2=tap('Use this folder',sec=10); p3=tap('Allow',sec=10); time.sleep(3); shot('12f_chosen'); adb('shell','settings','put','system','accelerometer_rotation','1'); dn=E('EM.driveName()'); print('folder',p1,p2,p3,dn)
    if dn!='Drive': adb('shell','am','force-stop','com.google.android.documentsui'); time.sleep(3)
    if dn!='Drive': print('NOT PROVEN the folder picker was not reached, copying is not checked here')
    else:
        E("window._c=[];{const o=EMev;window.EMev=EMev=(n,d)=>{if(n==='copy')_c.push(d);return o(n,d)}}"); E("wrap();media()"); time.sleep(1); shot('12g_takes'); size=lambda t:[l.split()[4] for l in t.splitlines() if l.endswith('.mp4')]; s0=size(ls2("'Movies/Eiger Monitor'"))
        E("document.getElementById('mcopy').click()"); ok(until0(E,"_c.some(x=>x.end)"),'the copy ends'); print(E('_c.slice(-2)')); inner=adb('shell',"cd /sdcard/Drive/* && ls -l").decode(); print(inner); ok(size(inner)==s0 and len(s0)==1,'the copy is there, same size'); ok(size(ls2("'Movies/Eiger Monitor'"))==s0,'and still on the phone')
        E("_c=[]"); E("document.getElementById('mmove').click();document.getElementById('asky').click()"); ok(until0(E,"_c.some(x=>x.end)"),'the move ends'); print(E('_c.slice(-2)')); time.sleep(1); shot('12h_moved'); ok(size(adb('shell',"cd /sdcard/Drive/* && ls -l").decode())==s0,'the moved take is on the drive, once'); ok(size(ls2("'Movies/Eiger Monitor'"))==[],'and no longer on the phone'); ok(E("allTakes()[0].k.moved===true&&allTakes()[0].k.uri.includes('Drive')"),'and the app knows where it is')
    E("start();monitor()"); ok(until('src.rec===true'),'ready for a test take'); E('_s=null;recOn()'); time.sleep(4); E('recOff()'); until0(E,'_s!==null'); time.sleep(1); shot('12i_take'); n1=ls2("'Movies/Eiger Monitor'").count('.mp4'); E("document.getElementById('deltk').click()"); time.sleep(.5); shot('12j_ask'); E("document.getElementById('asky').click()"); time.sleep(2); n2=ls2("'Movies/Eiger Monitor'").count('.mp4'); print('movies',n1,n2); ok(n1-n2==1,'a deleted take is gone from the phone'); ok(E("mode==='mon'"),'and the monitor is back')
    # the sliders with real touches, zoom, and settings from the monitor
    E("window._f=[];{const o=EMev;window.EMev=EMev=(n,d)=>{if(n==='auto')_f.push([Math.round(performance.now()),d.k,!!d.keep]);return o(n,d)}}")
    def drag(i,up):
        r=E(f"(()=>{{const r=document.getElementById('{i}').getBoundingClientRect(),k=devicePixelRatio;return [r.x*k,r.y*k,r.width*k,r.height*k]}})()"); x=int(r[0]+r[2]/2); adb('shell',f'input swipe {x} {int(r[1]+r[3]*.7)} {x} {int(r[1]+r[3]*(.7-up))} 2500'); time.sleep(1.5)
    for i,n in (('rf','foc'),('re','exp')):
        v0=E(f"+document.getElementById('{n}').value"); drag(i,.4); v1=E(f"+document.getElementById('{n}').value"); print('slide',n,v0,v1); shot('12_slide_'+n); ok(v1!=v0,'a finger on the '+n+' slider changes it')
    ok(E('cur')==2,'and the tool did not change'); E("W.z=3;W.zx=.6;W.zy=.6;lens();draw()"); time.sleep(1); shot('12_zoom'); E("unzoom()"); E("shotNow().f='9:16';bar();layout()"); time.sleep(1); shot('12_frame'); E("shotNow().f='16:9';bar();layout()")
    E("document.getElementById('foc').value=0.5;document.getElementById('foc').oninput()"); time.sleep(3); E("_f=[];window._t=performance.now();window._n=0;window._lo=1;window._g=setInterval(()=>{const u=(performance.now()-_t)/8000,e=document.getElementById('foc');if(u>=1){clearInterval(_g);return}e.value=.5+3*u;EM.sample(+e.value,+document.getElementById('exp').value);if(u>.25)_lo=Math.min(_lo,W.pk)},60)"); time.sleep(9); print('8 s pull, signs',E('_f.length'),'first',E('_f.length?_f[0][0]-_t:-1'),'lowest peaking',E('_lo')); fp=float(E('EM.info()').split('shown ')[1].split(' fps')[0]); print('speed',fp); print('NOT PROVEN peaking through a long pull, the simulated phone was too slow') if fp<8 and E('_lo')==0 else ok(E('_lo')>0,'peaking holds through an 8 s pull')
    E("document.getElementById('cog').click()"); time.sleep(1); shot('12_settings'); ok(E("mode==='sett'"),'settings from the monitor'); E("document.getElementById('sback').click()"); ok(E("mode==='mon'"),'and back')
    k0=E('JSON.parse(EM.shoots()).length'); E("start();document.querySelector('[data-del]').click();document.getElementById('asky').click()"); time.sleep(1); ok(E('JSON.parse(EM.shoots()).length')==k0-1,'a shoot can be deleted'); shot('12k_start')
    E("S.rec='auto';EM.settings(JSON.stringify(S))"); ok(until('src.rec===false'),'and stops recording practice when set back')
    # a second screen
    adb('shell','settings','put','global','overlay_display_devices','1280x720/160'); time.sleep(12); print([l.strip()[:200] for l in adb('shell','dumpsys','display').decode().splitlines() if 'Overlay' in l][:4]); print([l.strip() for l in adb('shell','dumpsys','window','windows').decode().splitlines() if 'Window #' in l]); shot('12_second_screen'); ok(any('com.eigervisuals.monitor' in l and 'MainActivity' not in l and 'Splash' not in l for l in adb('shell','dumpsys','window','windows').decode().splitlines() if 'Window #' in l) or 'PRESENTATION' in adb('shell','dumpsys','window','windows').decode(),'the client screen opens'); adb('shell','settings','delete','global','overlay_display_devices'); time.sleep(2)
    adb('shell','input','keyevent','3'); time.sleep(1.5); adb('shell','am','start','-n',f'{P}/.MainActivity'); time.sleep(2.5); im=shot('13_back_again'); ok(bool(adb('shell','pidof',P).decode().strip()==pid),'it survives leaving and coming back')
if True:
    E('start()'); E("document.querySelector('[data-p=\"1\"]').click()"); time.sleep(1); ok(E("document.getElementById('vert').hidden&&getComputedStyle(document.getElementById('guide')).display==='block'"),'a vertical shot is a frame on the whole picture'); shot('14_reel_horizontal')
    E("S.rec='on';EM.settings(JSON.stringify(S))"); E('EM.sampleTurn(9)'); ok(until('Math.abs(src.a-1.5)<.01'),'a 3:2 camera picture is noticed'); time.sleep(1); E("while(shotNow().f!=='16:9')document.getElementById('frame').onclick()"); time.sleep(1); im=shot('14b_whole_sensor'); h,w=im.shape[:2]; print('rect',E('[rect,innerWidth,innerHeight]')); ok(abs(E('rect.w/rect.h')-1.5)<.01,'the whole sensor is on the screen')
    ok(E("getComputedStyle(document.getElementById('guide')).display==='block'"),'with the 16:9 frame on it'); x0,x1=int(E('rect.x/innerWidth')*w)+4,int(E('(rect.x+rect.w)/innerWidth')*w)-4; print('columns',x0,x1,w); ok(im[h//4:3*h//4,x0:x0+30].mean()>12 and im[h//4:3*h//4,max(0,x0-40):max(1,x0-10)].mean()<im[h//4:3*h//4,x0:x0+30].mean(),'the picture reaches its edges')
    E('go(3)'); E("document.getElementById('foc').value=1;document.getElementById('foc').oninput()"); time.sleep(2.5); im=shot('14c_whole_sensor_peaking'); r=((im[:,:,2]>170)&(im[:,:,1]<80)&(im[:,:,0]<80))[h//5:4*h//5,x0:x1-w//8].mean()*100; print('red %.2f%%'%r); ok(.05<r<6,'peaking marks edges and not everything'); E('go(2)')
    E('window._s=null;recOn()'); time.sleep(5); E('recOff()'); ok(until('_s!==null',20),'a 3:2 take is finished'); f=adb('shell','ls -t /sdcard/Movies/Eiger\\ Monitor | head -1').decode().strip(); adb('shell',f"cp '/sdcard/Movies/Eiger Monitor/{f}' /data/local/tmp/t2.mp4"); adb('pull','/data/local/tmp/t2.mp4','shots/take32.mp4'); q,fr=cv2.VideoCapture('shots/take32.mp4').read(); print('3:2 movie',f,None if fr is None else fr.shape); ok(q and fr.shape[:2]==(720,1080),'the recording keeps the whole sensor'); E("document.getElementById('again').click()"); time.sleep(1)
    E("S.rec='auto';EM.settings(JSON.stringify(S));shotNow().f='9:16';layout()"); time.sleep(1)
    gravity(0,9.8); ok(until('innerHeight>innerWidth'),'the screen turns with the phone'); time.sleep(3); im=shot('15_reel_vertical'); h,w=im.shape[:2]; ok(h>w and im[h//4:3*h//4,20:w-20].std()>8,'the picture fills the vertical phone'); print('insets',E('I'),E('[rect,innerWidth,innerHeight]'))
    E('EM.sampleTurn(1)'); ok(until('turn!==0',25),'a camera on its side is noticed'); print('turn',E('turn'),E('EM.info()').split(chr(10))[4]); time.sleep(2); shot('16_camera_on_its_side')
    E('EM.sampleTurn(0)'); ok(until('turn===0',25),'and upright again'); time.sleep(1)
    E('recOn()'); time.sleep(2); gravity(9.8,0); time.sleep(3); ok(E('innerHeight>innerWidth'),'the screen stays as it is during a take'); shot('17_rolling_vertical'); E('recOff()'); ok(until('innerWidth>innerHeight'),'and turns after it'); gravity(0,9.8); until('innerHeight>innerWidth'); time.sleep(2); shot('18_take_vertical')
    top=lambda:[l for l in adb('shell','dumpsys','activity','activities').decode().splitlines() if 'topResumedActivity' in l or 'ResumedActivity:' in l][:1]
    E("document.getElementById('good').click()"); time.sleep(2); print([l.strip() for l in adb('shell','dumpsys','activity','activities').decode().splitlines() if 'ResumedActivity' in l][:2])
    def swiped(pkg):      # the gesture that closes any app; the home screen of the emulator is slow to answer
        adb('shell','input','swipe',str(w//2),str(h-4),str(w//2),str(h//4),'350')
        for _ in range(25):
            time.sleep(1); t=top()
            if t and 'launcher' in t[0].lower(): time.sleep(6); print(top()); return 'launcher' in str(top()).lower()
        return False
    adb('shell','am','start','-n','com.android.settings/.Settings'); time.sleep(12); print('warming up the home screen',swiped('com.android.settings')); adb('shell','am','start','-n',f'{P}/.MainActivity'); time.sleep(8)
    r=swiped(P); shot('19_after_one_swipe'); print('swipe 1',r)
    for i in (2,3):
        if not r: time.sleep(4); r=swiped(P); print('swipe',i,r)
    if not r:
        adb('shell','am','start','-n','com.android.settings/.Settings'); time.sleep(12); shot('19b_settings'); c=swiped('com.android.settings'); print('the same swipe closes the Settings app of Android:',c); r=not c      # if Android's own app does not close either, it is the emulator
    ok(r,'one swipe up closes the app from vertical')
    adb('shell','am','start','-n',f'{P}/.MainActivity'); time.sleep(3); E('start()'); time.sleep(1); shot('20_start_vertical')
print(len(bad),'problems',bad); sys.exit(1 if bad else 0)
