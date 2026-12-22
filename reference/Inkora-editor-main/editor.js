'use strict';
const $=id=>document.getElementById(id), $$=(q,el=document)=>[...el.querySelectorAll(q)];
const esc=s=>String(s??'').replace(/[&<>"']/g,m=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[m]));
const ic=name=>'<svg aria-hidden="true" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-linecap="round" stroke-linejoin="round">'+(iconPaths[name]||'')+'</svg>';
$$('[data-i]').forEach(i=>i.outerHTML=ic(i.dataset.i));
$$('button[title]').forEach(b=>b.setAttribute('aria-label',b.title));
const clamp=(v,a,b)=>Math.min(b,Math.max(a,v)), clone=x=>JSON.parse(JSON.stringify(x));
const uid=()=>Date.now().toString(36)+Math.random().toString(36).slice(2,9);
const base=$('base'),ink=$('ink'),mask=$('mask'),stage=$('stage'),paper=$('paper');
const ctx=base.getContext('2d',{willReadFrequently:true}),pen=ink.getContext('2d'),mc=mask.getContext('2d',{willReadFrequently:true});
const mobile=()=>matchMedia('(max-width:820px)').matches;
const presets=['Inkora Comic','DM Sans','Bebas Neue','Caveat','Barlow Condensed','Lora','Arial','Georgia','Verdana','Times New Roman','Courier New'];
const extraStyles={gradient:false,endColor:'#3376ff',direction:90,strokeGradient:false,strokeEnd:'#70c5ff',strokeDirection:90};
const defaults={...typeDefaults,...extraStyles,font:'Inkora Comic',size:38,leading:114,tracking:0,bold:false,italic:false,underline:false,align:'center',color:'#161820',opacity:100,stroke:false,strokeColor:'#ffffff',strokeSize:4,shadow:false,shadowColor:'#302137',blur:6,offset:4,angle:0,visible:true};
const fresh=()=>({version:1,title:'Senja Terakhir',pages:[],at:0,fonts:[],script:'',line:0,example:true});
let doc=fresh(),page=null,sel=null,tool='select',tab='props',view={x:0,y:0,z:.5,fit:'fit'},previousView;
let busy=false,gesture=null,holdingSpace=false,mouse=null,multi=[],placing=false,preview=false,clonePoint=null,sourcePick=false;
let config={scriptFlow:'style',cleanMode:'flat',cleanMethod:'auto',pick:'tap',read:'ltr',areaKind:'dialog',autoStyles:true,method:'auto',combine:false,seal:6,tol:32,brush:28,paint:'#ffffff',brushMode:'paint',repairMode:'all',threshold:42,spread:2,shape:'brush',autoClean:true,autoFit:true};
const historyCache=new WeakMap();
let undos=[],redos=[],coalesce='',lastTime=0,template={...defaults},db,saveTimer,toastTimer,pristine=true,dirty=false;
const active=()=>page?.layers.find(l=>l.id===sel);
const findLayer=id=>page.layers.find(l=>l.id===id);
const scriptLines=()=>doc.script.split(/\r?\n/).map(s=>s.trim()).filter(Boolean).map(s=>s.replace(/\\n/g,'\n'));
const tooltip=(id,icon,title)=>'<button class="iconbtn" id="'+id+'" title="'+title+'" aria-label="'+title+'">'+ic(icon)+'</button>';
function toast(text,time=2800){$('toast').textContent=text;$('toast').hidden=false;clearTimeout(toastTimer);toastTimer=setTimeout(()=>$('toast').hidden=true,time)}
function pop(btn,content,actions){
  let el=$('popover');
  if(!el.hidden&&el.owner===btn){closePop();return}
  el.owner=btn;el.innerHTML=content;el.hidden=false;let r=btn.getBoundingClientRect();
  el.style.left=clamp(r.left,8,innerWidth-el.offsetWidth-8)+'px';
  el.style.top=(r.bottom+el.offsetHeight+8>innerHeight?Math.max(6,r.top-el.offsetHeight-7):r.bottom+7)+'px';
  el.onclick=e=>{let b=e.target.closest('[data-act]');if(!b)return;closePop();let f=actions[b.dataset.act];if(f)f()}
}
function closePop(){$('popover').hidden=true;$('popover').owner=null}
function menu(items){return items.map(i=>i?'<button data-act="'+i[0]+'" class="'+(i[3]||'')+'">'+(i[1]?ic(i[1]):'')+esc(i[2])+'</button>':'<hr>').join('')}
document.addEventListener('pointerdown',e=>{if(!$('popover').contains(e.target)&&!$('popover').owner?.contains(e.target))closePop()});
function modal(title,content){
  $('modalBody').innerHTML='<div class="stack"><div class="row"><h2>'+esc(title)+'</h2>'+tooltip('dismiss','X','Tutup')+'</div>'+content+'</div>';
  $('dismiss').onclick=()=>dialogClose();$('modal').showModal()
}
const dialogClose=()=>$('modal').close();
function ask(title,message,fn){
  modal(title,'<p>'+esc(message)+'</p><div class="pair"><button id="cancel">Batal</button><button class="primary" id="ok">Lanjutkan</button></div>');
  $('cancel').onclick=dialogClose;$('ok').onclick=()=>{dialogClose();fn()}
}
function newLayer(text,x,y,extras={}){
  return {...template,text,x,y,id:uid(),w:Math.min(page.w*.9,Math.max(140,page.w*.29)),visible:true,angle:0,...extras}
}
function styleOf(l){return Object.fromEntries(Object.keys(defaults).map(k=>[k,l[k]]))}
function fontString(l,size=l.size){return (l.italic?'italic ':'')+(l.bold?'bold ':'')+size+'px "'+l.font+'", sans-serif'}
function fontSet(c,l,size){
  c.font=fontString(l,size);if('letterSpacing' in c)c.letterSpacing=l.tracking+'px';
  c.textBaseline='alphabetic';c.textAlign='center'
}
function linesFor(c,l,size=l.size){
  fontSet(c,l,size);
  if(l.rows?.length&&size===l.size)return l.rows;
  let lines=[];
  for(const row of l.text.split('\n')){
    if(!row.trim()){lines.push('');continue}
    let line='';
    for(const word of row.trim().split(/\s+/)){
      let next=line?line+' '+word:word;
      if(line&&c.measureText(next).width>l.w){lines.push(line);line=word}
      else line=next;
      if(c.measureText(line).width>l.w&&line.length>1){
        let frag='';
        for(const ch of line){if(frag&&c.measureText(frag+ch).width>l.w){lines.push(frag);frag=''}frag+=ch}
        line=frag
      }
    }
    lines.push(line)
  }
  return lines
}
function layout(l,c=pen){
  return opticalLayout(l,c,linesFor(c,l))
}
function paintLayer(c,l){
  if(!l.visible||!l.text)return;
  c.save();
  const {lines,step,h,asc,metrics}=layout(l,c);
  c.translate(l.x,l.y);c.rotate(l.angle*Math.PI/180);
  c.globalAlpha=l.opacity/100;c.lineJoin='round';
  if(l.shadow){c.shadowColor=l.shadowColor;c.shadowBlur=l.blur;c.shadowOffsetY=l.offset;c.shadowOffsetX=l.offset*.6}
  if(l.quad||Warp.factor(l)!==1){Warp.draw(c,l,h,paintLayer);c.restore();return}
  let span=l.align==='center'?Math.max(1,...lines.map(t=>c.measureText(t).width)):l.w;
  c.fillStyle=l.gradient?ramp(c,span,h,l.color,l.endColor,l.direction):l.color;
  if(l.stroke){
    c.strokeStyle=l.strokeGradient?ramp(c,span+l.strokeSize*2,h+l.strokeSize*2,l.strokeColor,l.strokeEnd,l.strokeDirection):l.strokeColor;
    c.lineWidth=l.strokeSize*2
  }
  let y=asc-h/2;
  for(let index=0;index<lines.length;index++){
    const str=lines[index],metric=metrics[index];
    let w=metric.width,x=metric.dx+(l.align==='center'?0:(l.align==='left'?-1:1)*(l.w-w)/2);
    if(l.stroke)c.strokeText(str,x,y);
    c.fillText(str,x,y);
    if(l.underline)c.fillRect(x-w/2,y+Math.round(l.size*.09),w,Math.max(1,l.size/18));
    y+=step
  }
  c.restore()
}
function redraw(){
  if(!page)return;
  pen.clearRect(0,0,page.w,page.h);for(const l of page.layers)paintLayer(pen,l);
  position()
}
function position(){
  if(!page)return;
  let {z,x,y}=view;
  Object.assign(paper.style,{width:page.w*z+'px',height:page.h*z+'px',left:x+'px',top:y+'px'});
  $('percent').textContent=(z<.1?(z*100).toFixed(1):Math.round(z*100))+'%';
  let el=$('selection'),l=active();
  el.hidden=!l?.visible||!['select','text'].includes(tool)||preview||placing;
  $('quad').hidden=true;
  if(!el.hidden&&l.quad){
    el.hidden=true;showQuad(l,layout(l).h,z)
  }
  if(!el.hidden){
    let h=layout(l).h*Warp.factor(l);const pad=6;
    Object.assign(el.style,{width:l.w*z+pad*2+'px',height:h*z+pad*2+'px',left:(l.x-l.w/2)*z-pad+'px',top:(l.y-h/2)*z-pad+'px',transform:'rotate('+l.angle+'deg)'})
  }
  $('markers').innerHTML=tool==='multi'?markBoxes(z):
    tool==='brush'&&config.brushMode==='clone'&&clonePoint?'<div class="target" style="left:'+clonePoint.x*z+'px;top:'+clonePoint.y*z+'px">+</div>':'';
}
function fit(mode='fit'){
  if(!page)return;
  let W=stage.clientWidth,H=stage.clientHeight,pad=mobile()?24:52;
  let width=(W-pad)/page.w,height=(H-pad)/page.h;
  if(mode==='auto')mode=height<width*.5?'width':'fit';
  let z=Math.max(.002,mode==='width'?width:Math.min(width,height));
  view={z,x:(W-page.w*z)/2,y:mode==='width'&&page.h*z>H?pad/2:(H-page.h*z)/2,fit:mode};position()
}
function zoomTo(z,ax=stage.clientWidth/2,ay=stage.clientHeight/2){
  z=clamp(z,.002,12);
  view={x:ax-(ax-view.x)*z/view.z,y:ay-(ay-view.y)*z/view.z,z,fit:''};
  position()
}
function pan(dx,dy){
  let m=46;
  view.x=clamp(view.x+dx,m-page.w*view.z,stage.clientWidth-m);
  view.y=clamp(view.y+dy,m-page.h*view.z,stage.clientHeight-m);view.fit='';position()
}
new ResizeObserver(()=>{if(page&&view.fit)fit(view.fit);else position()}).observe(stage);
function togglePreview(){
  if(repairPending){toast("Terapkan atau bersihkan seleksi terlebih dahulu.");return}
  if(preview){preview=false;document.body.classList.remove('preview');$('closePreview').hidden=true;view=previousView;position()}
  else{previousView={...view};preview=true;document.body.classList.add('preview');$('closePreview').hidden=false;fit('auto')}
}
function hit(p){
  for(const l of [...page.layers].reverse()){
    if(!l.visible)continue;
    let a=-l.angle*Math.PI/180,dx=p.x-l.x,dy=p.y-l.y;
    if(l.quad){
      if(Warp.inside(Warp.corners(l,layout(l).h),dx*Math.cos(a)-dy*Math.sin(a),dx*Math.sin(a)+dy*Math.cos(a)))return l;
      continue
    }
    if(Math.abs(dx*Math.cos(a)-dy*Math.sin(a))<l.w/2+6/view.z&&Math.abs(dx*Math.sin(a)+dy*Math.cos(a))<layout(l).h*Warp.factor(l)/2+6/view.z)return l
  }
}
function region(x,y){return Balloons.find(ctx,x,y,config.tol)||Cleaner.bubble(ctx,x,y,config.tol)}
function locate(b){
  const profile=Array.isArray(b.profile)&&b.profile.length===41&&b.profile.every(v=>Number.isFinite(v)&&v>=0&&v<=100)?b.profile.slice():undefined;
  return {profile,x:b.x,y:b.y,w:b.w,h:b.h,kind:Object.hasOwn(kinds,b.kind)?b.kind:'dialog',manual:!!b.manual,shape:b.shape==='rect'?'rect':'oval'}
}
function useBubble(b,text,clean=true){
  if(clean){
    b.apply();page.layers=page.layers.filter(l=>!b.contains(l.x,l.y));
    if(!active())sel=null
  }
  if(text!==null){
    const bubble=locate(b),style=config.autoStyles?defaultStyle(bubble.kind):null;
    const l=newLayer(text,b.x,b.y,{...(style||{}),bubble,kind:bubble.kind});
    if(bubble.kind==='system'&&!style&&config.autoStyles)Object.assign(l,{color:'#ffffff',stroke:true,strokeSize:Math.max(2,Math.round(l.size*.1)),strokeColor:'#121429',gradient:false,strokeGradient:false});
    if(config.scriptFlow!=='style')Object.assign(l,{flow:config.scriptFlow,rowCount:0});
    l.preferredSize=l.size;
    if(config.autoFit)fitText(l,b);else l.w=b.w*l.coverage/100;
    const lum=b.color[0]*.3+b.color[1]*.59+b.color[2]*.11;
    if(!style&&lum<88&&l.color===defaults.color)l.color='#ffffff';
    page.layers.push(l);sel=l.id
  }
}
function changedRaster(){Balloons.reset();page.src=base.toDataURL('image/png');page.thumb=thumbnail(base)}
function snapshot(){
  return {src:page.src,thumb:page.thumb,layers:clone(page.layers),sel,line:doc.line}
}
function remember(key=''){
  const now=Date.now();
  if(!key||coalesce!==key||now-lastTime>700){
    undos.push(snapshot());
    while(undos.length>40||new Set(undos.map(u=>u.src)).size>9)undos.shift()
  }
  redos=[];lastTime=now;coalesce=key;historyButtons()
}
function historyButtons(){$('undo').disabled=!undos.length;$('redo').disabled=!redos.length}
async function historyMove(back){
  if(busy||!page)return;
  if(repairPending){resetMask();showActions();return}
  let src=back?undos:redos,dest=back?redos:undos;if(!src.length)return;
  busy=true;
  try{
    let s=src.at(-1),img=s.src!==page.src?await loadImage(s.src):null;
    dest.push(snapshot());src.pop();coalesce='';
    if(img){Balloons.reset();ctx.clearRect(0,0,page.w,page.h);ctx.drawImage(img,0,0)}
    page.src=s.src;page.thumb=s.thumb;page.layers=s.layers;sel=s.sel;doc.line=s.line;
    multi=[];placing=false;mc.clearRect(0,0,page.w,page.h);tool='select';
    historyButtons();sync();saveSoon()
  }finally{busy=false}
}
function saveStatus(icon,txt){$('saved').innerHTML=ic(icon)+'<span>'+esc(txt)+'</span>'}
function openDB(){
  return new Promise(resolve=>{
    try{
      let r=indexedDB.open('inkora-studio-v1:'+location.pathname.replace(/index\.html$/,''),1);
      r.onupgradeneeded=()=>r.result.createObjectStore('project');
      r.onerror=()=>resolve(null);r.onblocked=()=>resolve(null);r.onsuccess=()=>resolve(r.result)
    }catch{resolve(null)}
  })
}
function getLocal(){
  if(!db)return Promise.resolve(null);
  return new Promise(resolve=>{let r=db.transaction('project').objectStore('project').get('last');r.onsuccess=()=>resolve(r.result);r.onerror=()=>resolve(null)})
}
let saveSerial=0;
function saveSoon(){
  dirty=true;pristine=false;clearTimeout(saveTimer);saveSerial++;
  saveStatus('HardDrive','Menyimpan…');saveTimer=setTimeout(saveNow,480)
}
function saveNow(){
  clearTimeout(saveTimer);
  if(!dirty)return;
  const id=saveSerial;
  const fail=()=>{saveStatus('TriangleAlert','Belum disimpan');$('saved').title='Penyimpanan browser tidak tersedia. Unduh proyek dari menu judul.'};
  try{
    let tx=db.transaction('project','readwrite');
    tx.objectStore('project').put(doc,'last');
    tx.oncomplete=()=>{if(id===saveSerial){dirty=false;saveStatus('CheckCheck','Tersimpan')}};
    tx.onabort=fail;tx.onerror=fail
  }catch{fail()}
}
document.addEventListener('visibilitychange',()=>{if(document.hidden)saveNow()});
window.addEventListener('pagehide',saveNow);
const loadImage=src=>new Promise((resolve,reject)=>{let i=new Image();i.onload=()=>resolve(i);i.onerror=()=>reject(new Error('Gambar tidak bisa dibaca.'));i.src=src});
const asURL=file=>new Promise((resolve,reject)=>{let r=new FileReader();r.onload=()=>resolve(r.result);r.onerror=()=>reject(r.error);r.readAsDataURL(file)});
function thumbnail(img){
  let c=document.createElement('canvas');c.width=84;c.height=Math.min(148,Math.round(img.height*84/img.width));
  let sc=c.width/img.width;c.getContext('2d').drawImage(img,0,0,c.width,img.height*sc);return c.toDataURL('image/jpeg',.76)
}
function demoBalloon(c,x,y,rx,ry,flip){
  c.save();c.translate(x,y);if(flip)c.scale(-1,1);c.beginPath();
  c.ellipse(0,0,rx,ry,0,.99,Math.PI*2+.71);
  c.quadraticCurveTo(rx*.86,ry*.87,rx*1.14,ry*1.06);
  c.quadraticCurveTo(rx*.79,ry*1.02,rx*Math.cos(.99),ry*Math.sin(.99));
  c.closePath();c.fillStyle='white';c.fill();c.lineWidth=4;c.strokeStyle='#171421';c.stroke();c.restore()
}
async function demo(raw=false){
  let img=await loadImage('assets/senja.png'),c=document.createElement('canvas');
  c.width=img.width;c.height=img.height;let p=c.getContext('2d');p.drawImage(img,0,0);
  let layers=[];
  for(let [x,y,w,h,flip,dialog,original] of [
    [255,239,387,296,false,'Kau masih\nmenungguku?','Are you still\nwaiting for me?'],
    [866,1047,356,264,true,'Tentu saja.','Of course.']
  ]){
    demoBalloon(p,x,y,w/2,h/2,flip);
    let l={...defaults,bubble:{x,y,w,h},x,y,w:flip?225:269,text:dialog,id:uid()};
    if(raw){l.text=original;l.size=34;l.w=290;paintLayer(p,l)}else layers.push(l)
  }
  return {name:raw?'Contoh mentah':'Senja Terakhir',w:c.width,h:c.height,src:c.toDataURL(),thumb:thumbnail(c),layers}
}
async function showPage(index,save=true){
  busy=true;
  try{
    let next=doc.pages[index],img=await loadImage(next.src);
    if(page)historyCache.set(page,{undos,redos});
    doc.at=index;page=next;Balloons.reset();
    for(let c of [base,mask,ink]){c.width=page.w;c.height=page.h}
    ctx.drawImage(img,0,0);
    lastRepair=null;repairPending=null;
    sel=page.layers.find(l=>l.visible)?.id||null;
    template=active()?styleOf(active()):{...defaults,size:clamp(Math.round(page.w/29),15,96)};
    undos=historyCache.get(next)?.undos||[];redos=historyCache.get(next)?.redos||[];coalesce='';multi=[];placing=false;clonePoint=null;sourcePick=false;
    tool='select';if(tab!=='script')tab='props';
    $('name').textContent=doc.title;$('pageName').textContent='Halaman '+(index+1)+(doc.pages.length>1?' / '+doc.pages.length:'');
    $('dimensions').textContent=page.w+' × '+page.h+' px';
    historyButtons();fit('auto');sync();if(save)saveSoon()
  }finally{busy=false}
}

const toolsList=[
 ['select','MousePointer2','Pilih','V','Pilih dan geser layer'],['bubble','WandSparkles','Bersih','B','Bersihkan balon sekali klik'],
 ['repair','Bandage','Pulihkan','R','Hapus teks di latar kompleks'],['brush','Paintbrush','Kuas','K','Cat dan kloning'],null,
 ['text','Type','Teks','T','Tambah teks'],['multi','MessagesSquare','Multi','M','Beberapa balon sekaligus'],null,
 ['hand','Hand','Geser','H','Geser kanvas'],['zoom','ZoomIn','Zoom','Z','Perbesar atau perkecil']
];
$('tools').innerHTML=toolsList.map(t=>t?'<button data-tool="'+t[0]+'" title="'+t[4]+' ('+t[3]+')">'+ic(t[1])+t[2]+'</button>':'<hr>').join('')+
  '<div class="space"></div><button class="util" title="Pintasan keyboard" aria-label="Pintasan keyboard" id="keys">'+ic('Keyboard')+'</button><button class="util" title="Panduan" aria-label="Panduan" id="help">'+ic('CircleHelp')+'</button>';
function setTool(t,open=false){
  if(!page||busy)return;
  if(t!=='repair'){resetMask();lastRepair=null}
  if(preview)togglePreview();
  if(t!=='multi')multi=[];
  if(tool!==t)sourcePick=false;
  placing=false;tool=t;tab='props';$('brushRing').style.display='none';
  if(t==='text'||t==='multi')sel=null;
  if(mobile())document.body.classList.toggle('drawer',open||['bubble','repair','brush','multi'].includes(t));
  sync()
}
$$('[data-tool]').forEach(b=>b.onclick=()=>setTool(b.dataset.tool));
$$('[data-tab]').forEach(b=>b.onclick=()=>{
  tab=b.dataset.tab;document.body.classList.add('drawer');$('panel').scrollTop=0;
  if(tab==='layers'){tool='select';placing=false;multi=[]}
  sync()
});
$('collapse').onclick=()=>document.body.classList.remove('drawer');
function sync(){
  if(!page)return;
  if(tool!=='repair'&&repairPending)resetMask();
  $$('[data-tool]').forEach(b=>{let yes=b.dataset.tool===tool;b.classList.toggle('on',yes);b.setAttribute('aria-pressed',yes)});
  $$('[data-tab]').forEach(b=>{let yes=b.dataset.tab===tab;b.classList.toggle('on',yes);b.setAttribute('aria-pressed',yes)});
  stage.style.cursor=placing?'crosshair':({select:'default',text:'text',bubble:'crosshair',repair:'crosshair',brush:'crosshair',multi:'crosshair',hand:'grab',zoom:'zoom-in'})[tool];
  showActions();redraw();panel()
}
function showActions(){
  let el=$('action'),html='';
  if(placing)html='Klik balon untuk baris '+(doc.line+1)+' <button id="stopPlace">Selesai</button>';
  else if(tool==='multi')html=multi.length+' balon <button id="dropMulti" '+(!multi.length?'disabled':'')+'>Batal</button><button class="accent" id="cleanMulti" '+(!multi.length?'disabled':'')+'>Bersihkan</button><button class="primary" id="fillMulti" '+(!multi.length?'disabled':'')+'>Isi naskah</button>';
  else if(tool==='bubble')html='<button id="cleanFlat" class="'+(config.cleanMode==='flat'?'primary':'')+'">Standar</button><button id="cleanSmart" class="'+(config.cleanMode==='smart'?'primary':'')+'">Smart Repair</button>';
  else if(tool==='text'&&!active())html=ic('Type')+'Klik kanvas untuk menambah teks';
  else if(tool==='brush'&&config.brushMode==='clone')html=sourcePick||!clonePoint?'Klik titik sumber kloning':'Sapukan kuas di area tujuan';
  el.innerHTML=html;el.hidden=!html;
  if($('cleanFlat'))for(const [id,mode] of [['cleanFlat','flat'],['cleanSmart','smart']])$(id).onclick=()=>{config.cleanMode=mode;lastRepair=null;sync()};
  if((tool==='repair'||tool==='bubble'&&config.cleanMode==='smart')&&!placing)repairActions();
  if($('stopPlace'))$('stopPlace').onclick=()=>{placing=false;sync()};
  if($('dropMulti')){
    $('dropMulti').onclick=()=>{multi=[];sync()};
    $('cleanMulti').onclick=()=>processMulti(false);
    $('fillMulti').onclick=()=>processMulti(true)
  }
}
const block=html=>'<section class="block">'+html+'</section>';
const heading=(title,right='')=>'<div class="row"><h3 class="heading">'+title+'</h3>'+right+'</div>';
const choice=(key,val,icon,name,state)=>'<button title="'+name+'" aria-label="'+name+'" aria-pressed="'+(state[key]===val)+'" data-c="'+key+'" data-v="'+val+'" class="'+(state[key]===val?'on':'')+'">'+(icon?ic(icon):name)+'</button>';
const numeric=(k,obj,title,min,max,icon='',unit='',step=1)=>'<div class="box" title="'+title+'">'+(icon?ic(icon):'')+'<input type="number" aria-label="'+title+'" data-field="'+k+'" value="'+obj[k]+'" min="'+min+'" max="'+max+'" step="'+step+'">'+unit+'</div>';
const toggle=(k,obj,title,icon='')=>'<label class="row"><span>'+(icon?ic(icon):'')+title+'</span><input type="checkbox" data-field="'+k+'" '+(obj[k]?'checked':'')+'></label>';
const range=(k,obj,label,min,max,unit='')=>'<label class="col"><span class="row note">'+label+'<b id="v-'+k+'">'+obj[k]+unit+'</b></span><input type="range" min="'+min+'" max="'+max+'" value="'+obj[k]+'" data-field="'+k+'" data-unit="'+unit+'"></label>';
function fields(obj,layer=false){
  bindColors(obj);
  function set(key,v,refresh=false){
    if(key==='rowCount')v=Number(v);
    if(obj[key]===v)return;
    if(layer)remember(obj.id+key);
    if(obj===config&&(key==='shape'||key==='combine')&&repairPending)resetMask();
    obj[key]=v;
    if(key==='direction'||key==='strokeDirection'){
      const stroke=key==='strokeDirection';
      $(key+'Preview').style.background='linear-gradient('+(v+90)+'deg,'+(stroke?obj.strokeColor:obj.color)+','+(stroke?obj.strokeEnd:obj.endColor)+')'
    }
    if(layer){
      if(key==='warp'&&obj.bend===0)obj.bend=50;
      if(['size','w','text','font','bold','italic','leading','tracking','align','flow','coverage'].includes(key))delete obj.rows;
      if(key==='size'||key==='w'){obj.preferredSize=obj.size;obj.fixed=true}
      if(['coverage','flow','rowCount'].includes(key)||(obj.bubble||obj.flow!=='auto'||obj.rowCount)&&config.autoFit&&!obj.fixed&&['text','font','bold','italic','leading','tracking','stroke','strokeSize','underline','warp','bend','align'].includes(key)){
        obj.fixed=false;reflow(obj);
        for(const k of ['size','w']){
          const el=document.querySelector('[data-field="'+k+'"]');
          if(el)el.value=Math.round(obj[k])
        }
      }
    }
    if(layer){template=styleOf(obj);redraw();flowStatus(obj);saveSoon()}
    if(refresh){panel();showActions();position()}
  }
  $$('[data-c]',$('panel')).forEach(b=>b.onclick=()=>{
    let k=b.dataset.c;
    set(k,typeof obj[k]==='boolean'?!obj[k]:b.dataset.v,true)
  });
  $$('[data-field]',$('panel')).forEach(el=>{
    const k=el.dataset.field;
    el.oninput=()=>{
      if(el.type==='number'&&el.value==='')return;
      let v=el.type==='checkbox'?el.checked:['number','range'].includes(el.type)?clamp(+el.value,+el.min,+el.max):el.value;
      if(el.type==='range')$('v-'+k).textContent=v+el.dataset.unit;
      set(k,v,el.type==='checkbox'||el.tagName==='SELECT')
    };
    if(el.type==='number')el.onchange=()=>el.value=obj[k]
  });
}
function textPanel(l){
  const opts=[...doc.fonts.map(f=>f.family),...presets].map(f=>'<option '+(f===l.font?'selected':'')+' value="'+esc(f)+'">'+esc(f)+'</option>').join('');
  const styles=[['bold','Bold','Tebal'],['italic','Italic','Miring'],['underline','Underline','Garis bawah']].map(([key,icon,label])=>choice(key,true,icon,label,l)).join('');
  $('panel').innerHTML=
  block(heading('Teks','<div class="actions">'+tooltip('duplicate','Copy','Duplikat layer')+tooltip('delete','Trash2','Hapus layer')+'</div>')+
    '<textarea spellcheck="false" aria-label="Isi teks" id="content" data-field="text" placeholder="Ketik dialog…">'+esc(l.text)+'</textarea>'+
    '<div class="typeActions"><button class="accent" id="fitOne">'+ic('Scan')+'Pas &amp; tengah</button><button id="perspective" aria-pressed="'+!!l.quad+'" class="'+(l.quad?'on':'outlined')+'">'+ic('VectorSquare')+(l.quad?'Hapus perspektif':'Perspektif')+'</button></div>'+perspectiveUI(l))+
  shapePanel(l)+
  block(heading('Tipografi','<button class="link" id="importFont">'+ic('Upload')+'Impor font</button>')+
    '<div class="fontFamily"><span>Aa</span><select aria-label="Font" data-field="font">'+opts+'</select></div>'+
    '<div class="grid three">'+numeric('size',l,'Ukuran font',4,1500,'Type','px')+numeric('leading',l,'Tinggi baris',50,350,'UnfoldVertical','%')+numeric('tracking',l,'Jarak huruf',-30,150,'UnfoldHorizontal','px',.5)+'</div>'+
    '<div class="grid"><div class="group">'+styles+'</div><div class="group">'+choice('align','left','TextAlignStart','Rata kiri',l)+choice('align','center','TextAlignCenter','Rata tengah',l)+choice('align','right','TextAlignEnd','Rata kanan',l)+'</div></div>')+
  stylesPanel(l)+paintStyles(l)+
  block(heading('Posisi')+'<button class="accent full" id="center">'+ic('Scan')+'Tengahkan tanpa ubah ukuran</button>'+
    '<button class="outlined full" id="fitPage">'+ic('Layers')+'Rapikan balon satu halaman</button>'+
    '<div class="grid"><label><span class="sub">Lebar teks</span>'+numeric('w',l,'Lebar teks',10,page.w*2,'MoveHorizontal','px')+'</label><label><span class="sub">Rotasi</span>'+numeric('angle',l,'Rotasi',-360,360,'RotateCw','°')+'</label></div>');
  fields(l,true);bindPerspective(l);bindStyles(l);bindShaping(l);
  $('duplicate').onclick=duplicate;$('delete').onclick=deleteLayer;
  $('importFont').onclick=()=>$('fonts').click();
  $('center').onclick=()=>{
    if(!arrange(l,false,true)){toast('Geser teks ke dalam balon tertutup, lalu coba lagi.');return}
    sync();saveSoon();toast('Teks sudah di tengah balon.')
  }
}
function panel(){
  if(!page)return;
  let el=$('panel'),l=active(),kind=tab+tool+(l?.id||'');
  let scroll=el.dataset.mode===kind?el.scrollTop:0;el.dataset.mode=kind;
  if(tab==='layers')layerPanel();
  else if(tab==='script')scriptPanel();
  else if(l&&['select','text'].includes(tool))textPanel(l);
  else{
    let content='',common=range('brush',config,'Ukuran kuas',2,220,' px');
    switch(tool){
      case 'bubble':
        content=bubblePanel();break;
      case 'repair':content=repairPanel();break;
      case 'brush':
        content=block(heading('Kuas')+'<div class="group">'+choice('brushMode','paint','','Cat',config)+choice('brushMode','clone','','Kloning',config)+'</div>'+common+
           (config.brushMode==='paint'?colorField('paint',config,'Warna kuas')+'<button class="outlined full" id="sample">'+ic('Pipette')+'Ambil warna</button>':'<p>Pilih sumber, lalu sapukan kuas ke tujuan untuk menyalin tekstur. Alt + klik juga bisa memilih sumber.</p><button class="outlined full" id="sample">'+ic('Crosshair')+'Tentukan sumber</button>'));break;
      case 'multi':content=renderMulti();break;
      case 'zoom':
        content=block(heading('Zoom')+'<p>Klik untuk memperbesar. Gunakan Alt + klik untuk memperkecil.</p><button class="outlined full" id="widthFit">Paskan lebar halaman</button><button class="outlined full" id="pageFit">Paskan seluruh halaman</button>');break;
      case 'hand':
        content=block(heading('Geser kanvas')+'<p>Seret halaman atau tahan Spasi sambil menyeret. Gunakan dua jari untuk menggeser dan mencubit layar.</p><button class="outlined full" id="widthFit">Paskan lebar halaman</button>');break;
      default:
        content=block(heading(tool==='text'?'Tambah teks':'Halaman '+(doc.at+1))+
          '<p>'+(tool==='text'?'Klik balon untuk meletakkan teks di tengahnya. Klik latar untuk memasang teks bebas.':'Pilih layer teks di kanvas untuk mengatur font, warna, dan posisi.')+'</p>'+
          '<button class="primary full" id="addText">'+ic('Type')+'Tambah teks</button><button class="outlined full" id="goScript">'+ic('ScrollText')+'Buka naskah</button>'+
          toggle('autoFit',config,'Sesuaikan ukuran teks')+toggle('autoClean',config,'Bersihkan saat diisi'));
    }
    el.innerHTML=content;
    if(tool==='repair')el.querySelector('select').value=config.repairMode;
    fields(config);if(tool==='multi')bindMulti();
    if($('goScript'))$('goScript').onclick=()=>{tab='script';sync()};
    if($('addText'))$('addText').onclick=()=>addText({x:clamp((stage.clientWidth/2-view.x)/view.z,0,page.w),y:clamp((stage.clientHeight/2-view.y)/view.z,0,page.h)},false);
    if($('widthFit'))$('widthFit').onclick=()=>fit('width');
    if($('pageFit'))$('pageFit').onclick=()=>fit();
    if($('sample'))$('sample').onclick=()=>{if(config.brushMode==='paint')return startDrop(config,'paint','Kuas');sourcePick=true;showActions();toast('Klik titik sumber di gambar.')}
  }
  el.scrollTop=scroll
}
function duplicate(){
  let l=active();if(!l)return;
  remember();let n={...clone(l),id:uid(),x:clamp(l.x+24,0,page.w),y:clamp(l.y+48,0,page.h)};
  page.layers.push(n);sel=n.id;sync();saveSoon()
}
function deleteLayer(){
  if(!active())return;
  remember();page.layers=page.layers.filter(l=>l.id!==sel);sel=null;sync();saveSoon()
}
function layerPanel(){
  $('panel').innerHTML=block(heading('Layer teks','<button class="link" id="createLayer">'+ic('Plus')+'Teks</button>')+
    '<div class="col">'+[...page.layers].reverse().map(l=>'<div class="item '+(sel===l.id?'selected':'')+'" data-layer="'+l.id+'">'+ic('Type')+'<span class="title">'+esc(l.text||'Tanpa teks')+'</span><button class="iconbtn" data-hide="'+l.id+'" title="'+(l.visible?'Sembunyikan':'Tampilkan')+'">'+ic(l.visible?'Eye':'EyeOff')+'</button></div>').join('')+
    '<div class="item" id="background"><img class="mini" src="'+page.thumb+'" alt=""><span class="title">Latar gambar</span>'+ic('Lock')+'</div></div>'+
    (active()?'<div class="row"><button class="link" id="editLayer">'+ic('SlidersHorizontal')+'Properti</button><div class="actions">'+tooltip('upLayer','ChevronUp','Naikkan')+tooltip('downLayer','ChevronDown','Turunkan')+tooltip('duplicate','Copy','Duplikat')+tooltip('delete','Trash2','Hapus')+'</div></div>':'')+
    '<p class="sub">Klik dua kali pada layer untuk menyunting tulisannya. Alat pembersih bekerja langsung pada latar.</p>');
  $('createLayer').onclick=()=>setTool('text');
  $('background').onclick=()=>{sel=null;sync()};
  $$('[data-layer]').forEach(b=>{
    b.onclick=e=>{
      let id=b.dataset.layer,l=findLayer(id);
      if(e.target.closest('[data-hide]')){remember();l.visible=!l.visible;saveSoon()}
      else{sel=id;template=styleOf(l)}
      sync()
    };
    b.ondblclick=()=>{sel=b.dataset.layer;editText()}
  });
  if(active()){
    $('duplicate').onclick=duplicate;$('delete').onclick=deleteLayer;$('editLayer').onclick=editText;
    let arr=page.layers,i=arr.indexOf(active());
    for(let [key,step] of [['upLayer',1],['downLayer',-1]]){
      $(key).disabled=!arr[i+step];$(key).onclick=()=>{remember();[arr[i],arr[i+step]]=[arr[i+step],arr[i]];sync();saveSoon()}
    }
  }
}
function scriptPanel(){
  const lines=scriptLines();
  $('panel').innerHTML=block(heading('Naskah terjemahan','<button class="link" id="importScript" title="TXT, TSV, atau SRT">'+ic('Upload')+'Impor naskah</button>')+
   '<p class="sub">Satu baris untuk satu balon. Gunakan <b>\\n</b> untuk memenggal dialog dalam balon yang sama.</p>'+
   '<textarea spellcheck="false" id="scriptInput" aria-label="Naskah terjemahan" placeholder="Tempel hasil terjemahan di sini…">'+esc(doc.script)+'</textarea>'+
   '<div class="row"><span class="sub" id="count"></span><button class="link" id="resetLine">Dari awal</button></div>'+
   '<button class="primary full" id="runScript">'+ic('MousePointerClick')+(placing?'Akhiri penempatan':'Pasang berurutan')+'</button>'+
   '<button class="outlined full" id="doMulti">'+ic('MessagesSquare')+(multi.length?'Isi '+multi.length+' balon terpilih':'Pilih beberapa balon')+'</button>'+
   toggle('autoClean',config,'Bersihkan saat diisi')+toggle('autoFit',config,'Sesuaikan ukuran teks')+
   '<label class="col"><span class="sub">Warp · Pemenggalan dialog baru</span><select data-field="scriptFlow"><option value="style">Ikuti gaya teks</option>'+Object.entries(flowNames).map(([k,v])=>'<option value="'+k+'" '+(config.scriptFlow===k?'selected':'')+'>'+v+'</option>').join('')+'</select></label>')+
   (page.layers.some(l=>l.bubble&&l.visible)?block('<button id="fitPage" class="outlined full">'+ic('Layers')+'Rapikan balon satu halaman</button>'):'')+
   block(heading('Antrean dialog')+'<div class="col" id="queue"></div>');
  fields(config);
  if($('fitPage'))$('fitPage').onclick=arrangePage;
  const queue=()=>{
    let rows=scriptLines();$('count').textContent=Math.min(rows.length,doc.line)+' / '+rows.length+' baris terpasang';
    $('queue').innerHTML=rows.map((s,i)=>'<button data-line="'+i+'" class="item script-line '+(i===doc.line?'selected':i<doc.line?'used':'')+'"><b>'+String(i+1).padStart(2,'0')+'</b><span>'+esc(s)+'</span><span class="space"></span>'+ic(i<doc.line?'Check':'Plus')+'</button>').join('')||'<p class="sub">Dialog muncul setelah kamu memasukkan naskah.</p>';
    $$('[data-line]').forEach(b=>b.onclick=()=>{doc.line=+b.dataset.line;startPlacing()});
    $('runScript').disabled=!rows.length;
  };queue();
  $('scriptInput').oninput=e=>{doc.script=e.target.value;doc.line=0;placing=false;$('runScript').innerHTML=ic('MousePointerClick')+'Pasang berurutan';queue();showActions();saveSoon()};
  $('resetLine').onclick=()=>{doc.line=0;sync();saveSoon()};
  $('importScript').onclick=()=>$('scriptFile').click();
  $('runScript').onclick=()=>{if(placing){placing=false;sync()}else startPlacing()};
  $('doMulti').onclick=()=>{if(multi.length)processMulti(true);else setTool('multi')};
}
function startPlacing(){
  if(repairPending)resetMask();
  if(!scriptLines().length)return toast('Isi naskah dulu.');
  if(doc.line>=scriptLines().length)doc.line=0;
  placing=true;tool='select';multi=[];sel=null;tab='script';document.body.classList.remove('drawer');sync();saveSoon()
}
async function processMulti(withText){
  if(!multi.length||busy)return;
  if(!withText||config.autoClean){
    if(multi.some(m=>m.manual&&m.w===page.w&&m.h===page.h))return toast('Sisakan latar di luar kotak untuk memulihkan warna.');
  }
  const rows=scriptLines();
  if(withText&&rows.length-doc.line<multi.length){
    tab='script';document.body.classList.add('drawer');sync();toast('Jumlah baris tersisa kurang. Tambah dialog atau pilih Dari awal.');return
  }
  remember();let n=0;
  // Apply removals only to layers present before this batch. Overlapping
  // manual regions must not delete a new caption placed moments earlier.
  const inserted=[];
  for(let m of multi){
    let b=m.manual?manualRegion(m):m.prepared||region(m.seedX,m.seedY);
    if(!b||Math.hypot(b.x-m.x,b.y-m.y)>Math.min(m.w,m.h)*.25){
      const original=undos.pop();
      if(original){
        page.layers=original.layers;sel=original.sel;doc.line=original.line;
        busy=true;const image=await loadImage(original.src).finally(()=>busy=false);ctx.clearRect(0,0,page.w,page.h);ctx.drawImage(image,0,0)
      }
      historyButtons();sync();toast('Batas balon berubah. Periksa toleransi warna dan pilih kembali balonnya.');return
    }
    useBubble({...b,kind:m.kind},withText?rows[doc.line++]:null,!withText||config.autoClean);if(withText)inserted.push(page.layers.pop());n++
  }
  if(inserted.length){page.layers.push(...inserted);sel=inserted.at(-1).id}
  if(!withText||config.autoClean)changedRaster();
  multi=[];tool='select';tab=withText?'script':'props';sync();saveSoon();toast(n+' balon '+(withText?'diisi.':'dibersihkan.'))
}

function editText(){
  if(!active())return;
  tool='select';tab='props';placing=false;document.body.classList.add('drawer');sync();$('panel').scrollTop=0;
  $('content').focus({preventScroll:true});$('content').select()
}
function addText(p,detect=true){
  let b=detect?region(p.x,p.y):null;
  remember();
  if(b){useBubble(b,'Teks baru',config.autoClean);if(config.autoClean)changedRaster()}
  else{let l=newLayer('Teks baru',p.x,p.y);page.layers.push(l);sel=l.id}
  editText();saveSoon()
}
function place(p){
  const rows=scriptLines();let str=rows[doc.line];
  if(!str){placing=false;sync();return}
  let b=region(p.x,p.y);
  remember();
  if(b){useBubble(b,str,config.autoClean);if(config.autoClean)changedRaster()}
  else{let l=newLayer(str,p.x,p.y);page.layers.push(l);sel=l.id;toast('Balon tidak terdeteksi. Teks dipasang bebas tanpa menghapus latar.')}
  doc.line++;
  if(doc.line>=rows.length){placing=false;toast('Semua dialog sudah dipasang.')}
  sync();saveSoon()
}
function point(e){
  const r=stage.getBoundingClientRect(),u=e.clientX-r.left,v=e.clientY-r.top;
  return {u,v,x:(u-view.x)/view.z,y:(v-view.y)/view.z}
}
function inside(p){return p.x>=0&&p.y>=0&&p.x<page.w&&p.y<page.h}
function brushLine(c,a,b,color){
  c.save();c.strokeStyle=color;c.fillStyle=color;c.lineWidth=config.brush;c.lineCap='round';c.lineJoin='round';
  c.beginPath();c.moveTo(a.x,a.y);c.lineTo(b.x,b.y);c.stroke();
  if(a.x===b.x&&a.y===b.y){c.beginPath();c.arc(b.x,b.y,config.brush/2,0,Math.PI*2);c.fill()}
  c.restore()
}
function stamp(a,b,g){
  let count=Math.ceil(Math.hypot(a.x-b.x,a.y-b.y)/Math.max(1,config.brush/5))||1;
  for(let i=1;i<=count;i++){
    let x=a.x+(b.x-a.x)*i/count,y=a.y+(b.y-a.y)*i/count;
    let size=config.brush,r=size/2;
    ctx.save();ctx.beginPath();ctx.arc(x,y,r,0,Math.PI*2);ctx.clip();
    ctx.drawImage(g.copy,x-r+g.sx,y-r+g.sy,size,size,x-r,y-r,size,size);ctx.restore()
  }
}
function drawGesture(p,g){
  if(g.mode==='brush'){
    if(g.copy)stamp(g.last,p,g);else brushLine(ctx,g.last,p,config.paint)
  }else{
    let a=g.start;
    if(config.shape==='rect'){
      mc.clearRect(0,0,page.w,page.h);mc.fillStyle='#ff345e';mc.fillRect(a.x,a.y,p.x-a.x,p.y-a.y);
      g.minX=Math.min(p.x,a.x);g.maxX=Math.max(p.x,a.x);g.minY=Math.min(p.y,a.y);g.maxY=Math.max(p.y,a.y)
    }else{
      brushLine(mc,g.last,p,'#ff345e');
      g.minX=Math.min(p.x,g.minX);g.maxX=Math.max(p.x,g.maxX);g.minY=Math.min(p.y,g.minY);g.maxY=Math.max(p.y,g.maxY)
    }
  }
  g.last=p
}
function finishGesture(cancel=false){
  let g=gesture;gesture=null;
  if(!g||!page)return;
  if(g.mode==='area'){if(cancel)position();else finishBox(g);return}
  if(g.mode==='repair'){
    if(cancel){resetMask();showActions()}else addStroke(g)
  }else if(g.mode==='drop'){
    endDrop(cancel?null:g.hex)
  }else if(g.mode==='brush'){changedRaster();saveSoon()}
  else if(['move','size','rotate','corner'].includes(g.mode)&&g.moved){saveSoon();panel();position()}
  else if(g.mode==='move'&&!cancel&&mobile())document.body.classList.add('drawer')
  if(g.mode==='pan')stage.style.cursor=preview||tool==='hand'?'grab':g.before
}
const pointers=new Map();
function pinchState(){
  let [a,b]=[...pointers.values()];
  return {dist:Math.max(2,Math.hypot(a.u-b.u,a.v-b.v)),u:(a.u+b.u)/2,v:(a.v+b.v)/2}
}
stage.onpointerdown=e=>{
  if(!page||busy||e.target.closest('button,#action')||e.button>1)return;
  e.preventDefault();stage.focus({preventScroll:true});
  const p=point(e);stage.setPointerCapture(e.pointerId);
  pointers.set(e.pointerId,p);
  if(pointers.size>1){
    finishGesture(true);gesture={mode:'pinch',last:pinchState()};return
  }
  if(dropper){
    gesture={mode:'drop',hex:sampleCanvas(p)};return
  }
  if(holdingSpace||tool==='hand'||e.button===1||preview){
    gesture={mode:'pan',last:p,before:stage.style.cursor};stage.style.cursor='grabbing';return
  }
  if(tool==='zoom'){zoomTo(view.z*(e.altKey?.8:1.25),p.u,p.v);return}
  if(tool==='multi'&&!placing&&config.pick!=='tap'){
    gesture={mode:'area',start:p,last:p};return
  }
  if(e.pointerType==='touch'&&(placing||['bubble','multi','text'].includes(tool))){
    gesture={mode:'tap',start:p,last:p,event:e};return
  }
  toolDown(e,p)
};
function toolDown(e,p){
  let edge=e.target.dataset.edge;
  const index=e.target.dataset.corner;
  if(index!==undefined&&active()?.quad){
    gesture={mode:'corner',index:+index,original:clone(active()),start:p};return
  }
  if(!inside(p)&&!edge){if(tool==='select'&&!placing){sel=null;sync()}return}
  if(placing){place(p);return}
  if(tool==='bubble'||tool==='multi'){
    const b=region(p.x,p.y);
    if(!b){toast('Batas balon belum terbaca. Coba Multi → Area, lalu seret di sekitar teks.');return}
    if(tool==='multi'){
      let i=multi.findIndex(v=>Math.hypot(v.x-b.x,v.y-b.y)<Math.min(b.h,b.w)*.25);
      if(i<0)multi.push(queued(b,p.x,p.y));else multi.splice(i,1);
      sync()
    }else{
      if(config.cleanMode==='smart'){smartBubble(b);return}
      remember();useBubble(b,null,true);changedRaster();sync();saveSoon();toast('Balon dibersihkan.',1400)
    }
    return
  }
  if(tool==='brush'||tool==='repair'){
    let cloning=tool==='brush'&&config.brushMode==='clone';
    if(tool==='brush'&&(e.altKey||sourcePick||cloning&&!clonePoint)){
      sourcePick=false;
      if(cloning)clonePoint={x:p.x,y:p.y};
      else{
        let c=ctx.getImageData(p.x,p.y,1,1).data;
        config.paint='#'+[...c.slice(0,3)].map(v=>v.toString(16).padStart(2,'0')).join('')
      }
      sync();return
    }
    if(tool==='repair'&&lastRepair){lastRepair=null;showActions()}
    gesture={mode:tool,start:p,last:p,minX:p.x,minY:p.y,maxX:p.x,maxY:p.y};
    if(cloning){
      let copy=document.createElement('canvas');copy.width=page.w;copy.height=page.h;copy.getContext('2d').drawImage(base,0,0);
      Object.assign(gesture,{copy,sx:clonePoint.x-p.x,sy:clonePoint.y-p.y})
    }
    if(tool==='brush')remember();
    drawGesture(p,gesture);return
  }
  let l=e.target.closest('#selection')?active():hit(p);
  if(tool==='text'&&!l){addText(p);return}
  if(l){
    sel=l.id;template=styleOf(l);tool='select';if(tab!=='layers')tab='props';
    gesture={mode:edge==='rotate'?'rotate':edge?'size':'move',start:p,original:clone(l),length:Math.hypot(p.x-l.x,p.y-l.y)||1,initialAngle:Math.atan2(p.y-l.y,p.x-l.x)};
    if(e.detail===2){editText();return}
  }else{sel=null;if(mobile())document.body.classList.remove('drawer')}
  sync()
};
stage.onpointermove=e=>{
  if(!page)return;
  let p=point(e);mouse=p;
  if(pointers.has(e.pointerId))pointers.set(e.pointerId,p);
  if(dropper){
    const hex=sampleCanvas(p);
    if(gesture?.mode==='drop')gesture.hex=hex;
    return
  }
  let ring=$('brushRing');
  if(!preview&&!placing&&(tool==='brush'||tool==='repair'&&config.shape==='brush')&&inside(p)){
    let size=config.brush*view.z;
    Object.assign(ring.style,{display:'block',left:p.u+'px',top:p.v+'px',width:size+'px',height:size+'px'})
  }else ring.style.display='none';
  const g=gesture;if(!g)return;
  if(g.mode==='area'){g.last=p;position();return}
  if(g.mode==='tap'){
    if(Math.hypot(p.u-g.start.u,p.v-g.start.v)>8){
      pan(p.u-g.start.u,p.v-g.start.v);
      gesture={mode:'pan',last:p,before:stage.style.cursor}
    }
    return
  }
  if(g.mode==='pinch'){
    if(pointers.size<2)return;
    const next=pinchState();zoomTo(view.z*next.dist/g.last.dist,g.last.u,g.last.v);pan(next.u-g.last.u,next.v-g.last.v);g.last=next
  }else if(g.mode==='pan'){pan(p.u-g.last.u,p.v-g.last.v);g.last=p}
  else if(['brush','repair'].includes(g.mode))drawGesture(p,g);
  else if(active()){
    let l=active(),o=g.original;
    if(!g.moved){
      if(Math.hypot(p.u-g.start.u,p.v-g.start.v)<3)return;
      remember();g.moved=true
    }
    if(g.mode==='corner')dragCorner(l,g,p);
    else if(g.mode==='move'){
      l.x=clamp(o.x+(p.u-g.start.u)/view.z,0,page.w);l.y=clamp(o.y+(p.v-g.start.v)/view.z,0,page.h)
    }else if(g.mode==='rotate'){
      let deg=(Math.atan2(p.y-l.y,p.x-l.x)-g.initialAngle)*180/Math.PI+o.angle;
      l.angle=e.shiftKey?Math.round(deg/15)*15:Math.round(deg)
    }else{
      let factor=Math.hypot(p.x-l.x,p.y-l.y)/g.length;
      l.w=clamp(Math.round(o.w*factor),12,page.w*2);l.size=clamp(Math.round(o.size*factor),4,1500);l.preferredSize=l.size;l.fixed=true
    }
    redraw()
  }
};
stage.onpointerup=stage.onpointercancel=e=>{
  if(gesture?.mode==='area')gesture.last=point(e);
  pointers.delete(e.pointerId);
  if(gesture?.mode==='pinch'&&pointers.size){gesture={mode:'pan',last:[...pointers.values()][0],before:'default'};return}
  if(gesture?.mode==='tap'&&e.type==='pointerup'){
    let g=gesture;gesture=null;toolDown(g.event,g.start)
  }
  finishGesture(e.type==='pointercancel')
};
stage.onpointerleave=()=>{$('brushRing').style.display='none';$('loupe').hidden=true};
stage.ondblclick=e=>{if(!preview&&!placing&&tool==='select'&&active()&&hit(point(e)))editText()};
stage.addEventListener('wheel',e=>{
  e.preventDefault();if(!page||gesture)return;
  let p=point(e);
  if(e.ctrlKey||e.metaKey||tool==='zoom'||(view.fit!=='width'&&page.h/page.w<2.6&&!e.shiftKey))
    zoomTo(view.z*Math.exp(-clamp(e.deltaY,-150,150)*.002),p.u,p.v);
  else pan(e.shiftKey?-e.deltaY:-e.deltaX,e.shiftKey?0:-e.deltaY)
},{passive:false});
$('undo').onclick=()=>historyMove(true);$('redo').onclick=()=>historyMove(false);
$('plus').onclick=()=>zoomTo(view.z*1.2);$('minus').onclick=()=>zoomTo(view.z/1.2);$('fit').onclick=()=>fit();
$('preview').onclick=$('closePreview').onclick=togglePreview;
$('zoom').onclick=()=>{
  let actions={fit:()=>fit(),width:()=>fit('width')},items=[['fit','Maximize','Pas halaman'],['width','MoveHorizontal','Pas lebar'],null];
  for(const n of [25,50,75,100,150,200,400]){items.push([n,'',n+'%']);actions[n]=()=>zoomTo(n/100)}
  pop($('zoom'),menu(items),actions)
};
document.addEventListener('keydown',e=>{
  const mod=e.ctrlKey||e.metaKey,k=e.key.toLowerCase();
  if($('modal').open||!page||busy)return;
  if(dropper){if(k==='escape')endDrop(null);return}
  if(k==='escape'){
    closePop();
    if(preview)togglePreview();
    else if(placing||tool!=='select')setTool('select');
    else{sel=null;sync();document.body.classList.remove('drawer')}
    return
  }
  if(mod&&k==='s'){e.preventDefault();downloadProject();return}
  if(e.target.matches('input,textarea,select,[contenteditable]'))return;
  if(e.code==='Space'){e.preventDefault();holdingSpace=true;return}
  if(gesture)return;
  if(mod&&['z','y','d','o','e'].includes(k)){
    e.preventDefault();
    if(k==='o')$('open').click();else if(k==='d')duplicate();else if(k==='e')exportImage('png');else historyMove(k==='z'&&!e.shiftKey);
    return
  }
  if(tool==='multi'&&multi.length&&['delete','backspace'].includes(k)){e.preventDefault();multi.pop();sync();return}
  if(mod)return;
  if(k==='p'){togglePreview();return}
  if(k==='0')fit();
  if(['=','+','-'].includes(k))zoomTo(view.z*(k==='-'?.8:1.25));
  if(preview)return;
  if(k==='i'){
    if(active()&&['select','text'].includes(tool))startDrop(active(),'color','Warna teks');
    else{config.brushMode='paint';setTool('brush');startDrop(config,'paint','Kuas')}
    return
  }
  if(k==='delete'||k==='backspace'){e.preventDefault();deleteLayer()}
  if(k==='enter'&&active()){e.preventDefault();editText()}
  if(k.startsWith('arrow')&&active()){
    e.preventDefault();let l=active(),n=e.shiftKey?10:1;
    remember('nudge'+sel);l.x=clamp(l.x+(k==='arrowright'?n:k==='arrowleft'?-n:0),0,page.w);
    l.y=clamp(l.y+(k==='arrowdown'?n:k==='arrowup'?-n:0),0,page.h);redraw();saveSoon()
  }
  let t=toolsList.find(t=>t&&t[3].toLowerCase()===k);if(t)setTool(t[0])
});
window.addEventListener('keyup',e=>{if(e.code==='Space')holdingSpace=false});
window.addEventListener('blur',()=>{holdingSpace=false;pointers.clear();finishGesture(true)});

function fileBase(s){return s.replace(/\.[^.]+$/,'').replace(/[\\/:*?"<>|]/g,'_').trim().slice(0,100)||'Inkora'}
function download(blob,name){
  if(!blob){toast('Ekspor gagal. Periksa batas ukuran kanvas browser.');return}
  let a=document.createElement('a');a.href=URL.createObjectURL(blob);a.download=name;document.body.append(a);a.click();a.remove();
  setTimeout(()=>URL.revokeObjectURL(a.href),30000)
}
function downloadProject(){
  if(!page)return;
  download(new Blob([JSON.stringify(doc)],{type:'application/json'}),fileBase(doc.title)+'.inkora')
}
async function exportImage(format){
  if(!page||busy)return;
  let c=document.createElement('canvas');c.width=page.w;c.height=page.h;
  let g=c.getContext('2d'),filename=fileBase(doc.title)+(doc.pages.length>1?'-'+String(doc.at+1).padStart(2,'0'):'');
  if(format==='jpeg'){g.fillStyle='white';g.fillRect(0,0,c.width,c.height)}
  try{
    if(format!=='text')g.drawImage(base,0,0);else filename+='-teks';
    if(format!=='bg')g.drawImage(ink,0,0);else filename+='-latar';
    const mime='image/'+(['jpeg','webp'].includes(format)?format:'png');
    const blob=await new Promise(resolve=>c.toBlob(resolve,mime,.96));
    if(blob)download(blob,filename+'.'+blob.type.split('/')[1].replace('jpeg','jpg'));
    else throw Error()
  }catch{toast('Tidak dapat mengekspor gambar sebesar ini di browser ini.')}
}
$('export').onclick=()=>pop($('export'),menu([['png','FileImage','PNG'],['jpeg','Image','JPEG'],['webp','ImageDown','WebP'],null,['text','Type','Teks transparan (PNG)'],['bg','Layers','Latar tanpa layer teks'],null,['project','FolderDown','Simpan proyek (.inkora)']]),
  {png:()=>exportImage('png'),jpeg:()=>exportImage('jpeg'),webp:()=>exportImage('webp'),text:()=>exportImage('text'),bg:()=>exportImage('bg'),project:downloadProject});
function validCanvas(w,h){return Number.isInteger(w)&&Number.isInteger(h)&&w>0&&h>0&&w<=32767&&h<=32767&&w*h<=43000000}
function pageFromImage(img,file){
  if(!validCanvas(img.width,img.height))throw Error('Gambar terlalu besar. Bagi menjadi beberapa panel di bawah 43 MP dan 32.767 piksel per sisi.');
  let c=document.createElement('canvas');c.width=img.width;c.height=img.height;
  c.getContext('2d').drawImage(img,0,0);
  let src=c.toDataURL();
  if(src.length<20)throw Error('Ukuran kanvas tidak didukung pada perangkat ini.');
  return {src,w:c.width,h:c.height,name:fileBase(file.name),thumb:thumbnail(c),layers:[]}
}
let addOnly=false;
function chooseImages(append){addOnly=append;$('images').click()}
$('open').onclick=()=>chooseImages(false);$('addPage').onclick=()=>chooseImages(true);
async function importFiles(files,append=false){
  if(!files.length||busy)return;
  if(dropper)endDrop(null);
  let f=files[0];
  if(/\.(inkora|json)$/i.test(f.name))return openProject(f);
  if(/\.(txt|srt|tsv)$/i.test(f.name))return readScript(f);
  if(/\.(woff2?|ttf|otf)$/i.test(f.name))return importFonts(files);
  busy=true;let pages=[],messages=[];
  for(let file of files){
    try{
      if(!/^image\/(png|jpeg|webp|gif|avif)$/.test(file.type)&&!/\.(png|jpe?g|webp|avif|gif)$/i.test(file.name))throw Error('Format tidak didukung. Gunakan PNG, JPG atau WebP.');
      pages.push(pageFromImage(await loadImage(await asURL(file)),file))
    }catch(err){messages.push(err.message)}
  }
  busy=false;
  if(!pages.length)return toast(messages[0],4000);
  if(append==='fresh')doc=fresh();
  if(append==='fresh'||doc.example&&!append&&pristine){doc.pages=[];doc.title=pages[0].name}
  const at=doc.pages.length;doc.pages.push(...pages);doc.example=false;await showPage(at);
  toast(pages.length+' halaman diimpor.'+(messages.length?' '+messages.length+' gagal. '+messages[0]:''),3000)
}
$('images').onchange=async e=>{const files=[...e.target.files];e.target.value='';await importFiles(files,addOnly)};
$('pages').onclick=()=>{
  let actions={add:()=>chooseImages(true),remove:()=>ask('Hapus halaman?','Halaman aktif beserta semua layer di dalamnya akan dihapus.',async()=>{
    doc.pages.splice(doc.at,1);await showPage(Math.min(doc.at,doc.pages.length-1))
  })};
  let html=doc.pages.map((p,i)=>{actions['p'+i]=()=>{if(doc.at!==i)showPage(i)};
    return '<button data-act="p'+i+'" class="page '+(i===doc.at?'on':'')+'"><img src="'+p.thumb+'" alt=""><span class="cut">'+(i+1)+'. '+esc(p.name)+'</span></button>'}).join('');
  html+=menu([null,['add','Plus','Tambah halaman'],doc.pages.length>1?['remove','Trash2','Hapus halaman aktif','danger']:null]);
  pop($('pages'),html,actions)
};
function rename(){
  modal('Nama proyek','<input aria-label="Nama proyek" id="rename" value="'+esc(doc.title)+'" maxlength="80"><button id="renameOk" class="primary full">Simpan</button>');
  $('rename').focus();$('rename').select();
  $('renameOk').onclick=()=>{if(!$('rename').value.trim())return;doc.title=$('name').textContent=$('rename').value.trim();saveSoon();dialogClose()};
  $('rename').onkeydown=e=>{if(e.key==='Enter')$('renameOk').click()}
}
$('project').onclick=()=>pop($('project'),menu([
  ['rename','Pencil','Ubah nama'],['save','FolderDown','Simpan proyek (.inkora)'],['open','FolderOpen','Buka proyek'],['fresh','FilePlus2','Proyek baru'],null,
  ['sampleMulti','MessagesSquare','Latihan Multi V5'],['demo','FileImage','Tambah contoh mentah'],['prev','Eye','Pratinjau'],['guide','CircleHelp','Panduan']
]),{rename,save:downloadProject,open:()=>$('projectFile').click(),
  fresh:()=>ask('Mulai proyek baru?','Cadangan lokal akan diganti setelah kamu memilih gambar. Unduh proyek sekarang jika ingin membukanya lagi.',()=>{addOnly='fresh';$('images').click()}),
  sampleMulti:async()=>{
    doc.pages.push(demoMulti());await showPage(doc.pages.length-1);
    config.pick='scan';setTool('multi');toast('Seret kotak untuk memindai enam balon latihan.')
  },
  demo:async()=>{doc.pages.push(await demo(true));await showPage(doc.pages.length-1);setTool('bubble');toast('Klik balon contoh untuk menghapus tulisan.')},
  prev:togglePreview,guide:help});
async function fontLoad(f){
  const face=await new FontFace(f.family,'url("'+f.data+'")').load();
  for(const old of document.fonts)if(old.family===f.family&&old!==face)document.fonts.delete(old);
  document.fonts.add(face)
}
async function importFonts(files){
  let n=0,first;
  for(const f of files){
    try{
      if(!/\.(ttf|otf|woff2?)$/i.test(f.name)||f.size>30*1024*1024)throw Error();
      let name=fileBase(f.name).replace(/[^\p{L}\p{N} _-]/gu,'').trim()||'Font',family=name,i=2;
      while(presets.some(x=>x.toLowerCase()===family.toLowerCase())||doc.fonts.some(q=>q.family.toLowerCase()===family.toLowerCase()))family=name+' '+i++;
      const data='data:application/octet-stream;base64,'+(await asURL(f)).split(',')[1];
      let item={family,data};await fontLoad(item);doc.fonts.push(item);if(!first)first=family;n++
    }catch{}
  }
  if(first){
    if(active()){
      remember();let l=active();l.font=first;delete l.rows;
      if(l.bubble&&config.autoFit&&!l.fixed)fitText(l,l.bubble)
    }
    template.font=first;saveSoon();sync()
  }
  toast(n+' font diimpor.'+(n<files.length?' Periksa format dan ukuran (maks. 30 MB).':''))
}
$('fonts').onchange=e=>{importFonts([...e.target.files]);e.target.value=''};
async function readScript(file){
  if(file.size>1500000)return toast('Berkas naskah terlalu besar.');
  let text=(await file.text()).replace(/^\uFEFF/,'').replace(/\r\n?/g,'\n');
  if(/\.srt$/i.test(file.name))text=text.trim().split(/\n\s*\n/).map(b=>b.split('\n').filter(s=>!/^\d+$/.test(s.trim())&&!s.includes('-->')).join('\\n')).join('\n');
  else if(/\.tsv$/i.test(file.name))text=text.split('\n').map(s=>s.split('\t').at(-1)).join('\n');
  const apply=()=>{doc.script=text;doc.line=0;placing=false;tab='script';document.body.classList.add('drawer');sync();saveSoon()};
  if(doc.script.trim())ask('Ganti naskah?','Teks di antrean akan diganti. Layer yang sudah dipasang tetap ada.',apply);else apply()
}
$('scriptFile').onchange=e=>{if(e.target.files[0])readScript(e.target.files[0]);e.target.value=''};
function cleanProject(raw){
  if(raw.version!==1||!Array.isArray(raw.pages)||!raw.pages.length||!raw.pages[raw.at]||!Array.isArray(raw.fonts)||typeof raw.script!=='string')throw Error();
  let o={...fresh(),title:String(raw.title).slice(0,120),at:+raw.at,script:raw.script,line:Math.max(0,parseInt(raw.line)||0),example:false};
  o.fonts=raw.fonts.map(f=>{
    if(presets.some(x=>x.toLowerCase()===String(f.family).toLowerCase())||!/^[\p{L}\p{N} _-]{1,120}$/u.test(f.family)||!/^data:application\/octet-stream;base64,[a-z0-9+/]+=*$/i.test(f.data))throw Error();
    return {family:String(f.family),data:String(f.data)}
  });
  const validSrc=s=>typeof s==='string'&&/^data:image\/(?:png|jpeg|webp);base64,[a-z0-9+/]+=*$/i.test(s);
  o.pages=raw.pages.map(p=>{
    if(!validCanvas(p.w,p.h)||!validSrc(p.src)||!validSrc(p.thumb)||!Array.isArray(p.layers))throw Error();
    return {src:p.src,thumb:p.thumb,name:String(p.name),w:p.w,h:p.h,layers:p.layers.map(l=>{
      let layer={id:uid(),text:String(l.text),x:+l.x,y:+l.y,w:clamp(+l.w,1,65534)};
      if(l.quad!=null){
        if(!Warp.valid(l.quad))throw Error();layer.quad=l.quad
      }
      for(const k of Object.keys(defaults)){
        if(Object.hasOwn(typeDefaults,k)){layer[k]=typeSettings(l)[k];continue}
        if(k in extraStyles&&l[k]===undefined){layer[k]=extraStyles[k];continue}
        if(typeof l[k]!==typeof defaults[k])throw Error();
        layer[k]=l[k]
      }
      if(![...presets,...o.fonts.map(f=>f.family)].includes(l.font)||![l.color,l.strokeColor,l.shadowColor,layer.endColor,layer.strokeEnd].every(v=>/^#[a-f0-9]{6}$/i.test(v))||![layer.x,layer.y,layer.w].every(Number.isFinite))throw Error();
      layer.size=clamp(layer.size,4,1500);
      if(l.fixed)layer.fixed=true;
      const normal=t=>t.trim().replace(/\s+/g,' ');
      if(Array.isArray(l.rows)&&l.rows.length<=24&&l.rows.every(v=>typeof v==='string')&&normal(l.rows.join(' '))===normal(layer.text))layer.rows=l.rows.slice();
      if(l.bubble&&l.bubble.w>0&&l.bubble.h>0&&[l.bubble.w,l.bubble.h,l.bubble.x,l.bubble.y].every(Number.isFinite))layer.bubble=locate(l.bubble);
      if(Object.hasOwn(kinds,l.kind))layer.kind=l.kind;
      if(Number.isFinite(l.preferredSize))layer.preferredSize=clamp(l.preferredSize,4,1500);
      return layer
    })}
  });
  return o
}
async function openProject(file){
  try{
    const next=cleanProject(JSON.parse(await file.text()));
    for(let p of next.pages){let im=await loadImage(p.src);if(im.width!==p.w||im.height!==p.h)throw Error()}
    const go=async()=>{
      try{await Promise.all(next.fonts.map(fontLoad));doc=next;tab='props';await showPage(doc.at);toast('Proyek dibuka.')}
      catch{toast('Font atau gambar dalam proyek tidak bisa dibuka.')}
    };
    if(pristine)await go();else ask('Buka proyek?','Proyek yang dibuka akan menggantikan cadangan lokal saat ini.',go)
  }catch{toast('Berkas proyek tidak valid atau rusak.')}
}
$('projectFile').onchange=e=>{if(e.target.files[0])openProject(e.target.files[0]);e.target.value=''};
for(let ev of ['dragenter','dragover'])window.addEventListener(ev,e=>{if(e.dataTransfer.types.includes('Files')){e.preventDefault();stage.classList.add('drag')}});
window.addEventListener('dragleave',e=>{if(!e.relatedTarget)stage.classList.remove('drag')});
window.addEventListener('drop',e=>{e.preventDefault();stage.classList.remove('drag');if(!$('modal').open)importFiles([...e.dataTransfer.files])});
window.addEventListener('paste',e=>{let files=[...e.clipboardData.files];if(files.length&&!$('modal').open){e.preventDefault();importFiles(files)}});
function help(){
  modal('Panduan Inkora',[
    ['Mulai menyunting','Impor gambar atau seret beberapa halaman ke kanvas. Pilih menu judul untuk menambahkan contoh mentah.'],
    ['Bersih dan Pulihkan','Klik di dalam balon polos yang tertutup. Untuk latar rumit, sapu tulisan sedikit demi sedikit dengan Pulihkan. Gunakan Kuas dan mode Kloning untuk menyambung garis.'],
    ['Menata teks','Klik Teks lalu pilih balon. Klik dua kali pada dialog untuk mengetik. Seret kotak, sudut, atau pegangan bawah untuk menggeser, mengubah ukuran, atau memutar.'],
    ['Pas & tengah','Pilih satu layer lalu tekan Pas & tengah untuk menyesuaikan ulang. Naskah → Rapikan balon satu halaman memperbaiki beberapa layer dari proyek lama sekaligus.'],
    ['Warp · Pemenggalan','Pilih susunan kata dan jumlah baris di Properti. Gunakan Manual dan Enter untuk menentukan jeda sendiri. Efek lengkung huruf tersedia terpisah.'],
    ['Bersih · Smart Repair','Pilih Smart Repair lalu ketuk balon. Mask huruf langsung dipakai untuk memperbaiki latar. Gunakan Pulihkan untuk menandai bagian lain secara manual.'],
    ['Perspektif dan gradasi','Aktifkan Perspektif pada layer teks, lalu tarik empat titik sudut. Gradasi teks dan Gradasi garis luar punya dua warna dan sudut yang terpisah.'],
    ['Pipet warna','Tekan ikon pipet di samping warna. Geser di atas kanvas lalu lepaskan pada warna tujuan. Tombol I juga bisa mengambil warna teks atau kuas.'],
    ['Multi dengan seleksi','Ketuk tiap balon, seret kotak Area untuk menentukan satu dialog sendiri, atau gunakan Pindai untuk mencari beberapa balon sekaligus. Ubah jenis dan urutan di Properti. Area mengganti seluruh isi kotak saat pembersihan aktif.'],
    ['Gaya balon','Pilih layer teks lalu buka Properti → Gaya balon. Pilih jenis dan simpan gaya. Gaya utama tiap jenis dipakai saat mengisi balon berikutnya. Ekspor dan impor gaya untuk pindah perangkat.'],
    ['Naskah dan Multi','Tempel terjemahan atau impor TXT, TSV, atau SRT. Pasang secara berurutan, atau tandai beberapa balon lalu pilih Isi naskah. Klik baris tertentu untuk mulai di sana.'],
    ['Simpan dan ekspor','Satu proyek terakhir disimpan di browser ini. Unduh berkas .inkora untuk cadangan termasuk font impor. Ekspor menghasilkan satu halaman aktif pada resolusi asli.']
  ].map(([t,p])=>'<div class="col"><b>'+t+'</b><p>'+p+'</p></div>').join('')+'<button class="outlined full" id="seeKeys">'+ic('Keyboard')+'Pintasan keyboard</button>');
  $('seeKeys').onclick=keys
}
function keys(){
  modal('Pintasan keyboard','<div class="col keys">'+[...toolsList.filter(Boolean).map(t=>[t[2],t[3]]),['Pipet warna','I'],['Geser sementara','Spasi + seret'],['Paskan halaman','0'],['Pratinjau','P'],['Batalkan / ulangi','Ctrl Z / Ctrl Y'],['Duplikat teks','Ctrl D'],['Simpan proyek','Ctrl S'],['Ekspor PNG','Ctrl E'],['Keluar dari alat','Esc']].map(([k,v])=>'<div class="row"><span>'+k+'</span><kbd>'+v+'</kbd></div>').join('')+'</div>')
}
$('keys').onclick=keys;$('help').onclick=help;
async function init(){
  await Promise.allSettled(presets.slice(0,6).map(name=>document.fonts.load('36px "'+name+'"')));
  db=await openDB();
  const data=await getLocal();
  if(data){
    try{
      let loaded=cleanProject(data);await Promise.all(loaded.fonts.map(fontLoad));doc=loaded;
      await showPage(doc.at,false);pristine=false;saveStatus('CheckCheck','Tersimpan');return
    }catch{toast('Cadangan tidak dapat dibuka. Contoh dimuat.');doc=fresh()}
  }
  doc.pages=[await demo()];await showPage(0,false);
  saveStatus('HardDrive','Lokal')
}
init().catch(err=>{console.error(err);toast('Editor gagal dimuat. Periksa berkas aset dan muat ulang.',8000)});


document.addEventListener('pointerdown',e=>{
  if(dropper&&!stage.contains(e.target))endDrop(null);
},true);
