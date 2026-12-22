'use strict';
const palette=['#ffffff','#e1e6ef','#a1acbf','#606b80','#363e51','#161820','#000000','#f13858','#ff793f','#ffd54b','#18bd84','#3b86ff','#824ae9','#f35ab4'];
let recent=[],dropper=null;
const toHex=rgb=>'#'+Array.from(rgb).slice(0,3).map(x=>Math.round(x).toString(16).padStart(2,'0')).join('');
const toRgb=hex=>[1,3,5].map(i=>parseInt(hex.slice(i,i+2),16));
function hsv(hex){
  let [r,g,b]=toRgb(hex).map(c=>c/255),v=Math.max(r,g,b),d=v-Math.min(r,g,b);
  let h=!d?0:v===r?(g-b)/d:v===g?2+(b-r)/d:4+(r-g)/d;
  return [(h*60+360)%360,v?d/v:0,v]
}
function hsvHex(h,s,v){
  return toHex([5,3,1].map(i=>{let k=(i+h/60)%6;return 255*v*(1-s*Math.max(0,Math.min(1,k,4-k)))}))
}
function commitColor(obj,k,hex){
  recent=[hex,...recent.filter(v=>v!==hex)].slice(0,7);
  if(obj!==config){
    if(findLayer(obj.id)!==obj)return;
    if(obj[k]!==hex)remember();
    obj[k]=hex;template=styleOf(obj);saveSoon()
  }else obj[k]=hex;
  sync()
}
function colorField(k,obj,title){
  return '<div class="colorControl"><button type="button" class="colorValue" data-color="'+k+'" aria-label="'+title+'" title="'+title+'"><i style="background:'+obj[k]+'"></i>'+obj[k].toUpperCase()+'</button><button type="button" class="dropBtn" data-drop="'+k+'" aria-label="Pipet '+title.toLowerCase()+'" title="Pipet '+title.toLowerCase()+'">'+ic('Pipette')+'</button></div>'
}
function paintStyles(l){
  const gradient=(stroke)=>{
    const a=stroke?'strokeColor':'color',b=stroke?'strokeEnd':'endColor',angle=stroke?'strokeDirection':'direction';
    const label=stroke?'garis luar':'teks';
    return '<div class="col"><div class="colorPair">'+colorField(a,l,'Awal gradasi '+label)+colorField(b,l,'Akhir gradasi '+label)+'</div>'+
      '<div class="rampPreview" id="'+angle+'Preview" style="background:linear-gradient('+(l[angle]+90)+'deg,'+l[a]+','+l[b]+')"></div>'+
      '<div class="row"><div class="space">'+range(angle,l,'Sudut '+label,0,360,'°')+'</div><button class="iconbtn swap" aria-label="Tukar warna '+label+'" title="Tukar warna" data-swap="'+a+','+b+'">'+ic('ArrowLeftRight')+'</button></div></div>'
  };
  return block(heading('Tampilan')+
    '<div class="grid two"><div class="col"><span class="sub">Warna teks</span>'+colorField('color',l,'Warna teks')+'</div><label><span class="sub">Opasitas</span>'+numeric('opacity',l,'Opasitas',0,100,'','%')+'</label></div>'+
    toggle('gradient',l,'Gradasi teks','Blend')+(l.gradient?gradient(false):'')+
    toggle('stroke',l,'Garis luar','CircleDashed')+
    (l.stroke?'<div class="grid two">'+colorField('strokeColor',l,'Warna garis luar')+numeric('strokeSize',l,'Tebal garis',1,100,'','px')+'</div>'+toggle('strokeGradient',l,'Gradasi garis luar','Blend')+(l.strokeGradient?gradient(true):''):'')+
    toggle('shadow',l,'Bayangan','Layers')+(l.shadow?'<div class="grid two">'+colorField('shadowColor',l,'Warna bayangan')+numeric('blur',l,'Radius kabur',0,150,'','px')+'</div>'+range('offset',l,'Jarak bayangan',-50,50,' px'):''))
}
function bindColors(obj){
  $$('[data-color]').forEach(b=>b.onclick=()=>chooseColor(obj,b.dataset.color,b.title));
  $$('[data-drop]').forEach(b=>b.onclick=()=>startDrop(obj,b.dataset.drop,b.title.slice(6)));
  $$('[data-swap]').forEach(b=>b.onclick=()=>{
    const [a,c]=b.dataset.swap.split(',');remember();[obj[a],obj[c]]=[obj[c],obj[a]];
    template=styleOf(obj);sync();saveSoon()
  })
}
function chooseColor(obj,k,title){
  const before=obj[k],dlg=$('modal');
  let [h,s,v]=hsv(before),value=before;
  const chips=list=>'<div class="swatchGrid">'+list.map(c=>'<button type="button" title="'+c+'" aria-label="'+c+'" data-chip="'+c+'" style="background:'+c+'"></button>').join('')+'</div>';
  dlg.classList.add('picker');
  modal(title,
    '<div class="col"><div id="svBox" aria-label="Saturasi dan kecerahan"><b></b></div><input id="rainbow" aria-label="Rona" type="range" min="0" max="360"></div>'+
    '<div class="row"><div class="chipCompare"><span style="background:'+before+'"></span><span id="newChip"></span></div><input autocomplete="off" spellcheck="false" id="hex" maxlength="7" aria-label="Kode HEX"><button id="pipet" class="outlined">'+ic('Pipette')+'Pipet</button></div>'+
    '<div class="grid three">'+['R','G','B'].map((name,i)=>'<div class="box">'+name+'<input aria-label="'+name+'" type="number" min="0" max="255" id="rgb'+i+'"></div>').join('')+'</div>'+
    '<div class="col"><span class="sub">Palet</span>'+chips(palette)+'</div>'+
    (recent.length?'<div class="col"><span class="sub">Terakhir dipakai</span>'+chips(recent)+'</div>':'')+
    '<div class="grid"><button class="outlined" id="cancelColor">Batal</button><button class="primary" id="useColor">Pakai warna</button></div>');
  function update(input){
    value=hsvHex(h,s,v);
    $('newChip').style.background=value;
    $('svBox').style.backgroundColor='hsl('+h+' 100% 50%)';
    const knob=$('svBox').firstElementChild;knob.style.left=s*100+'%';knob.style.top=(1-v)*100+'%';
    $('rainbow').value=h;
    $('hex').setCustomValidity('');$('useColor').disabled=false;
    if(input!=='hex')$('hex').value=value.toUpperCase();
    toRgb(value).forEach((n,i)=>{if(input!=='rgb'+i)$('rgb'+i).value=n});
    if(obj!==config){
      const old=obj[k];obj[k]=value;redraw();obj[k]=old
    }
  }
  function close(){
    dlg.classList.remove('picker');dlg.oncancel=null;dialogClose();redraw()
  }
  function use(){close();commitColor(obj,k,value)}
  $('dismiss').onclick=$('cancelColor').onclick=close;
  dlg.oncancel=e=>{e.preventDefault();close()};
  $('useColor').onclick=use;
  $('pipet').onclick=()=>{close();startDrop(obj,k,title)};
  $('rainbow').oninput=e=>{h=Number(e.target.value);update()};
  function sample(e){
    let r=$('svBox').getBoundingClientRect();
    s=clamp((e.clientX-r.left)/r.width,0,1);v=1-clamp((e.clientY-r.top)/r.height,0,1);update()
  }
  $('svBox').onpointerdown=e=>{e.currentTarget.setPointerCapture(e.pointerId);sample(e)};
  $('svBox').onpointermove=e=>{if(e.currentTarget.hasPointerCapture(e.pointerId))sample(e)};
  $('hex').oninput=e=>{
    let t=e.target.value.replace(/^#/,'').trim();
    if(/^[0-9a-f]{3}$/i.test(t))t=[...t].map(c=>c+c).join('');
    if(!/^[0-9a-f]{6}$/i.test(t)){$('hex').setCustomValidity('Gunakan 3 atau 6 digit HEX.');$('useColor').disabled=true;return}
    [h,s,v]=hsv('#'+t);update('hex')
  };
  $('hex').onfocus=e=>e.target.select();
  for(let i=0;i<3;i++){
    $('rgb'+i).oninput=e=>{
      const rgb=toRgb(value);rgb[i]=clamp(+e.target.value,0,255);
      [h,s,v]=hsv(toHex(rgb));update('rgb'+i)
    };
    $('rgb'+i).onchange=()=>update()
  }
  $$('[data-chip]',dlg).forEach(b=>b.onclick=()=>{[h,s,v]=hsv(b.dataset.chip);update()});
  update()
}
function startDrop(obj,k,title){
  if(!page||busy)return;
  dropper={obj,k,title,open:document.body.classList.contains('drawer')};
  sourcePick=false;
  document.body.classList.add('sampling');document.body.classList.remove('drawer');
  stage.focus({preventScroll:true});$('brushRing').style.display='none';
  $('action').hidden=false;
  $('action').innerHTML=ic('Pipette')+'Pipet · '+esc(title)+'<button class="accent" id="dropCancel">Batal</button>';
  $('dropCancel').onclick=()=>endDrop(null)
}
function endDrop(hex){
  if(!dropper)return;
  let {obj,k,open}=dropper;dropper=null;
  document.body.classList.remove('sampling');document.body.classList.toggle('drawer',open);
  $('loupe').hidden=true;
  if(hex){commitColor(obj,k,hex);toast('Warna '+hex.toUpperCase()+' dipakai.',1400)}
  else sync()
}
function sampleCanvas(p){
  if(!inside(p)){$('loupe').hidden=true;return null}
  let x=Math.floor(p.x),y=Math.floor(p.y),el=$('loupe');
  let c=el.firstElementChild.getContext('2d',{willReadFrequently:true});
  c.imageSmoothingEnabled=false;c.clearRect(0,0,121,121);
  for(const img of [base,ink])c.drawImage(img,x-5,y-5,11,11,0,0,121,121);
  const hex=toHex(c.getImageData(60,60,1,1).data);
  c.lineWidth=1;c.strokeStyle='white';c.strokeRect(54.5,54.5,12,12);
  c.strokeStyle='#161820';c.strokeRect(55.5,55.5,10,10);
  el.hidden=false;el.lastElementChild.textContent=hex.toUpperCase();
  el.style.left=clamp(p.u-53,4,stage.clientWidth-111)+'px';
  el.style.top=clamp(p.v<150?p.v+30:p.v-151,4,stage.clientHeight-127)+'px';
  el.style.borderColor=hex;return hex
}
