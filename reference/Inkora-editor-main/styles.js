'use strict';
// Presets describe typography, never the text, position or perspective quad.
let styleBook={},stylesOpen=false,styleTarget=null,stylePick=0,bookReady=false;
const bookKey='inkora.bubble-styles.v3';
function readBook(raw){
  const book={};
  for(let k of Object.keys(kinds)){
    if(!Array.isArray(raw?.[k]))continue;
    book[k]=raw[k].slice(0,60).map(entry=>{
      const data=entry.style,style={};
      if(typeof entry.name!=='string'||!entry.name.trim()||!data)throw Error();
      for(const [key,value] of Object.entries(defaults)){
        if(['visible','angle'].includes(key))continue;
        if(Object.hasOwn(typeDefaults,key)){style[key]=typeSettings(data)[key];continue}
        if(typeof data[key]!==typeof value)throw Error();
        if(typeof value==='number'&&(!Number.isFinite(data[key])||Math.abs(data[key])>1500))throw Error();
        if(typeof value==='string'&&value.startsWith('#')&&!/^#[0-9a-f]{6}$/i.test(data[key]))throw Error();
        style[key]=data[key]
      }
      if(!/^[\p{L}\p{N} _-]{1,120}$/u.test(style.font)||!['left','center','right'].includes(style.align))throw Error();
      const limits={size:[4,1500],leading:[50,350],tracking:[-30,150],opacity:[0,100],strokeSize:[0,100],blur:[0,150],offset:[-150,150]};
      for(let [key,[lo,hi]] of Object.entries(limits))style[key]=clamp(style[key],lo,hi);
      return {name:entry.name.trim().slice(0,48),style}
    })
  }
  return book
}
function loadBook(){
  if(bookReady)return;
  bookReady=true;
  try{styleBook=readBook(JSON.parse(localStorage.getItem(bookKey)))}catch{}
}
function persistBook(message){
  try{localStorage.setItem(bookKey,JSON.stringify(styleBook));toast(message)}
  catch{toast('Gaya hanya tersimpan selama sesi ini. Ekspor gaya untuk menyimpannya.',4500)}
}
function styleAvailable(s){return presets.includes(s.font)||doc.fonts.some(f=>f.family===s.font)}
function defaultStyle(kind){
  loadBook();const style=styleBook[kind]?.[0]?.style;
  if(!style)return null;
  if(!styleAvailable(style)){toast('Impor font '+style.font+' untuk memakai gaya ini.');return null}
  return style
}
function stylesPanel(l){
  loadBook();
  if(styleTarget?.id!==l.id){styleTarget={id:l.id,kind:l.kind||l.bubble?.kind||'dialog'};stylePick=0}
  const k=styleTarget.kind,entries=styleBook[k]||[];
  stylePick=clamp(stylePick,0,Math.max(0,entries.length-1));
  const entry=entries[stylePick];
  const list=entries.map((item,i)=>'<option value="'+i+'" '+(i===stylePick?'selected':'')+'>'+esc(item.name)+(i?'':' · Utama')+'</option>').join('');
  return block('<details class="typeStyles" id="typeStyles" '+(stylesOpen?'open':'')+'><summary>'+ic('Layers')+'<span>Gaya balon</span><small>'+kinds[k]+'</small>'+ic('ChevronDown')+'</summary><div class="stack">'+
    '<label class="col"><span class="sub">Jenis balon</span><select id="typeChoice">'+kindOptions(k)+'</select></label>'+
    (entry?'<label class="col"><span class="sub">Gaya tersimpan</span><select id="styleChoice">'+list+'</select></label>'+
      '<div class="styleSample"><canvas id="styleSample" width="520" height="102"></canvas></div>'+
      '<div class="row"><span class="sub">'+esc(entry.style.font)+' · '+entry.style.size+' px</span><div class="actions">'+(stylePick?'<button id="styleMain" class="link" style="width:auto">Jadikan utama</button>':'')+
      tooltip('styleDelete','Trash2','Hapus gaya')+'</div></div>':'<p class="sub">Belum ada gaya tersimpan untuk jenis ini.</p>')+
    '<div class="grid"><button id="styleSave" class="accent">Simpan gaya</button><button id="styleLoad" class="primary" '+(!entry?'disabled':'')+'>Muat gaya</button></div>'+
    '<label class="row">Pakai otomatis per jenis<input id="autoStyle" type="checkbox" '+(config.autoStyles?'checked':'')+'></label>'+
    '<div class="row"><button class="link" id="stylesImport">Impor gaya</button><button class="link" id="stylesExport">Ekspor semua</button></div>'+
    '<p class="sub">Gaya utama berlaku untuk balon baru. Font impor perlu tersedia di proyek ini.</p></div></details>')
}
function bindStyles(l){
  const k=styleTarget.kind,list=styleBook[k]||[],entry=list[stylePick];
  $('typeStyles').ontoggle=e=>{if(e.target.isConnected)stylesOpen=e.target.open};
  $('typeChoice').onchange=e=>{stylesOpen=true;styleTarget.kind=e.target.value;stylePick=0;panel()};
  $('autoStyle').onchange=e=>config.autoStyles=e.target.checked;
  function assign(){
    l.kind=k;if(l.bubble)l.bubble.kind=k;
    template=styleOf(l);saveSoon();sync()
  }
  if(entry){
    const c=$('styleSample').getContext('2d'),s=entry.style;
    c.fillStyle=s.color.toLowerCase()==='#ffffff'?'#45516a':'#e2e8f7';c.fillRect(0,0,520,102);
    const factor=40/s.size;
    paintLayer(c,{...s,text:'Aa  Dialog',size:40,x:260,y:51,w:490,align:'center',leading:100,tracking:clamp(s.tracking*factor,-2,10),strokeSize:Math.min(12,s.strokeSize*factor),angle:0,visible:true});
    $('styleChoice').onchange=e=>{stylePick=+e.target.value;panel()};
    $('styleLoad').onclick=()=>{
      if(!styleAvailable(s))return toast('Impor font '+s.font+' terlebih dahulu.');
      remember();Object.assign(l,s);delete l.rows;l.preferredSize=s.size;l.fixed=true;if(l.flow!=='auto'||l.rowCount){l.fixed=false;reflow(l)}assign();toast('Gaya diterapkan ke layer ini.')
    };
    $('styleDelete').onclick=()=>ask('Hapus gaya?',entry.name+' akan dihapus dari daftar '+kinds[k]+'.',()=>{
      list.splice(stylePick,1);stylePick=0;persistBook('Gaya dihapus.');panel()
    });
    if($('styleMain'))$('styleMain').onclick=()=>{list.unshift(list.splice(stylePick,1)[0]);stylePick=0;persistBook('Gaya utama diperbarui.');panel()}
  }
  $('styleSave').onclick=()=>{
    modal('Simpan gaya','<p>Gaya baru menjadi pilihan utama untuk '+kinds[k]+'.</p><label class="col">Nama gaya<input id="styleName" maxlength="48" value="'+esc(kinds[k]+' '+(list.length+1))+'"></label><p id="saveHint" class="sub"></p><button id="saveType" class="primary">Simpan</button>');
    const name=$('styleName'),hint=$('saveHint');
    (name.oninput=()=>{
      const exists=list.some(i=>i.name===name.value.trim());
      hint.textContent=exists?'Gaya dengan nama ini akan diperbarui.':'Font, warna, gradasi, garis luar, bayangan, dan Warp ikut tersimpan.';
      $('saveType').disabled=!name.value.trim()||(!exists&&list.length>=60);
      if(!exists&&list.length>=60)hint.textContent='Batas 60 gaya per jenis tercapai.'
    })();
    $('saveType').onclick=()=>{
      const style=styleOf(l);delete style.visible;delete style.angle;
      styleBook[k]=[{name:name.value.trim(),style},...list.filter(i=>i.name!==name.value.trim())];
      stylePick=0;dialogClose();remember();persistBook('Gaya disimpan untuk '+kinds[k]+'.');assign()
    };
    name.onkeydown=e=>{if(e.key==='Enter')$('saveType').click()};
    name.focus();name.select()
  };
  $('stylesExport').onclick=()=>{
    if(!Object.values(styleBook).some(a=>a.length))return toast('Simpan satu gaya dahulu.');
    download(new Blob([JSON.stringify({inkoraStyles:1,book:styleBook},null,2)],{type:'application/json'}),'Inkora-Gaya.json')
  };
  $('stylesImport').onclick=()=>{
    const input=document.createElement('input');input.type='file';input.accept='.json,application/json';
    input.onchange=async()=>{
      try{
        if(!input.files.length)return;
        if(input.files[0].size>1000000)throw Error();
        const raw=JSON.parse(await input.files[0].text());
        if(raw.inkoraStyles!==1)throw Error();
        const incoming=readBook(raw.book);if(!Object.values(incoming).some(a=>a.length))throw Error();
        ask('Gabungkan gaya?','Gaya dengan nama yang sama akan diperbarui. Gaya utama dari berkas akan dipakai untuk jenis yang diimpor.',()=>{
          const merged={...styleBook};
          for(const [type,items] of Object.entries(incoming)){
            merged[type]=items.concat((merged[type]||[]).filter(e=>!items.some(i=>i.name===e.name)));
            if(merged[type].length>60)return toast('Batas 60 gaya terlampaui. Hapus beberapa gaya dan ulangi.')
          }
          styleBook=merged;stylePick=0;persistBook('Gaya berhasil diimpor.');panel()
        })
      }catch{toast('Gunakan berkas JSON hasil Ekspor semua gaya Inkora.')}
    };input.click()
  }
}
