'use strict';
/* The screens and gestures. The picture itself is drawn under this page by the phone (see Engine.java). EM is the bridge to it. */
const $=i=>document.getElementById(i),T=LANG.t;
const esc=s=>String(s==null?'':s).replace(/[&<>"']/g,c=>'&#'+c.charCodeAt(0)+';');
const TOOLS=['Waveform','False color','Picture','Peaking','Punch-in'];
const CURVES=[['flog2c','Fujifilm F-Log2 C'],['flog2','Fujifilm F-Log2'],['flog','Fujifilm F-Log'],['slog3','Sony S-Log3 (S-Gamut3.Cine)'],['clog3','Canon C-Log3 (Cinema Gamut)'],['vlog','Panasonic V-Log'],['nlog','Nikon N-Log'],['rec709','No log, normal picture']];
const logName=k=>k==='rec709'?T('No log'):(CURVES.find(c=>c[0]===k)||CURVES[0])[1].replace(/^\w+ /,'').replace(/ \(.*/,'');
let ST=JSON.parse(EM.state()),S=Object.assign(ST.settings,{fill:false}),shoot=null,mode='',client=false;
let src=ST.source||{on:false},cam=ST.camera||{on:false};
/* ---------- picture ---------- */
let rect={x:0,y:0,w:1,h:1};
const W={a:2,b:2,p:0,d:1,fc:0,pk:0,zx:.5,zy:.5,z:1};let gq=0;
const SHARP={strict:3,normal:2,loose:1};
const draw=()=>{if(!gq)gq=requestAnimationFrame(()=>{gq=0;EM.gl(W.a,W.b,W.p,W.d,W.fc,W.pk,W.zx,W.zy,W.z,SHARP[S.peak]||2)})};
/* The phone and the camera turn separately. "turn" is how many quarters the camera's picture must be turned to stand upright, "pillar" a camera that sends a vertical picture by itself. */
let turn=0,pillar=false,I=Object.assign({l:0,t:0,r:0,b:0,k:0},ST.insets);
const RATIO={'9:16':9/16,'4:5':.8,'1:1':1,'16:9':16/9,'2.39':2.39,Full:0};
const tall=()=>innerHeight>innerWidth;
const whole=()=>{const a=src.a||16/9;return turn%2?1/a:a};                                               /* the shape of the full upright picture */
const wanted=()=>{const f=(shoot&&shotNow()||{}).f,r=RATIO[f]||16/9;return f==='Full'&&!pillar?whole():r>1.7&&(whole()<1||pillar)?9/16:r};   /* the shape of the finished shot */
const lab=f=>f==='Full'?T('No frame'):f||'16:9';
const crop=(A,F)=>F<A?[F/A,1]:[1,A/F];
const layout=()=>{const w=innerWidth,h=innerHeight,v=tall(),A=whole(),F=wanted(),cut=client||pillar||(!!S.fill&&Math.abs(A-F)>.01),P=cut?F:A,c=cut?crop(A,F):[1,1],f=crop(A,F),b=document.body;b.classList.toggle('v',v);for(const k of'ltrbk')b.style.setProperty('--s'+k,I[k]+'px');
  const top=v?I.t:0,room=v&&!client?I.b+82:v?I.b:0,H=h-top-room,k=Math.min(w/P,H);rect={w:k*P,h:k};rect.x=(w-rect.w)/2;rect.y=v?top+(H-rect.h)*(P>1.2?.42:.5):(h-rect.h)/2;
  const s=$('pic').style;s.left=rect.x+'px';s.top=rect.y+'px';s.width=rect.w+'px';s.height=rect.h+'px';$('pic').classList.toggle('thin',!v&&rect.w<300);s.setProperty('--gap',rect.x-80-I.l+'px');
  const q=$('rec').style;q.right=v?'':Math.max(10,(rect.x-60)/2)+'px';const r2=$('ring2').style,under=h-rect.y-rect.h;r2.bottom=(v&&under>I.b+170?under-76:under+50)+'px';
  document.querySelector('.loc').style.aspectRatio=P;rails(w,h,v,room);EM.frame(rect.x/w,rect.y/h,rect.w/w,rect.h/h,v,turn,c[0],c[1],f[0],f[1],F);guide(A,F,cut);facing()};
/* what to do with the phone, and the way to correct the picture by hand */
let seenVert='',turnT;const facing=()=>{const F=wanted(),v=tall(),m=mode==='mon'&&shoot,key=turn+'/'+pillar+'/'+(shoot?shoot.i:'');$('vert').hidden=!(m&&F<.9&&!v&&(turn%2||pillar||S.fill)&&S.turn!=='wide'&&seenVert!==key);$('frame').hidden=!(m&&!client&&!pillar);$('frame').textContent=shoot?(shotNow().f==='Full'?'':T('Frame')+' ')+lab(shotNow().f):'';$('fit').hidden=!(m&&!client&&!pillar&&Math.abs(whole()-F)>.01);$('fit').textContent=T(S.fill?'Show the whole picture':'Fill with the frame');$('turn').hidden=!(m&&(turn||(v&&F<.9&&!pillar)));clearTimeout(turnT);turnT=setTimeout(()=>$('turn').hidden=true,7000)};
const goal={fc:0,pk:0},offT={};let raf=0,ft=0;
/* up in 30 ms, away in 240 ms, whatever the screen's refresh rate */
const step=now=>{const dt=Math.min(120,Math.max(0,now-ft));ft=now;raf=0;let more=false;for(const k of['fc','pk'])if(goal[k]!==W[k]){W[k]=goal[k]>W[k]?Math.min(1,W[k]+dt/30):Math.max(0,W[k]-dt/240);more=more||W[k]!==goal[k]}$('key').classList.toggle('self',W.fc>.3&&cur===2);draw();if(more)raf=requestAnimationFrame(step)};
const kick=()=>{if(!raf){ft=performance.now();raf=requestAnimationFrame(step)}};
const calm=()=>{goal.fc=goal.pk=0;kick()};
/* A tool comes up by itself when the camera changes and stays for as long as you are working: every sign that the change goes on (keep) holds it, and the time you chose begins after the last one. Also during a take. */
const STAY={short:2500,normal:4500,long:9000},stay=()=>STAY[S.stay]||4500,sign={},until={};
const pop=(k,label,keep)=>{const n=performance.now();if(!S.auto&&!sl||client||open||mode!=='mon'||(sl&&sl.k!==(k==='fc'?1:0)))return;if(keep&&!(goal[k]&&n-sign[k]<2500))return;sign[k]=n;until[k]=Math.max(until[k]||0,n+(keep?2500:stay()));goal[k==='fc'?'pk':'fc']=0;goal[k]=1;kick();if(cur===2&&!keep)say(label);clearTimeout(offT[k]);const f=()=>{const left=until[k]-performance.now();if(sl||left>20)offT[k]=setTimeout(f,sl?400:left);else{goal[k]=0;until[k]=0;kick()}};offT[k]=setTimeout(f,until[k]-n)};
/* ---------- monitor ---------- */
let cur=2,last=1,open=false,peek=false,rolling=false,tm,idleT,rt,rs=0,soundBad='',camFps=0;
const say=t=>{$('name').textContent=t;$('name').style.opacity=1;clearTimeout(tm);tm=setTimeout(()=>$('name').style.opacity=0,1700)};
const ticks=()=>[...$('ticks').children].forEach((e,k)=>e.classList.toggle('on',k===cur));
const show=i=>{W.a=W.b=i;W.p=0;for(let k=0;k<5;k++){$('o'+k).classList.toggle('on',k===i);$('o'+k).style.clipPath=''}$('edge').style.display='none';lens();draw()};
const go=i=>{if(i<0||i>4){bump(i<0?1:-1);return}if(i!==2)last=i;else if(cur!==2)last=cur;cur=i;show(i);ticks();say(T(TOOLS[i]))};
const bump=d=>{const s=$('hud').style;s.transition='transform .14s';s.transform=`translateX(${d*14}px)`;setTimeout(()=>s.transform='',140);EM.buzz(12);say(T(TOOLS[cur]))};
const guide=(A,F,cut)=>{const e=$('guide');if(!shoot||client||cut||mode!=='mon'||Math.abs(A-F)<.01){e.style.display='none';return}const s=F<A;e.className=s?'side':'';e.style.setProperty('--w',(s?1-F/A:1-A/F)/2*100+'%');e.style.display='block'};
const setClient=c=>{client=c;$('hud').hidden=c;$('rec').hidden=c;$('logo').hidden=!c;$('logo').textContent=S.name||'';ring();calm();if(c)W.z=1;show(c?2:cur);layout()};
const setList=o=>{open=o;if(o){calm();rows()}else $('addn').blur();layout();$('list').classList.toggle('on',o);document.body.classList.toggle('lo',o);if(o){const c=document.querySelector('#rows .cur');if(c)$('rows').scrollTop=c.offsetTop-$('rows').offsetTop-60}};
const wipe=(n,p,d)=>{W.a=cur;W.b=n;W.p=p;W.d=d;const k=100-p*100;for(let i=0;i<5;i++){$('o'+i).classList.toggle('on',i===cur||i===n);$('o'+i).style.clipPath=i===n?(d>0?`inset(0 ${k}% 0 0)`:`inset(0 0 0 ${k}%)`):(d>0?`inset(0 0 0 ${p*100}%)`:`inset(0 ${p*100}% 0 0)`)}$('edge').style.display=p>0&&p<1?'block':'none';$('edge').style.left=(d>0?p*100:k)+'%';draw()};
let wr=0;const glide=(n,from,to,d,done)=>{const t=performance.now(),f=x=>{const k=Math.min(1,Math.max(0,(x-t)/150));wipe(n,from+(to-from)*k,d);if(k<1)wr=requestAnimationFrame(f);else{wr=0;done()}};wr=requestAnimationFrame(f)};
const flip=()=>go(cur===2?last:2);
/* ---------- larger ---------- zoom is what is on the screen now, Punch-in is never less than 2.5 times */
const zoom=()=>cur===4&&!peek?Math.max(2.5,W.z):W.z,edgeOf=(v,z)=>Math.min(1-.5/z,Math.max(.5/z,v));
const lens=()=>{const z=zoom(),k=100/z,L=document.querySelector('.loc');W.zx=edgeOf(W.zx,z);W.zy=edgeOf(W.zy,z);L.hidden=z<=1||client;const l=$('loc').style;l.width=l.height=k+'%';l.left=(W.zx*100-k/2)+'%';l.top=(W.zy*100-k/2)+'%';$('zl').hidden=W.z<=1;$('zl').textContent=W.z.toFixed(1)+'x';};
/* a point of the screen as a place in the whole picture, 0..1 */
const spot=(x,y)=>{const z=zoom();return [W.zx*(z>1)+.5*(z<=1)+((x-rect.x)/rect.w-.5)/z,W.zy*(z>1)+.5*(z<=1)+((y-rect.y)/rect.h-.5)/z]};
const zoomAt=(x,y)=>{W.zx=(x-rect.x)/rect.w;W.zy=(y-rect.y)/rect.h;lens();draw()};
const unzoom=()=>{W.z=1;lens();draw()};
const poke=()=>{facing();$('idle').hidden=true;clearTimeout(idleT);if(mode==='mon'&&!rolling&&S.remind)idleT=setTimeout(()=>{if(mode==='mon'&&!rolling&&!open&&!client)$('idle').hidden=false},25000)};
/* ---------- fingers ----------
   one finger: tap focuses, sideways changes the tool, up the shots, down the client view, holding shows the clean picture
   two fingers: larger and smaller, and moving about. While it is larger one finger moves about too. Double tap: larger here, and back. */
let s=null,tapT=0,tapP=null,hold,sl=null,two=null;const F2=new Map();
const pd=e=>{if(mode!=='mon'||e.target.closest('button,#list,.scr,.rail,#ask'))return;F2.set(e.pointerId,[e.clientX,e.clientY]);
 if(F2.size===2&&!client&&!open){clearTimeout(hold);clearTimeout(aft);tapT=0;$('fbox').hidden=true;if(wr){cancelAnimationFrame(wr);wr=0}s=null;peek=false;show(cur);const [a,b]=[...F2.values()],mx=(a[0]+b[0])/2,my=(a[1]+b[1])/2;two={d:Math.max(20,Math.hypot(a[0]-b[0],a[1]-b[1])),z:zoom(),at:spot(mx,my)};return}
 if(s||two)return;poke();if(open){setList(false);return}if(wr){cancelAnimationFrame(wr);wr=0;show(cur)}
 s={x:e.clientX,y:e.clientY,t:e.timeStamp,id:e.pointerId,ax:'',p:0,zx:W.zx,zy:W.zy};clearTimeout(hold);hold=setTimeout(()=>{if(s&&!s.ax&&!client&&cur!==2){peek=true;show(2);say(T('Clean picture'))}},320)};
const pm=e=>{if(F2.has(e.pointerId))F2.set(e.pointerId,[e.clientX,e.clientY]);
 if(two){if(F2.size<2)return;const [a,b]=[...F2.values()],mx=(a[0]+b[0])/2,my=(a[1]+b[1])/2,z=Math.min(8,Math.max(1,two.z*Math.hypot(a[0]-b[0],a[1]-b[1])/two.d));W.z=z<1.06?1:z;const k=zoom();W.zx=two.at[0]-((mx-rect.x)/rect.w-.5)/k;W.zy=two.at[1]-((my-rect.y)/rect.h-.5)/k;lens();draw();return}
 if(!s||e.pointerId!==s.id||peek)return;const dx=e.clientX-s.x,dy=e.clientY-s.y;
 if(!s.ax){if(Math.hypot(dx,dy)<10)return;s.ax=W.z>1&&!client?'pan':Math.abs(dx)>Math.abs(dy)?'x':'y';clearTimeout(hold)}
 if(s.ax==='pan'){const z=zoom();W.zx=s.zx-dx/rect.w/z;W.zy=s.zy-dy/rect.h/z;lens();draw();return}
 if(s.ax==='x'&&!client){const d=dx>0?1:-1,n=cur-d;if(n<0||n>4){show(cur);return}s.p=Math.min(1,Math.abs(dx)/rect.w*1.5);wipe(n,s.p,d);say(T(TOOLS[n]))}};
const pu=e=>{F2.delete(e.pointerId);if(two){if(!F2.size)two=null;return}if(!s||e.pointerId!==s.id)return;clearTimeout(hold);const g=s,dx=e.clientX-g.x,dy=e.clientY-g.y,dt=Math.max(1,e.timeStamp-g.t),off=e.type==='pointercancel';s=null;
 if(peek){peek=false;show(cur);say(T(TOOLS[cur]));return}
 if(g.ax==='pan')return;
 if(g.ax==='x'){if(client)return;const d=dx>0?1:-1,n=cur-d;if(n<0||n>4){bump(d);return}const yes=!off&&(Math.abs(dx)>rect.w*.25||(Math.abs(dx)>24&&Math.abs(dx)/dt>.35));glide(n,g.p,yes?1:0,d,()=>{if(yes)go(n);else{show(cur);say(T(TOOLS[cur]))}});return}
 if(off)return;if(g.ax==='y'){if(Math.abs(dy)<34||rolling)return;if(client){if(dy<0)setClient(false)}else if(dy<0)setList(true);else setClient(true);return}
 if(client)return;const near=tapP&&Math.hypot(e.clientX-tapP[0],e.clientY-tapP[1])<60;
 if(e.timeStamp-tapT<320&&near){tapT=0;$('fbox').hidden=true;if(cur===4)go(2);else if(W.z>1)unzoom();else{const q=spot(e.clientX,e.clientY);W.z=2.5;W.zx=q[0];W.zy=q[1];lens();draw()}}
 else{tapT=e.timeStamp;tapP=[e.clientX,e.clientY];focusTap(e.clientX,e.clientY)}};
addEventListener('pointerdown',pd);addEventListener('pointermove',pm);addEventListener('pointerup',pu);addEventListener('pointercancel',pu);addEventListener('contextmenu',e=>e.preventDefault());
$('zl').onclick=unzoom;$('frame').onclick=()=>{const k=Object.keys(RATIO),x=shotNow();x.f=S.f=k[(k.indexOf(x.f||'16:9')+1)%k.length];EM.settings(JSON.stringify(S));save();W.z=1;lens();bar();layout();poke();if(x.f!=='Full'&&Math.abs(whole()-wanted())<.01)toast(T('The camera sends exactly this frame, so there is nothing outside it.'))};$('fit').onclick=()=>{S.fill=!S.fill;EM.settings(JSON.stringify(S));W.z=1;lens();layout();poke()};
/* ---------- touch to focus ---------- */
let fT,aft,whyT=0;
const tellWhy=(r,now)=>{if(r==='ask'){useFuji();return}const n=performance.now();if(!now&&n-whyT<15000)return;whyT=n;toast(T(r),7000)};
const focusTap=(x,y)=>{const a=(x-rect.x)/rect.w,b=(y-rect.y)/rect.h;if(a<0||a>1||b<0||b>1||src.sample||!src.on)return;const f=$('fbox'),[u,v]=spot(x,y);clearTimeout(aft);
 const r=EM.tap(u,v,false);if(r){f.hidden=true;aft=setTimeout(()=>{if(!rolling)tellWhy(r)},340);return}      /* a second tap may follow */
 f.className='';f.hidden=true;void f.offsetWidth;f.style.left=a*100+'%';f.style.top=b*100+'%';f.hidden=false;EM.buzz(12);clearTimeout(fT);fT=setTimeout(()=>f.hidden=true,3500)};
/* ---------- the sliders for focus and exposure ----------
   Up is farther away or brighter. A slow finger moves the lens finely, a fast one takes it far. They are there only when the phone can really change something. */
const can=k=>src.sample||(src.on&&(cam.on||!!(k?src.expo:src.lens))),railOff=[false,false];let railH=200,ctlT;
const rails=(w,h,v,room)=>{const on=mode==='mon'&&!client&&!open&&!!shoot;[$('rf'),$('re')].forEach((e,k)=>{e.hidden=!(on&&can(k));e.classList.toggle('no',railOff[k]);const free=v?h-room-rect.y-rect.h:0,q=e.style,below=v&&free>130;const H=below?Math.min(300,free-24):Math.min(v?320:260,rect.h*.62);railH=H;$('pic').classList.toggle('under',!!below);q.height=H+'px';q.top=(below?rect.y+rect.h+(free-H)/2:rect.y+(rect.h-H)*(v?.6:.5))+'px';
  q.left=(k?(!v&&rect.x>=200?rect.x+rect.w+4:Math.min(rect.x+rect.w-62,v?1e4:w-Math.max(10,(rect.x-60)/2)-128)):!v&&rect.x-I.l>=66?rect.x-62:Math.max(I.l,rect.x)+4)+'px'});$('key').style.left=!$('rf').hidden&&!$('pic').classList.contains('under')&&(v||rect.x-I.l<66)?'72px':''};
const pull=k=>{sl={k,v:0,q:0,far:0};dial(k,'',-1);if(src.sample){sl.f=+$('foc').value;sl.e=+$('exp').value;pop(k?'fc':'pk','');return}const r=src.on?EM.slide(k,0,0,S.slide||'auto'):'';if(r){sl=null;$('dial').hidden=true;tellWhy(r,true);return}pop(k?'fc':'pk','')};
const pullTo=far=>{const v=sl.k?Math.round(far/24):far/railH*(S.flip?-1:1);if(sl.k&&v!==sl.v)EM.buzz(8);sl.v=v;if(src.sample){if(sl.k)$('exp').value=sl.e+v/3;else $('foc').value=sl.f+v*2.4;const f=+$('foc').value,e=+$('exp').value;EM.sample(f,e);dial(sl.k,sl.k?(e>0?'+':'')+e.toFixed(1)+' EV':'',sl.k?(e+3)/5:f/4)}else if(!sl.q)sl.q=requestAnimationFrame(()=>{if(sl){sl.q=0;EM.slide(sl.k,sl.v,1,'')}});pop(sl.k?'fc':'pk','')};
const pullEnd=()=>{if(!sl)return;const o=sl;sl=null;if(o.q)cancelAnimationFrame(o.q);if(!src.sample)EM.slide(o.k,o.v,2,'');pop(o.k?'fc':'pk','');clearTimeout(dialT);dialT=setTimeout(()=>$('dial').hidden=true,1100)};
[$('rf'),$('re')].forEach((e,k)=>{let g=null,at=0;const tick=e.querySelector('u');e.onpointerdown=x=>{x.preventDefault();x.stopPropagation();if(g||sl||mode!=='mon')return;poke();try{e.setPointerCapture(x.pointerId)}catch{}g={id:x.pointerId,y:x.clientY,t:x.timeStamp,m:0,far:0,go:false};e.classList.add('on')};
 e.onpointermove=x=>{if(!g||x.pointerId!==g.id)return;const d=g.y-x.clientY,ms=Math.max(1,x.timeStamp-g.t);if(!d)return;g.y=x.clientY;g.t=x.timeStamp;g.m+=Math.abs(d);if(!g.go){if(g.m<4)return;g.go=true;pull(k);railOff[k]=!sl;e.classList.toggle('no',!sl)}if(!sl||sl.k!==k)return;const v=Math.abs(d)/ms;g.far+=d*(k?1:Math.min(1.5,.35+v*1.3));at-=d;tick.style.transform=`translateY(${(at%12).toFixed(1)}px)`;pullTo(g.far)};
 e.onpointerup=e.onpointercancel=x=>{if(!g||x.pointerId!==g.id)return;if(x.type==='pointerup')e.onpointermove(x);const went=g.go;g=null;e.classList.remove('on');if(went){if(sl&&sl.k===k)pullEnd()}else say(T('Slide up or down'))}});
/* when the picture comes in but the phone cannot change anything, one line says so and explains */
const control=()=>{const none=src.on&&!src.sample&&!can(0)&&!can(1);clearTimeout(ctlT);$('ctl').hidden=!none;if(none)ctlT=setTimeout(()=>$('ctl').hidden=true,12000)};
$('ctl').onclick=()=>{$('ctl').hidden=true;const r=EM.reason();if(r)tellWhy(r,true)};
let dialT;const dial=(k,t,at)=>{clearTimeout(dialT);$('dial').hidden=false;$('dn').textContent=T(k?'Exposure':'Focus');$('dt').textContent=t;$('dm').hidden=at<0;$('dm').style.left=at*100+'%';if(!sl)dialT=setTimeout(()=>$('dial').hidden=true,1100)};
/* ---------- where a take is saved ---------- */
const where=()=>src.rec&&cam.on&&cam.movie?['Phone and camera','Saving on the phone and in the camera']:src.rec?['Phone','Saving on the phone']:src.sample?['Practice','Practice, nothing is saved']:cam.on&&cam.movie?['Camera','Recording in the camera']:['Camera only','The phone saves nothing. Press record on the camera.'];
const place=()=>{const w=where();$('where').textContent=T(w[0]);if(!rolling){$('rw').textContent=T(w[1]);$('rw').className=''}};
const rwBad=t=>{$('rw').textContent=T(t);$('rw').className='bad';EM.buzz(200)};
/* ---------- practice picture ---------- */
const ring=()=>{$('ring2').hidden=true};      /* the values of the practice picture; the sliders at the sides move them */
$('foc').oninput=$('exp').oninput=()=>{poke();EM.sample(+$('foc').value,+$('exp').value)};
/* ---------- shoots ---------- */
const screen=n=>{mode=n;for(const i of['start','chk','take','wrap','sett','newsh','media'])$(i).hidden=i!==n;const m=n==='mon';$('hud').hidden=!m||rolling;$('fbox').hidden=true;$('dial').hidden=true;$('rec').hidden=!m;if(!m){clearTimeout(idleT);setListQuiet()}ring();place();EM.mode(n);layout()};
const setListQuiet=()=>{open=false;$('list').classList.remove('on');document.body.classList.remove('lo')};
const shotNow=()=>shoot.shots[shoot.i]||shoot.shots[0];
const save=()=>{if(shoot&&!(shoot.free&&!anyTake()))EM.save(JSON.stringify(shoot))};
const iso=t=>{const d=new Date(t),p=(n,k=2)=>String(n).padStart(k,'0');return `${d.getFullYear()}-${p(d.getMonth()+1)}-${p(d.getDate())}T${p(d.getHours())}:${p(d.getMinutes())}:${p(d.getSeconds())}.${p(d.getMilliseconds(),3)}`};
const mmss=t=>Math.floor(t/60)+':'+String(Math.floor(t%60)).padStart(2,'0');
const nid=()=>Date.now().toString(36)+Math.random().toString(36).slice(2,6);
const PRE=[['Interview',25,'16:9'],['Reel',50,'9:16'],['B-roll',100,'16:9']];
const setText=x=>x.fps?`${x.fps}p  ${x.f}`:x.f;
const anyTake=()=>shoot.shots.some(x=>x.takes.length);
const BIN='<svg viewBox="0 0 20 20" aria-hidden="true"><path d="M3 5.5h14M8 5V3h4v2M5 5.5l.8 12h8.4l.8-12M8.3 8.5v6M11.7 8.5v6"/></svg>';
$('pres').innerHTML=PRE.map((p,i)=>`<button class="b" data-p="${i}">${esc(T(p[0]))}, ${p[1]}p${p[2]==='16:9'?'':', '+p[2]}</button>`).join('');
const start=()=>{shoot=null;const L=JSON.parse(EM.shoots());
 $('packs').innerHTML=L.map(x=>`<div class="p"><button class="b" data-id="${esc(x.id)}"><span>${esc(x.project||T('Shoot'))}<small>${esc([x.finished?T('Finished'):x.started?T('Continue'):x.studio?T('From Production Studio'):'',x.done+' / '+x.total].filter(Boolean).join(', '))}</small></span></button><button class="del" data-del="${esc(x.id)}" aria-label="${esc(T('Delete'))}">${BIN}</button></div>`).join('')||`<p class="msg">${esc(T('Shoots you send from Production Studio appear here.'))}</p>`;
 srcText();screen('start')};
$('packs').onclick=e=>{const x=e.target.closest('[data-del]');if(x){delShoot(x.dataset.del);return}const b=e.target.closest('[data-id]');if(b)openShoot(b.dataset.id)};
const delShoot=id=>{const j=JSON.parse(EM.load(id)||'{"shots":[]}'),K=j.shots.flatMap(x=>x.takes),m=K.filter(k=>k.uri&&!k.moved);ask(T('Delete "{0}"? Takes: {1}. Movies on this phone: {2}. This cannot be undone. Copies on a drive stay.',j.project||T('Shoot'),K.length,m.length),T('Delete'),()=>{EM.remove(id,'',JSON.stringify(uris(m)),true);setTimeout(()=>{if(mode==='start')start()},250)})};
/* ---------- the takes of a shoot, and where their movies are ---------- */
let afterPick=null,copying=0;
const allTakes=()=>shoot.shots.flatMap(x=>x.takes.map(k=>({x,k})));
const media=()=>{const L=allTakes(),on=L.filter(o=>o.k.uri&&!o.k.moved);
 $('mact').hidden=!on.length;$('mcopy').disabled=$('mmove').disabled=copying>0;
 $('mrows').innerHTML=L.map((o,i)=>{const k=o.k,w=k.moved?T('on the drive'):k.uri?T(k.copied?'on the phone and the drive':'on the phone'):T('no movie on the phone');return `<div>${k.still?`<img src="${esc(EM.stillUrl(shoot.id,k.still))}" alt="">`:'<i class="noimg"></i>'}<b>${esc(o.x.n)}, ${esc(T('Take').toLowerCase())} ${k.k}<small>${esc([mmss(k.sec),k.mb?k.mb+' MB':'',w].filter(Boolean).join(', '))}</small></b>${k.uri?`<button class="b" data-play="${i}">${esc(T('Play'))}</button>`:''}<button class="del" data-deltk="${i}" aria-label="${esc(T('Delete'))}">${BIN}</button></div>`}).join('')||`<p class="msg">${esc(T('Nothing recorded yet'))}</p>`;if(!copying)$('mmsg').textContent='';screen('media')};
$('mback').onclick=()=>{if(anyTake())wrap();else start()};
$('mrows').onclick=e=>{const p=e.target.closest('[data-play]'),d=e.target.closest('[data-deltk]'),L=allTakes();if(p)EM.play(L[p.dataset.play].k.uri);else if(d){const o=L[d.dataset.deltk];ask(T(o.k.moved?'Delete this take from the list? The movie on the drive stays.':'Delete this take? This cannot be undone.'),T('Delete'),()=>{dropTake(o.x,o.k);media()})}};
/* the newest answer of the phone decides, and a take is marked only when its copy was checked */
let copyIds={};
const copyTakes=(K,move,quiet,into)=>{K=K.filter(k=>k.uri&&!k.moved);if(!K.length)return;const [id,name]=into||[shoot.id,shoot.project],go=()=>{copying++;K.forEach((k,i)=>copyIds[k.uri]=[id,k.start,quiet]);EM.carry(name,JSON.stringify(K.map(k=>({key:k.uri,uri:k.uri,name:k.file}))),move);if(mode==='media'){$('mcopy').disabled=$('mmove').disabled=true;$('mmsg').textContent=T('Copying...')}};
 if(EM.driveName()||quiet)go();else{afterPick=go;EM.pickDrive()}};
const mark=(id,at,f)=>{if(shoot&&shoot.id===id){const o=allTakes().find(o=>o.k.start===at);if(!o)return false;f(o.k);save();return true}else{const t=EM.load(id);if(!t)return false;const j=JSON.parse(t);for(const x of j.shots)for(const k of x.takes)if(k.start===at)f(k);EM.save(JSON.stringify(j));return true}};
const copyNews=d=>{if(d.part!=null){if(mode==='media')$('mmsg').textContent=T('Copying... {0}%',d.part);return}
 if(d.end){copying=Math.max(0,copying-1);const t=d.failed?T(d.error||'The drive is not connected. The takes stay on the phone.'):T(d.move?'Moved and checked: {0}':'Copied and checked: {0}',d.done);if(mode==='media'){media();$('mmsg').textContent=t}else if(d.failed)toast(t);else if(mode==='take')$('tksave').textContent=t;return}
 const w=copyIds[d.key];if(d.ok&&w)mark(w[0],w[1],k=>{k.copied=true;if(d.moved){k.moved=true;k.uri=d.uri}})};
const askDrive=move=>{const K=allTakes().map(o=>o.k).filter(k=>k.uri&&!k.moved);if(move)ask(T('Move {0} takes to the drive? Each one is removed from the phone only after its copy is checked.',K.length),T('Move'),()=>copyTakes(K,true));else copyTakes(K,false)};
$('mcopy').onclick=()=>askDrive(false);$('mmove').onclick=()=>askDrive(true);$('msend').onclick=()=>EM.send(JSON.stringify(uris(allTakes().map(o=>o.k))));
const openShoot=id=>{const t=EM.load(id);if(!t){toast(T('This shoot could not be opened.'));start();return}shoot=JSON.parse(t);shoot.i=Math.min(shoot.i||0,shoot.shots.length-1);const n=shoot.shots.findIndex(x=>!x.done);if(n>=0&&shotNow().done)shoot.i=n;if(shoot.multi==null)shoot.multi=$('multi').checked;EM.use(shoot.id,shoot.log||S.curve);camFps=0;check()};
$('newb').onclick=()=>screen('newsh');$('nback').onclick=()=>start();
/* just the picture: no plan, no questions. It becomes a shoot only when something is recorded. */
const monitor=()=>{const d=iso(new Date);shoot={format:1,id:nid(),project:T('Shoot')+' '+d.slice(0,10)+' '+d.slice(11,16).replace(':','.'),studio:false,free:true,log:S.curve,multi:false,open:true,i:0,shots:[{id:nid(),n:T('Shot')+' 1',fps:0,f:S.f||'16:9',takes:[],done:false}]};EM.use(shoot.id,shoot.log);camFps=0;enter(T(TOOLS[2]))};
$('go').onclick=monitor;
$('pres').onclick=e=>{const b=e.target.closest('[data-p]');if(!b)return;const p=PRE[b.dataset.p],d=new Date();
 shoot={format:1,id:nid(),project:T(p[0])+' '+iso(d).slice(0,10),studio:false,log:S.curve,multi:$('multi').checked,open:true,preset:p,i:0,shots:[{id:nid(),n:T('Shot')+' 1',fps:p[1],f:p[2],takes:[],done:false}]};save();EM.use(shoot.id,shoot.log);camFps=0;check()};
$('qr').onclick=()=>EM.scan();
/* ---------- ready check: only what needs a hand ---------- */
const check=()=>{const x=shotNow(),li=[];let ok=true;
 if(!src.on){li.push([1,T('Plug in the capture adapter or the camera.')]);ok=false}
 if(src.on&&!src.sample){li.push([cam.on&&cam.fps?+(cam.fps!==x.fps):1,T('Camera at {0}p',x.fps)]);if((shoot.log||S.curve)!=='rec709')li.push([1,T('Recording in {0}',logName(shoot.log||S.curve))]);
  if(!src.rec&&!(cam.on&&cam.movie))li.push([1,T('The phone does not save the takes. Put a card in the camera and record there.')]);if(src.rec)li.push([+(src.free<5),T('Takes are saved on the phone, {0} GB free',src.free)]);
  if(cam.on&&cam.battery>0)li.push([+(cam.battery<25),T('Camera battery {0}%',cam.battery)]);
  if(shoot.multi)li.push([1,T('Timecode set to the current time, Free Run, on every camera and recorder')])}
 if(ok&&!li.some(l=>l[0])){enter(T('Ready'));return}
 $('chkt').textContent=ok?T('Check the camera'):T('No picture yet');$('oks').innerHTML=li.map(l=>`<li class="${l[0]?'bad':''}">${esc(l[1])}</li>`).join('');
 $('chkok').textContent=ok?T('It is set'):T('Use the practice picture');$('chkno').textContent=T('Back');screen('chk')};
$('chkok').onclick=()=>{if(!src.on){EM.practice(true);return}camFps=shotNow().fps;enter(T('Ready'))};$('chkno').onclick=()=>start();
const bar=()=>{const x=shotNow(),k=shoot.shots.length;$('shot').textContent=(shoot.open?'':`${shoot.i+1} / ${k}   `)+x.n;$('set').textContent=setText(x)};
const enter=m=>{shoot.started=true;screen('mon');cur=2;show(2);ticks();bar();say(m);need();layout();poke();save()};
const need=()=>{const x=shotNow(),b=$('need'),real=src.on&&!src.sample;const at=cam.on&&cam.fps?cam.fps:camFps;b.hidden=!(real&&x.fps&&at&&at!==x.fps);b.textContent=T('Set the camera to {0}p',x.fps)};
$('need').onclick=()=>{camFps=shotNow().fps;need()};$('idle').onclick=poke;$('snd').onclick=()=>$('snd').hidden=true;
$('vert').onclick=()=>{seenVert=turn+'/'+pillar+'/'+shoot.i;facing()};$('turn').onclick=()=>{turn={0:1,1:3,2:0,3:0}[turn];layout();poke()};
/* ---------- recording ---------- */
const recOn=fromCam=>{if(rolling||(mode!=='mon'&&!(mode==='take'&&fromCam)))return;if(mode==='take')screen('mon');if(client)setClient(false);if(open)setList(false);if(wr){cancelAnimationFrame(wr);wr=0}s=null;pullEnd();place();rolling=true;soundBad='';saveBad='';show(cur);clearTimeout(idleT);$('idle').hidden=true;$('snd').hidden=true;$('hud').hidden=true;$('roll').hidden=false;$('rec').classList.add('on');rs=Date.now();$('tc').textContent='0:00';rt=setInterval(()=>$('tc').textContent=mmss((Date.now()-rs)/1000),250);EM.buzz(30);const x=shotNow();EM.rec(true,!!fromCam,`${shoot.project||T('Shoot')} - ${x.n} - ${T('Take').toLowerCase()} ${x.takes.length+1}`);stillAt=x.id+'_'+(x.takes.length+1)+'.jpg';stillT=setTimeout(()=>{stillT=0;EM.still(shoot.id,stillAt)},1000)};let stillT=0,stillAt='';
const recOff=fromCam=>{if(!rolling)return;rolling=false;clearInterval(rt);if(stillT){clearTimeout(stillT);stillT=0;EM.still(shoot.id,stillAt)}const en=Date.now(),x=shotNow();$('rec').classList.remove('on');$('roll').hidden=true;EM.buzz(30);EM.rec(false,!!fromCam,'');
 x.takes.push({k:x.takes.length+1,start:iso(rs),end:iso(en),sec:Math.round((en-rs)/100)/10,good:false,flag:soundBad,still:stillAt});saving=x.takes[x.takes.length-1];savingIn=[shoot.id,shoot.project];$('tksave').textContent=saveBad?'':src.rec?T('Saving...'):'';save();$('tkname').textContent=T('{0}, take {1}, {2}',x.n,x.takes.length,mmss((en-rs)/1000));$('tkflag').textContent=[saveBad,soundBad].filter(Boolean).map(t=>T(t)).join(' ');screen('take')};
let saving=null,savingIn=['',''],saveBad='';
const toggle=()=>rolling?recOff():recOn();
let ht=0,hf=0;const hr=$('rec'),hring=v=>$('ring').style.strokeDasharray=v+' 100';
const hstop=()=>{clearTimeout(ht);cancelAnimationFrame(hf);ht=hf=0;hring(0)};
hr.onpointerdown=e=>{e.preventDefault();if(e.target.id==='where'&&!rolling){sfrom='mon';settings();return}try{hr.setPointerCapture(e.pointerId)}catch{}if(rolling){recOff();return}hstop();const t=performance.now(),f=x=>{hring(Math.min(100,Math.max(0,(x-t)/3.8)));hf=requestAnimationFrame(f)};hf=requestAnimationFrame(f);ht=setTimeout(()=>{hstop();recOn()},380)};
hr.onpointerup=hr.onpointercancel=()=>{if(ht){hstop();if(!rolling)say(T('Hold to record'))}};
hr.onkeydown=e=>{if(e.key==='Enter'||e.key===' ')toggle()};
$('again').onclick=()=>{enter(T('Take {0}',shotNow().takes.length+1))};
/* a take made by mistake, or a test */
const uris=L=>L.map(k=>k.uri).filter(Boolean);
const dropTake=(x,k)=>{x.takes=x.takes.filter(q=>q!==k);k.gone=true;if(!x.takes.some(q=>q.good))x.done=false;EM.remove(shoot.id,k.still||'',JSON.stringify(k.moved?[]:uris([k])),false);if(shoot.free&&!anyTake())EM.remove(shoot.id,'','[]',true);else save()};
$('deltk').onclick=()=>{const x=shotNow(),k=x.takes[x.takes.length-1];ask(T('Delete this take? This cannot be undone.'),T('Delete'),()=>{dropTake(x,k);enter(T('Take deleted'))})};
$('good').onclick=()=>{const x=shotNow(),k=x.takes[x.takes.length-1];if(k)k.good=true;x.done=true;
 if(shoot.open){const p=shoot.preset,n=shoot.shots.length+1;shoot.shots.push({id:nid(),n:T('Shot')+' '+n,fps:x.fps,f:x.f,takes:[],done:false});shoot.i=n-1;save();enter(shotNow().n);return}
 let n=shoot.shots.findIndex((y,i)=>i>shoot.i&&!y.done);if(n<0)n=shoot.shots.findIndex(y=>!y.done);if(n<0){save();wrap();return}pick(n)};
const pick=n=>{const was=shotNow().fps;shoot.i=n;const x=shotNow();if(!camFps)camFps=was;save();enter(x.n)};
/* ---------- shotlist ---------- */
const real=()=>shoot.shots.filter(x=>!(shoot.open&&!x.takes.length));
const rows=()=>{const n=shoot.shots.filter(x=>!x.done).length;$('finish').textContent=T(shoot.free&&!anyTake()?'Start screen':'Finish shoot');$('fmt').hidden=$('fmtn').hidden=!shoot.open;$('fmtn').textContent=T('Only a guide on the screen. The recording always keeps the whole picture.');$('fmt').innerHTML=Object.keys(RATIO).map(k=>`<button data-f="${k}" class="${k===shotNow().f?'on':''}">${lab(k)}</button>`).join('');$('left').textContent=shoot.open?shoot.project:n===1?T('1 shot to go'):n?T('{0} shots to go',n):T('Every shot is done');
 $('rows').innerHTML=shoot.shots.map((x,i)=>`<button data-i="${i}" class="${i===shoot.i?'cur ':''}${x.done?'done':''}"><i></i><b>${esc(x.n)}${x.notes?`<em>${esc(x.notes)}</em>`:''}</b><small>${esc(setText(x))}${x.takes.length?'<br>'+esc(T('takes: {0}',x.takes.length)):''}</small></button>`).join('')};
$('rows').onclick=e=>{const b=e.target.closest('button');if(b){setList(false);pick(+b.dataset.i)}};
$('addf').onsubmit=e=>{e.preventDefault();const v=$('addn').value.trim();if(!v)return;const x=shotNow(),lastOpen=shoot.open&&shoot.shots[shoot.shots.length-1];if(lastOpen&&!lastOpen.takes.length&&/ \d+$/.test(lastOpen.n))lastOpen.n=v;else shoot.shots.push({id:nid(),n:v,fps:x.fps,f:x.f,takes:[],done:false,added:true});$('addn').value='';save();rows();bar();$('rows').scrollTop=1e6};
$('fmt').onclick=e=>{const b=e.target.closest('button');if(!b)return;shotNow().f=S.f=b.dataset.f;EM.settings(JSON.stringify(S));save();bar();layout();rows()};
$('close').onclick=()=>setList(false);$('bar').onclick=()=>{poke();setList(true)};
/* ---------- wrap ---------- */
const resume=()=>{screen('mon');show(cur);ticks();bar();layout();poke()};
const wrap=()=>{shoot.finished=true;save();const L=real(),d=L.filter(x=>x.done).length,m=L.filter(x=>!x.done),t=L.reduce((a,x)=>a+x.takes.length,0);
 $('wtitle').textContent=!t?T('Nothing recorded yet'):m.length===1?T('1 shot missing'):m.length?T('{0} shots missing',m.length):T('You have every shot');
 $('wtext').textContent=m.length&&t?m.map(x=>x.n).join(', '):T('Good shots: {0}. Takes: {1}.',d,t);if(L.some(x=>x.takes.some(k=>k.file)))$('wtext').textContent+=' '+T('The takes on this phone are in the gallery, album Eiger Monitor.');
 $('stills').innerHTML=L.flatMap(x=>x.takes.filter((k,i,a)=>k.still&&(k.good||!a.some(q=>q.good)&&i===a.length-1)).map(k=>`<figure><img src="${esc(EM.stillUrl(shoot.id,k.still))}" alt=""><figcaption>${esc(x.n)}</figcaption></figure>`)).join('');
 $('send').textContent=shoot.studio?T('Send to Production Studio'):T('Share the report');$('share').textContent=T('Other ways');$('share').hidden=!shoot.studio;$('send').disabled=$('share').disabled=!t;$('wmsg').textContent='';$('tkb').hidden=!t;screen('wrap')};
$('finish').onclick=()=>{setList(false);if(shoot.free&&!anyTake())start();else wrap()};
$('send').onclick=()=>{if(shoot.studio){$('wmsg').textContent=T('In Production Studio, open the project and press Receive from phone. Then scan the code.');EM.sendBack(shoot.id)}else EM.share(shoot.id,'report')};
$('share').onclick=()=>EM.share(shoot.id,'studio');
$('back').onclick=()=>{shoot.finished=false;enter(shotNow().n)};$('new').onclick=()=>start();$('tkb').onclick=()=>media();
/* ---------- settings ---------- */
const settings=()=>{const o=(v,l)=>`<option value="${esc(v)}">${esc(l)}</option>`,sel=(k,L)=>`<select data-k="${k}">${L.map(x=>o(x[0],x[1])).join('')}</select>`,tg=k=>`<label class="tg"><input type="checkbox" data-k="${k}" ${S[k]?'checked':''}></label>`,f=(l,h,c)=>`<div class="f"><div>${esc(T(l))}${h?`<small>${esc(T(h))}</small>`:''}</div><div>${c}</div></div>`;
 const luts=JSON.parse(EM.luts());
 const h=t=>`<h3>${esc(T(t))}</h3>`;
 $('sform').innerHTML=h('Where takes are saved')+`<p class="now">${esc(T(where()[1]))}${src.free&&src.free<1e6?'. '+esc(T('{0} GB free on the phone',src.free)):''}</p>`
 +f('Record on the phone','Automatic records when the picture comes straight from the camera by USB. Without a card in the camera this is the only copy.',sel('rec',[['auto',T('Automatic')],['on',T('Always')],['off',T('Never')]]))+f('After each take','The take is always saved on the phone first. A move removes it from the phone only when the copy on the drive is identical.',`<div class="row">${sel('after',[['none',T('Keep on the phone')],['copy',T('Also copy to a drive')],['move',T('Move to a drive')]])}<button class="b" id="drv">${esc(EM.driveName()?T('Drive: {0}',EM.driveName()):T('Choose a drive or folder'))}</button></div>`)
 +h('Camera')+`<div id="cam"></div>`+f('Fujifilm camera by USB','With the camera on USB TETHER SHOOTING AUTO: live picture, focus, exposure and, where the camera allows it, record. Fujifilm says that controlling a camera from other software can end its warranty.',tg('control'))
 +h('Tools')+f('Tools appear by themselves','Peaking when you focus or zoom, false color when you change the exposure.',tg('auto'))+f('How long they stay','Counted from when you stop. While you are still pulling they always stay.',sel('stay',[['short',T('Short')],['normal',T('Normal')],['long',T('Long')]]))
 +f('Peaking marks','Strict marks only the sharpest edges. Choose loose if a soft picture shows too little.',sel('peak',[['strict',T('Strict')],['normal',T('Normal')],['loose',T('Loose')]]))+f('The exposure slider changes','Automatic takes what the camera allows.',sel('slide',[['auto',T('Automatic')],['iso',T('ISO')],['iris',T('Aperture')],['bias',T('Exposure compensation')]]))+f('Slide the focus the other way','',tg('flip'))
 +h('Picture')+f('Your camera records in','',sel('curve',CURVES.map(c=>[c[0],T(c[1])])))+f('Look','A .cube file made for your log. Without one, the app makes a normal picture.',`<div class="row">${sel('lut',[['',T('Normal picture')]].concat(luts.map(x=>[x,x.replace(/\.cube$/i,'')])))}<button class="b" id="lutadd">${esc(T('Add a .cube file'))}</button></div>`)
 +f('HDMI range','Change this only if the picture looks washed out or too hard.',sel('range',[['auto',T('Automatic')],['limited',T('Limited')],['full',T('Full')]]))+f('Turn the screen with the phone','The app also notices when the camera is put on its side.',sel('turn',[['auto',T('Automatic')],['wide',T('Always horizontal')],['tall',T('Always vertical')]]))
 +h('App')+f('Remind me when I am not recording','',tg('remind'))+f('Watch the sound','Tells you after a take if the sound clipped or was missing.',tg('sound'))+f('Name in the client view','',`<input type="text" data-k="name" maxlength="40" value="${esc(S.name)}">`)
 +f('Practice picture','A picture inside the app, to try everything without a camera.',`<button class="b" id="practice">${esc(T(src.sample?'Stop practising':'Use the practice picture'))}</button>`)+f('Technical information','Send this if something does not work.',`<div class="row"><button class="b" id="cpy">${esc(T('Copy'))}</button></div>`)+`<pre id="info">${esc(EM.info())}</pre>`;
 panel(EM.panel()?null:false);
 for(const e of document.querySelectorAll('#sform [data-k]')){if(e.tagName==='SELECT')e.value=S[e.dataset.k]||'';e.onchange=()=>{S[e.dataset.k]=e.type==='checkbox'?e.checked:e.value;EM.settings(JSON.stringify(S))}}
 $('lutadd').onclick=()=>EM.pickLut();$('drv').onclick=()=>EM.pickDrive();$('practice').disabled=src.on&&!src.sample;$('practice').onclick=()=>{const w=src.sample;start();EM.practice(!w)};$('cpy').onclick=()=>{EM.copy(EM.info());toast(T('Copied'))};screen('sett')};
/* what the camera itself says: its cards and the settings that may be changed from here */
const panel=d=>{const c=$('cam');if(!c)return;if(d===false){c.innerHTML=`<p class="now">${esc(T(src.direct?'In webcam mode the camera sends its picture but takes no orders. On a Fujifilm, choose USB TETHER SHOOTING AUTO instead.':'Its cards and settings appear here when the camera is connected by USB, on USB TETHER SHOOTING AUTO. HDMI only carries the picture.'))}</p>`;return}if(!d){c.innerHTML=`<p class="now">${esc(T('Asking the camera...'))}</p>`;return}
 c.innerHTML=d.cards.map((k,i)=>`<div class="f"><div>${esc(T('Card {0}',i+1))}${k[0]?`<small>${esc(k[0])}</small>`:''}</div><div>${esc(T('{0} GB free of {1}',k[1],k[2]))}</div></div>`).join('')+d.rows.map(x=>`<div class="f"><div>${esc(T(x.n))}${x.n==='Movie card'?`<small>${esc(T('Fujifilm does not publish what each number means. Look at the camera after a change.'))}</small>`:''}</div><div>${x.locked?esc(x.now)+`<small>${esc(T('Set on the camera'))}</small>`:`<select data-p="${x.p}">${x.v.map((v,i)=>`<option value="${v}" ${x.t[i]===x.now?'selected':''}>${esc(x.t[i])}</option>`).join('')}</select>`}</div></div>`).join('')||`<p class="now">${esc(T('The camera does not list any settings in this mode.'))}</p>`;
 for(const e of c.querySelectorAll('select'))e.onchange=()=>EM.change(+e.dataset.p,+e.value);if(d.error)toast(T(d.error))};
let sfrom='start';$('gear').onclick=()=>{sfrom='start';settings()};$('cog').onclick=()=>{sfrom='mon';settings()};$('sback').onclick=()=>{if(sfrom==='mon'&&shoot&&src.on)resume();else start()};
$('host').onclick=()=>EM.release();
/* ---------- messages ---------- */
let tt;const toast=(t,ms)=>{$('toast').textContent=t;$('toast').hidden=false;clearTimeout(tt);tt=setTimeout(()=>$('toast').hidden=true,ms||3500)};
const ask=(t,yes,fn)=>{$('askt').textContent=t;$('asky').textContent=yes;$('askn').textContent=T('Cancel');$('ask').hidden=false;$('asky').onclick=()=>{$('ask').hidden=true;fn()};$('askn').onclick=()=>$('ask').hidden=true};
const srcText=()=>{$('src').textContent=src.sample?T('Practice picture'):src.on?T('Picture from the camera')+(cam.on?', '+cam.model:''):T('No camera connected');$('go').hidden=!src.on;$('conn').hidden=src.on;$('connt').textContent=T('Connect the camera');$('connp').textContent=T('The picture opens by itself. Use an HDMI capture adapter, or a USB cable with the camera set to USB WEBCAM or USB TETHER SHOOTING AUTO.')};
const useFuji=()=>{if($('ask').hidden)ask(T('A Fujifilm camera is connected in tether mode. Use its live picture and control it from here? Fujifilm says that controlling a camera from other software can end its warranty.'),T('Use it'),()=>{S.control=true;EM.settings(JSON.stringify(S))})};
/* ---------- what the phone tells us ---------- */
window.EMev=(n,d)=>{switch(n){
 case 'source':{const was=src.on;if(was!==d.on)whyT=0;src=d;srcText();ring();place();railOff[0]=railOff[1]=false;if(was!==d.on||!d.on)unzoom();control();if(mode==='mon')layout();if(d.sample){$('foc').value=d.foc;$('exp').value=d.exp}if(mode==='start'&&!was&&d.on&&$('ask').hidden){monitor();break}if(mode==='chk'&&shoot)check();else if(mode==='mon'){need();if(was&&!d.on){if(rolling)recOff();if(shoot.free&&!anyTake()&&!rolling)start();toast(T('The picture is gone. Check the cable.'))}}break}
 case 'auto':if(!d.keep)poke();d.k==='exposure'?pop('fc',T('Exposure'),d.keep):pop('pk',T(d.k==='zoom'?'Zoom':'Focusing'),d.keep);break;
 case 'slid':if(d.error){if(sl)sl=null;railOff[d.k]=true;$(d.k?'re':'rf').classList.add('no');$('dial').hidden=true;tellWhy(d.error,true)}else{dial(d.k,d.t,d.at);pop(d.k?'fc':'pk','')}break;
 case 'panel':if(mode==='sett')panel(d);break;
 case 'turn':if(S.turned!==false){const w=turn%2;turn=(turn+d.q)%4;seenVert='';layout();if(mode==='mon'&&!rolling&&w!==turn%2){poke();say(T(turn%2?'The camera is on its side':'The camera is upright'))}}break;
 case 'shape':pillar=d.v;seenVert='';layout();break;
 case 'saving':break;
 case 'saved':if(d.ok){const k=saving;if(k&&(k.gone||!mark(savingIn[0],k.start,q=>{q.file=d.name;q.uri=d.uri;q.mb=d.mb}))){EM.remove('x','',JSON.stringify([d.uri]),false);break}if(k&&S.after!=='none')copyTakes([{uri:d.uri,file:d.name,start:k.start}],S.after==='move',true,savingIn);$('tksave').textContent=T('Saved on the phone, {0} MB',d.mb);if(d.mute)$('tkflag').textContent=[$('tkflag').textContent,T('This take has no sound.')].filter(Boolean).join(' ')}else{$('tksave').textContent='';if(rolling){saveBad=d.error;rwBad(d.error)}else $('tkflag').textContent=T(d.error)}break;
 case 'movie':if(d.on&&!d.ok&&rolling)rwBad('The camera did not start. Press record on the camera.');break;
 case 'focus':$('fbox').className=d.r===1?'ok':d.r===0?'bad':'';clearTimeout(fT);fT=setTimeout(()=>$('fbox').hidden=true,d.r===2?900:1500);if(mode==='mon')pop('pk',T('Focusing'));break;
 case 'hint':useFuji();break;
 case 'copy':copyNews(d);break;
 case 'removed':break;
 case 'drive':if(d.error)toast(T(d.error));else{toast(T('Drive: {0}',d.name||'?'));if(mode==='sett')settings();else if(mode==='media'){media();if(afterPick){const f=afterPick;afterPick=null;if(d.name)f()}}}break;
 case 'insets':I=d;layout();break;
 case 'camera':{const was=cam;cam=d;srcText();place();if(was.on!==d.on){railOff[0]=railOff[1]=false;control();if(mode==='mon')layout()}$('host').hidden=!d.host;if(mode==='sett'&&was.on!==d.on)panel(EM.panel()?null:false);if(mode==='chk'&&shoot&&(was.on!==d.on||was.fps!==d.fps))check();if(mode==='mon')need();if(d.rec!=null&&was.rec!==d.rec&&was.rec!=null){if(d.rec)recOn(true);else recOff(true)}break}
 case 'rec':if(mode==='mon')toggle();break;
 case 'sound':soundBad=soundBad||d.t;break;
 case 'pack':if(d.error)toast(T(d.error));else{if(rolling||(mode==='mon'&&!(shoot.free&&!anyTake())))toast(T('A new shoot arrived. You find it on the start screen.'));else openShoot(d.id)}break;
 case 'sent':$('wmsg').textContent=T(d.ok?'Sent. It is in the project now.':d.error);break;
 case 'lut':if(d.error)toast(T(d.error));else{S.lut=d.name;EM.settings(JSON.stringify(S));if(mode==='sett')settings()}break;
 case 'back':back();break}};
const back=()=>{if(!$('ask').hidden){$('ask').hidden=true;return}if(rolling)return;if(open){setList(false);return}if(client){setClient(false);return}if(mode==='media'){$('mback').onclick();return}if(mode==='sett'){$('sback').onclick();return}if(mode==='mon'&&shoot.free&&!anyTake()){start();return}if(mode==='mon'){ask(T('Leave this shoot? Everything is saved.'),T('Leave'),start);return}if(mode==='take')return;if(mode==='start'){EM.quit();return}start()};
addEventListener('keydown',e=>{if(e.target.matches('input,select'))return;if(mode==='mon'){const f={ArrowLeft:()=>client||rolling||go(cur-1),ArrowRight:()=>client||rolling||go(cur+1),ArrowUp:()=>client?setClient(false):rolling||setList(true),ArrowDown:()=>open?setList(false):rolling||setClient(true)}[e.key];if(f){e.preventDefault();poke();f()}}});
/* fixed words */
for(const [i,t] of Object.entries({wclip:'Clip',wgrey:'Mid grey',finish:'Finish shoot',close:'Close',addb:'Add',good:'Good, next shot',again:'Do it again',s1:'Your shoots',s2:'New shoot',newb:'New shoot',nback:'Back',go:'Open the monitor',deltk:'Delete this take',tkb:'Takes',mt:'Takes',mback:'Back',mcopy:'Copy to a drive',mmove:'Move to a drive',msend:'Share',qr:'Scan a QR code',multil:'Two cameras or separate sound',gear:'Settings',stt:'Settings',sback:'Done',back:'Keep shooting',new:'Start screen',vert:'Vertical shot. Turn the phone.',turn:'Turn the picture',idle:'Not recording',host:'The phone is in control. Give it back',rfl:'Focus',rel:'Exposure',ctl:'Picture only, no control',lf:'Focus ring',le:'Exposure dial'}))$(i).textContent=T(t);
$('addn').placeholder=T('Add a shot');$('rec').setAttribute('aria-label',T('Record'));$('cog').setAttribute('aria-label',T('Settings'));
$('key').innerHTML=[['#e61414','Clipped'],['#f5cd28','+3 stops'],['#ee8ca0','+1'],['#28a546','Mid grey'],['#1e82be','\u22123'],['#1c3eaa','\u22125']].map(k=>`<li><i style="background:${k[0]}"></i>${esc(T(k[1]))}</li>`).join('');
const waveLines=()=>{const g={flog2c:.391,flog2:.391,flog:.4595,slog3:.4105,clog3:.3434,vlog:.4233,nlog:.3637,rec709:.4895}[S.curve]||.39;$('wgrey').style.bottom=g*52+'%';$('wclip').style.bottom=(EM.clip?EM.clip():.9)*52+'%'};
setInterval(()=>{if(cur===0||W.b===0)waveLines()},500);waveLines();
addEventListener('resize',layout);layout();zoomAt(rect.x+rect.w*.5,rect.y+rect.h*.5);show(2);ticks();start();if(ST.open)openShoot(ST.open);else if(src.on)monitor();EM.words(JSON.stringify(Object.fromEntries(['Good shots','Takes','Take','Good','Done','Missing','The sound clipped.','No sound from the camera.'].map(k=>[k,T(k)]))));EM.ready();
