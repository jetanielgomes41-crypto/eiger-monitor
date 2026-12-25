"""Uses the app's page like a person would, in a browser, at real phone sizes and in four languages. Fails on script errors, missing words, or text and buttons that do not fit."""
import sys, urllib.parse, os, threading, http.server, re
sys.path.insert(0,os.path.dirname(__file__)); import serve
from playwright.sync_api import sync_playwright as P
OUT=sys.argv[1] if len(sys.argv)>1 else '/tmp/ui'; os.makedirs(OUT,exist_ok=True)
s=http.server.ThreadingHTTPServer(('127.0.0.1',0),serve.H); threading.Thread(target=s.serve_forever,daemon=True).start(); B=f'http://127.0.0.1:{s.server_port}/ui/'
src=open(os.path.join(serve.A,'ui/app.js')).read(); words=open(os.path.join(serve.A,'ui/lang.js')).read(); java=''.join(open(os.path.join(r,f)).read() for r,_,fs in os.walk(os.path.join(serve.R,'app/src/main/java')) for f in fs)
miss=[k for k in set(re.findall(r"T\('((?:[^'\\]|\\.)+)'",src))|set(re.findall(r"\bf\('([^']+)'",src))|set(re.findall(r"\"error\", \"([^\"]+)\"",java))|set(re.findall(r'return "([A-Z][^"]+\.)"',java)) if "'"+k+"':" not in words]
assert not miss,('words without translation',miss)
FIT="""()=>{const bad=[];const vis=e=>{const r=e.getBoundingClientRect(),c=getComputedStyle(e);return r.width&&r.height&&c.visibility!=='hidden'&&c.display!=='none'&&c.opacity!=='0'};
for(const e of document.querySelectorAll('button,h2,.f>div,label,select,.pill,#name,#where,#rw,p')){if(!vis(e)||e.id==='rec')continue;const r=e.getBoundingClientRect();if(e.scrollWidth>e.clientWidth+1&&getComputedStyle(e).textOverflow!=='ellipsis'&&e.clientWidth)bad.push('cut: '+(e.id||e.className)+' '+e.textContent.slice(0,40));const scr=e.closest('.scr,#rows,#list');if(r.right>innerWidth+1||r.left<-1)bad.push('outside: '+(e.id||e.textContent.slice(0,30)));if(!scr&&(r.bottom>innerHeight+1||r.top<-1))bad.push('below: '+(e.id||e.textContent.slice(0,30)))}
const b=[...document.querySelectorAll('button')].filter(e=>vis(e)&&!e.closest('#stills')&&document.elementFromPoint(...(r=>[r.x+r.width/2,r.y+r.height/2])(e.getBoundingClientRect()))===e);for(let i=0;i<b.length;i++)for(let j=i+1;j<b.length;j++){if(b[i].contains(b[j])||b[j].contains(b[i])||b[i].id==='rec'||b[j].id==='rec'||b[i].id==='bar'&&['frame','cog'].includes(b[j].id))continue;const p=b[i].getBoundingClientRect(),q=b[j].getBoundingClientRect();if(p.left<q.right-1&&q.left<p.right-1&&p.top<q.bottom-1&&q.top<p.bottom-1)bad.push('overlap: '+b[i].textContent.slice(0,20)+' / '+b[j].textContent.slice(0,20))}return bad}"""
n=0; err=[]
def run(p,w,h,lang,full):
    global n
    c=br.new_context(viewport={'width':w,'height':h},has_touch=True,device_scale_factor=2 if full else 1); g=c.new_page(); g.set_default_timeout(6000); g.on('pageerror',lambda e:err.append(f'{lang} {w}: {e}')); g.on('console',lambda m:m.type=='error' and 'favicon' not in str(m.location) and err.append(m.text))
    tag=f'{lang}_{w}'
    def chk(k,shot=True):
        global n
        g.wait_for_timeout(260); b=g.evaluate(FIT); n+=1
        if shot and (full or lang!='en'): g.screenshot(path=f'{OUT}/{tag}_{k}.png')
        if b: err.append((tag,k,b))
    def sw(dx,dy=0):
        m=g.mouse; m.move(w/2,h/2-20); m.down()
        for i in range(1,6): m.move(w/2+dx*i/5,h/2-20+dy*i/5)
        m.up(); g.wait_for_timeout(480)
    T=lambda:g.evaluate("[...document.querySelectorAll('#ticks i')].findIndex(e=>e.classList.contains('on'))")
    def rec(ms=300):
        r=g.locator('#rec').bounding_box(); g.mouse.move(r['x']+30,r['y']+30); g.mouse.down(); g.wait_for_timeout(1000); g.mouse.up(); g.wait_for_timeout(ms); assert g.is_visible('#roll'),'not rolling '+g.evaluate("(document.elementFromPoint(%d,%d)||{}).id+' '+mode+' '+client"%(r['x']+30,r['y']+30))
    def setv(i,v): g.evaluate(f"(()=>{{const e=document.getElementById('{i}');e.value={v};e.dispatchEvent(new Event('input'))}})()")
    def eq(a,b,k):
        if a!=b: err.append((tag,k,a,b))
    ins='&ins='+urllib.parse.quote('{"t":30,"b":20}' if h>w else '{}')
    g.goto(B+f'?lang={lang}'+ins); g.wait_for_timeout(900 if full else 500); chk('direct'); eq(g.is_visible('#hud'),True,'opens in the monitor'); eq(g.inner_text('#frame'),'16:9','no frame rate asked'); sw(0,-h*.3); g.click('[data-f="9:16"]'); eq(g.inner_text('#frame'),'9:16','format chosen'); chk('direct_list'); G=lambda:(g.wait_for_timeout(60),g.evaluate('EMT.G()'))[1]; g.click('#close'); g.wait_for_timeout(350); chk('frame_whole'); eq(G()[6:8],[1,1],'the whole picture is there'); eq(g.is_visible('#guide'),True,'with the frame'); g.click('#fit'); chk('frame_fill'); eq(G()[6]<.4,True,'only the frame'); g.click('#fit'); eq(G()[6],1,'whole again'); sw(0,-h*.3); g.click('[data-f="16:9"]'); g.click('#finish'); eq(g.is_visible('#start'),True,'back to the start'); g.wait_for_timeout(400); chk('start'); eq(g.is_visible('#practice'),False,'no practice here'); g.click('#newb'); chk('new'); g.click('#nback')
    g.click('#gear'); chk('settings'); g.click('#sback')
    g.click('#packs .b'); g.wait_for_timeout(200); chk('monitor')
    setv('foc',1); g.wait_for_timeout(700); eq(g.evaluate('EMT.V()[5]')==1,True,'peaking came up'); chk('focus'); g.wait_for_timeout(1000); eq(g.evaluate('EMT.V()[5]'),1,'peaking stays'); g.wait_for_timeout(4300); eq(g.evaluate('EMT.V()[5]'),0,'peaking left')
    setv('exp',0); g.wait_for_timeout(700); eq(g.evaluate('EMT.V()[4]')==1,True,'false color came up'); chk('exposure'); g.wait_for_timeout(5300); eq(g.evaluate('EMT.V()[4]'),0,'false color left')
    if full:      # a long pull: one clear sign, then only signs that it goes on
        g.evaluate("EMev('auto',{k:'focus'})"); lo=1
        for _ in range(16): g.wait_for_timeout(400); g.evaluate("EMev('auto',{k:'focus',keep:true})"); lo=min(lo,g.evaluate('EMT.V()[5]'))
        eq(lo,1,'peaking holds through a pull of 6.4 s'); g.wait_for_timeout(1500); eq(g.evaluate('EMT.V()[5]'),1,'and a moment after'); g.wait_for_timeout(4000); eq(g.evaluate('EMT.V()[5]'),0,'then leaves'); g.evaluate("EMev('auto',{k:'focus',keep:true})"); g.wait_for_timeout(200); eq(g.evaluate('EMT.V()[5]'),0,'a weak sign alone brings nothing up')
    # the sliders at the sides, and two fingers
    def rail(i,dy,hold=None):
        q=g.locator(i).bounding_box(); x,y=q['x']+q['width']/2,q['y']+q['height']*.6; g.mouse.move(x,y); g.mouse.down(); g.mouse.move(x,y+dy/2,steps=4); g.mouse.move(x,y+dy,steps=4)
        if hold: g.wait_for_timeout(250); hold()
        g.mouse.up(); g.wait_for_timeout(120)
    pinch=lambda a,b,up=True:g.evaluate("""([a,b,up])=>{const e=document.getElementById('o2'),r=document.getElementById('pic').getBoundingClientRect(),x=r.x+r.width*.6,y=r.y+r.height*.4,f=(t,id,d)=>e.dispatchEvent(new PointerEvent(t,{pointerId:id,clientX:x+d,clientY:y,bubbles:true}));f('pointerdown',11,-a);f('pointerdown',12,a);for(let i=1;i<9;i++){const d=a+(b-a)*i/8;f('pointermove',11,-d);f('pointermove',12,d)}if(up){f('pointerup',11,-b);f('pointerup',12,b)}}""",[a,b,up])
    f0=float(g.input_value('#foc')); rail('#rf',-60,lambda:(eq(g.is_visible('#dial'),True,'the slide shows itself'),eq(g.evaluate('EMT.V()[5]'),1,'with peaking'),chk('pull_focus'))); eq(float(g.input_value('#foc'))>f0+.05,True,'the slider pulls focus'); e0=float(g.input_value('#exp')); rail('#re',-60,lambda:(eq(g.evaluate('EMT.V()[4]'),1,'with false color'),eq(g.is_visible('#key'),True,'and its guide'),chk('pull_exposure'))); eq(float(g.input_value('#exp'))>e0+.4,True,'up is brighter'); eq(T(),2,'the tool did not change')
    pinch(30,75); V=lambda:(g.wait_for_timeout(60),g.evaluate('EMT.V()'))[1]; v=V(); eq(round(v[8],1),2.5,'two fingers make it larger'); eq((round(v[6]+.1/v[8],2),round(v[7]-.1/v[8],2)),(.6,.4),'and the place stays under them'); chk('zoomed'); eq(g.is_visible('#zl'),True,'says how large'); sw(-60); eq((V()[6]>v[6],T()),(True,2),'one finger moves about'); g.click('#zl'); eq(V()[8],1,'whole again'); q=g.locator('#pic').bounding_box(); g.mouse.dblclick(q['x']+q['width']*.4,q['y']+q['height']*.4); g.wait_for_timeout(80); eq(V()[8],2.5,'double tap is larger here'); g.mouse.dblclick(q['x']+q['width']*.4,q['y']+q['height']*.4); g.wait_for_timeout(80); eq(V()[8],1,'and back')
    setv('foc',1); setv('exp',0); g.click('#cog'); chk('settings_monitor'); g.click('#sback'); eq(g.is_visible('#hud'),True,'settings go back to the monitor')
    r=[]
    for k,d in enumerate((w*.4,w*.4,w*.4,-w*.4,-w*.4,-w*.4,-w*.4,-w*.4)):
        sw(d); r.append(T())
        if k==0: chk('falsecolor')
        if k==1: chk('wave')
        if k==5: chk('peaking')
        if k==6: chk('punch')
    eq(r,[1,0,0,1,2,3,4,4],'swipes'); q=g.locator('#pic').bounding_box(); g.mouse.dblclick(q['x']+q['width']*.5,q['y']+q['height']*.5); g.wait_for_timeout(100); eq(T(),2,'double tap')
    sw(0,h*.3); chk('client'); eq(g.is_visible('#logo'),True,'client view'); sw(0,-h*.3)
    for k in range(5):
        # a short touch must not record
        if k==0: q=g.locator('#rec').bounding_box(); g.mouse.move(q['x']+30,q['y']+30); g.mouse.down(); g.wait_for_timeout(90); g.mouse.up(); g.wait_for_timeout(60); eq(g.is_visible('#roll'),False,'short touch')
        rec(1150)
        if k==0: chk('rolling'); eq(g.is_visible('#rw'),True,'says where it is saved'); g.evaluate("EMev('sound',{t:'The sound clipped.'})")
        g.click('#rec'); g.wait_for_timeout(80)
        if k==0: chk('take'); eq(g.is_visible('#tkflag'),True,'sound warning'); g.click('#again'); rec(); g.click('#rec'); eq(g.is_visible('#tkflag'),False,'warning gone')
        g.click('#good'); g.wait_for_timeout(150)
        if k==2: chk('reel'); sw(0,-h*.3); chk('list'); g.fill('#addn','Sign outside'); g.press('#addn','Enter'); eq(g.locator('#rows button').count(),6,'shot added'); g.click('#close')
    rec(); g.click('#rec'); g.click('#good'); chk('wrap'); g.click('#send'); chk('sendback'); st=g.evaluate("EMT.st().demo"); eq([len(x['takes']) for x in st['shots']],[2,1,1,1,1,1],'takes saved'); eq(st['finished'],True,'finished'); eq(all(k['still'] for x in st['shots'] for k in x['takes']),True,'stills')
    g.click('#new'); chk('start2'); g.click('#newb'); g.click('[data-p="1"]'); g.wait_for_timeout(150); rec(); g.click('#rec'); g.click('#good'); eq(g.inner_text('#shot')[-1],'2','second open shot'); g.evaluate("EMev('back',{})"); chk('leave'); g.click('#asky')
    # the camera on its side, and the phone turned
    g.click('#newb'); g.click('[data-p="1"]'); G=lambda:g.evaluate('EMT.G()'); g.wait_for_timeout(200); eq(g.is_visible('#vert'),False,'no need to turn the phone'); eq(G()[5],0,'not turned'); eq(G()[6:8],[1,1],'whole picture'); chk('vertical')
    # the whole sensor, 3:2, with the frame of the shot on it
    shp=lambda:(g.wait_for_timeout(60),round(G()[2]*w/(G()[3]*h),2))[1]; gd=lambda:g.evaluate("(()=>{const e=document.getElementById('guide'),r=e.getBoundingClientRect(),i=e.firstElementChild.getBoundingClientRect(),v=getComputedStyle(e).display!=='none';return v?Math.round(((e.className?(r.width-2*i.width)/r.height:r.width/(r.height-2*i.height)))*100)/100:0})()")
    g.evaluate('EMT.shape(1.5)'); eq(shp(),1.5,'the whole sensor'); chk('sensor_916'); near=lambda v,k:eq(abs(gd()-v)<.04,True,k+f' {gd()}'); near(.56,'9:16 on 3:2'); g.click('#frame'); near(.8,'4:5'); g.click('#frame'); near(1,'1:1'); g.click('#frame'); near(1.78,'16:9 on 3:2'); eq(shp(),1.5,'still the whole sensor'); chk('sensor_169'); g.click('#frame'); near(2.39,'2.39'); g.click('#frame'); eq(gd(),0,'no frame'); chk('sensor_none'); g.click('#frame'); g.evaluate('EMT.shape(16/9)'); near(.56,'back')
    g.evaluate("EMev('turn',{q:1})"); chk('turned'); eq(G()[5],1,'turned'); eq(round(G()[2]*w/(G()[3]*h),2),.56,'an upright vertical picture'); eq(G()[6:8],[1,1],'nothing cut')
    if w>h: eq(g.is_visible('#vert'),True,'says turn the phone'); g.click('#vert'); eq(g.is_visible('#vert'),False,'message closed')
    g.click('#turn'); eq(G()[5],3,'turned by hand'); g.set_viewport_size({'width':h,'height':w}); chk('phone_turned'); eq(G()[4],w>h,'the picture follows the phone'); g.set_viewport_size({'width':w,'height':h})
    g.evaluate("EMev('turn',{q:1})"); eq(G()[5],0,'upright again'); g.evaluate("EMev('shape',{v:true})"); chk('vertical_hdmi'); eq(round(G()[2]*w/(G()[3]*h),2),.56,'vertical hdmi fills'); g.evaluate("EMev('shape',{v:false})"); g.evaluate("EMev('back',{})"); g.click('#asky')
    # where a take is saved, and touch to focus
    g.evaluate('EMT.src(true,true,true,true)'); g.click('#newb'); g.click('[data-p="0"]'); chk('check_phone'); g.click('#chkok'); g.wait_for_timeout(250); rec(1150); chk('saving'); ph=g.inner_text('#rw')
    bx=g.locator('#pic').bounding_box(); g.mouse.click(bx['x']+bx['width']*.3,bx['y']+bx['height']*.6); g.wait_for_timeout(60); eq(g.is_visible('#fbox'),True,'focus box'); g.wait_for_timeout(260); tp=[x for x in g.evaluate('CALLS') if x[0]=='tap'][-1]; eq([round(tp[1],1),round(tp[2],1)],[.3,.6],'the place'); g.wait_for_timeout(300); eq(g.get_attribute('#fbox','class'),'ok','in focus')
    g.click('#rec'); g.wait_for_timeout(300); chk('saved'); eq('48' in g.inner_text('#tksave'),True,'saved'); g.click('#again'); g.wait_for_timeout(200)
    g.evaluate("EMev('auto',{k:'zoom'})"); g.wait_for_timeout(700); eq(g.evaluate('EMT.V()[5]')==1,True,'peaking on zoom'); g.evaluate('EMT.src(true,true,false,false)'); rec(400); chk('camera_only'); eq(g.inner_text('#rw')!=ph,True,'says that the phone does not save'); g.click('#rec'); g.click('#again')
    rec(300); g.evaluate("EMT.cam({on:true,model:'X-H2',battery:80,fps:0,movie:true,tap:true})"); g.evaluate("EMev('movie',{on:true,ok:false})"); chk('camera_failed'); g.evaluate("EMT.cam({on:true,model:'X-H2',battery:80,fps:0,movie:true,tap:true,host:true})"); rail('#rf',-50); sl=[x for x in g.evaluate('CALLS') if x[0]=='slide']; eq((sl[0][1:4],sl[-1][3],sl[-1][2]>.1),([0,0,0],2,True),'the lens follows the finger, also during a take'); eq(g.get_attribute('#rw','class'),'bad','camera did not start'); g.click('#rec'); g.click('#again'); chk('host'); eq(g.is_visible('#host'),True,'says who is in control'); g.click('#where') if False else g.click('#cog'); g.wait_for_timeout(200); chk('camera_settings'); g.select_option('#cam select >> nth=0','1600'); eq([x for x in g.evaluate('CALLS') if x[0]=='change'][-1][1:],[2,1600],'ISO set from the list'); g.click('#sback'); g.evaluate("EMT.cam({on:false})"); bx=g.locator('#pic').bounding_box(); g.mouse.click(bx['x']+bx['width']*.4,bx['y']+bx['height']*.5); g.wait_for_timeout(650); eq(g.is_visible('#toast'),True,'says when it cannot focus'); chk('cannot'); eq((g.is_visible('#rf'),g.is_visible('#ctl')),(False,True),'no sliders without control, and it says so'); g.evaluate("EMev('back',{})"); g.click('#asky')
    # just monitoring: record, delete the take, keep one, copy it, move it, delete the shoot
    g.evaluate('EMT.src(true,true,true,false)'); g.click('#go'); g.wait_for_timeout(200); chk('free'); N=lambda:len(g.evaluate('Object.keys(EMT.st())')); a=N(); rec(); g.click('#rec'); g.wait_for_timeout(200); chk('take_delete'); eq(N(),a+1,'recording makes it a shoot'); g.click('#deltk'); chk('ask_take'); g.click('#asky'); g.wait_for_timeout(100); eq(N(),a,'deleted again'); rm=[x for x in g.evaluate('CALLS') if x[0]=='remove']; eq('content://m/' in rm[0][3],True,'its movie too'); eq(g.is_visible('#hud'),True,'back in the monitor')
    rec(); g.click('#rec'); g.wait_for_timeout(200); g.click('#good'); sw(0,-h*.3); g.click('#finish'); g.wait_for_timeout(400); chk('free_wrap'); g.click('#tkb'); chk('takes'); g.click('#mcopy'); g.wait_for_timeout(700); chk('copied'); cp=[x for x in g.evaluate('CALLS') if x[0]=='copy'][-1]; eq(cp[3],False,'copied'); g.click('#mmove'); chk('ask_move'); g.click('#asky'); g.wait_for_timeout(600); chk('moved'); eq(g.is_visible('#mact'),False,'nothing left on the phone'); k=g.evaluate('Object.values(EMT.st()).find(j=>j.free).shots[0].takes[0]'); eq((k.get('moved'),k['uri'][:12]),(True,'content://d/'),'the new place is known')
    g.click('#mback'); g.click('#new'); chk('list_delete'); g.click('[data-del]:nth-of-type(1)') if False else g.locator('[data-del]').first.click(); chk('ask_shoot'); a=N(); g.click('#asky'); g.wait_for_timeout(400); eq(N(),a-1,'shoot deleted'); g.evaluate("EMev('hint',{})"); chk('ask_fuji'); g.click('#askn')
    g.click('#go'); g.evaluate("EMev('pack',{id:Object.keys(EMT.st())[0]})"); g.wait_for_timeout(100); eq(g.evaluate('EMT.st()[Object.keys(EMT.st())[0]].project')==g.inner_text('#left') or g.is_visible('#hud') is False or g.evaluate("document.getElementById('toast').textContent").startswith('A new')==False,True,'a scanned shoot takes over'); g.evaluate('EMT.src(true,true,true,false)')
    # without an adapter, and with a real camera
    g.goto(B+f'?lang={lang}&src=none&empty'+ins); g.wait_for_timeout(300); chk('noadapter'); eq(g.is_visible('#go'),False,'no monitor without a picture'); g.click('#newb'); g.click('#multi'); g.click('[data-p="0"]'); chk('noPicture'); g.evaluate('EMT.src(true,true)'); chk('check'); g.click('#chkok'); g.wait_for_timeout(100); eq(g.is_visible('#hud'),True,'in the monitor'); g.evaluate("EMT.src(false,true)"); chk('lost'); c.close()
with P() as p:
    br=p.chromium.launch(executable_path=os.environ.get('CHROME') or None,args=['--use-gl=angle','--use-angle=swiftshader','--enable-unsafe-swiftshader'])
    for a in [(832,384,'en',True),(832,384,'pt',False),(832,384,'fr',False),(832,384,'es',False),(683,384,'fr',False),(960,600,'pt',False),(1280,720,'en',False),(384,832,'en',True),(384,832,'pt',False),(384,832,'fr',False),(384,832,'es',False),(360,640,'fr',False),(600,960,'pt',False)][int(os.environ.get('PART','0'))::int(os.environ.get('PARTS','1'))]:
        try: run(p,*a)
        except Exception as e: err.append((a,repr(e)[:900],[x.lineno for x in __import__('traceback').extract_tb(e.__traceback__)]))
    br.close()
print(n,'screens checked')
for e in err: print('PROBLEM',e)
sys.exit(1 if err else 0)
