'use strict';
const kinds={dialog:'Dialog',narration:'Narasi kotak',joined:'Balon menyatu',thought:'Pikiran / sinar',system:'Panel sistem',sfx:'Efek suara'};
function kindOptions(kind){
  return Object.entries(kinds).map(([k,v])=>'<option value="'+k+'" '+(k===kind?'selected':'')+'>'+v+'</option>').join('')
}
function renderMulti(){
  const how={tap:'Ketuk satu bagian balon. Ketuk lagi untuk melepas pilihan.',area:'Seret satu kotak mengelilingi teks. Ulangi untuk tiap dialog. Saat dibersihkan, seluruh isi kotak diganti dari warna tepinya.',scan:'Seret mengelilingi beberapa balon. Periksa urutan dan jenis sebelum mengisi naskah.'};
  const rows=scriptLines().slice(doc.line);
  let html=block(heading('Multi balon','<span class="countPill">'+multi.length+' dipilih</span>')+
    '<div class="group">'+choice('pick','tap','','Ketuk',config)+choice('pick','area','','Area',config)+choice('pick','scan','','Pindai',config)+'</div>'+
    '<p class="sub">'+how[config.pick]+'</p>'+
    (config.pick==='area'?'<label class="col"><span class="sub">Jenis area baru</span><select data-field="areaKind">'+kindOptions(config.areaKind)+'</select></label>':'')+
    (config.pick==='scan'?'<div class="group">'+choice('read','ltr','','Kiri ke kanan',config)+choice('read','rtl','','Kanan ke kiri',config)+'</div>':'')+
    '<button id="goScript" class="outlined full">'+ic('ScrollText')+(rows.length?rows.length+' baris tersisa':'Buka naskah')+'</button>');
  if(multi.length)html+=block(heading('Urutan baca','<button id="removeLast" class="link">Lepas terakhir</button>')+
    multi.map((m,i)=>'<div class="multiItem"><div class="row"><b>'+(i+1)+'</b><select data-kind="'+i+'" aria-label="Jenis balon '+(i+1)+'">'+kindOptions(m.kind)+'</select>'+
    '<button class="iconbtn" data-up="'+i+'" aria-label="Naikkan balon '+(i+1)+'" '+(i?'':'disabled')+'>↑</button><button class="iconbtn" data-rm="'+i+'" aria-label="Lepas balon '+(i+1)+'">'+ic('X')+'</button></div>'+
    '<span class="sub">'+(m.manual?'Area · ':'')+esc(rows[i]||'Belum ada dialog')+'</span></div>').join(''));
  return html+block(heading('Saat mengisi')+toggle('autoClean',config,'Bersihkan saat diisi')+toggle('autoFit',config,'Sesuaikan ukuran teks')+toggle('autoStyles',config,'Pakai gaya per jenis')+
    (config.pick!=='area'?range('tol',config,'Toleransi warna',4,98):'')+'<p class="sub">Untuk menyimpan gaya, pilih layer teks lalu buka Gaya balon.</p>')
}
function bindMulti(){
  if($('removeLast'))$('removeLast').onclick=()=>{multi.pop();sync()};
  $$('[data-rm]').forEach(el=>el.onclick=()=>{multi.splice(+el.dataset.rm,1);sync()});
  $$('[data-up]').forEach(el=>el.onclick=()=>{const i=+el.dataset.up;[multi[i-1],multi[i]]=[multi[i],multi[i-1]];sync()});
  $$('[data-kind]').forEach(el=>el.onchange=()=>{multi[+el.dataset.kind].kind=el.value;position()})
}
function markBoxes(z){
  return multi.concat(gesture?.mode==='area'?[dragBox(gesture)]:[]).map((v,i)=>{
    const points=v.prepared?.outline;
    if(points?.length>2){
      const xs=points.map(p=>p[0]),ys=points.map(p=>p[1]);
      const x=Math.min(...xs),y=Math.min(...ys),w=Math.max(...xs)-x,h=Math.max(...ys)-y;
      const path=points.map(([a,b])=>(a-x)+','+(b-y)).join(' ');
      return '<svg class="bubbleTrace" style="left:'+x*z+'px;top:'+y*z+'px;width:'+w*z+'px;height:'+h*z+'px" viewBox="0 0 '+w+' '+h+'"><polygon vector-effect="non-scaling-stroke" points="'+path+'"/></svg><span class="bubbleNumber" style="left:'+v.x*z+'px;top:'+v.y*z+'px">'+(i+1)+'</span>'
    }
    return '<div class="'+(v.shape==='rect'?'square ':'')+(i===multi.length?'dragBox':'')+'" style="left:'+(v.x-v.w/2)*z+'px;top:'+(v.y-v.h/2)*z+'px;width:'+v.w*z+'px;height:'+v.h*z+'px">'+
      (i===multi.length?'':'<span>'+(i+1)+'</span>')+'</div>'
  }).join('')
}
function dragBox(g){
  let l=clamp(Math.floor(Math.min(g.start.x,g.last.x)),0,page.w),r=clamp(Math.ceil(Math.max(g.start.x,g.last.x)),0,page.w),
      t=clamp(Math.floor(Math.min(g.start.y,g.last.y)),0,page.h),b=clamp(Math.ceil(Math.max(g.start.y,g.last.y)),0,page.h);
  return {x:(l+r)/2,y:(t+b)/2,w:r-l,h:b-t,shape:'rect',manual:true,kind:config.areaKind}
}
function queued(b,x=b.x,y=b.y){
  return {...locate(b),seedX:x,seedY:y,prepared:b.auto?b:null}
}
function finishBox(g){
  const box=dragBox(g);
  if(box.w<6||box.h<6){
    const i=multi.findIndex(v=>Math.abs(v.x-box.x)<v.w/2&&Math.abs(v.y-box.y)<v.h/2);
    if(i>=0)multi.splice(i,1);else toast('Seret untuk membuat kotak seleksi.');
  }else if(config.pick==='scan'){
    const a=Balloons.scan(ctx,box,config.tol);
    const remaining=a.filter(b=>!multi.some(m=>Math.hypot(b.x-m.x,b.y-m.y)<Math.min(b.w,b.h)*.2));
    const n=remaining.length;
    while(remaining.length){
      remaining.sort((u,v)=>u.y-v.y);
      const first=remaining[0],line=remaining.filter(b=>b.y-first.y<Math.min(b.h,first.h)*.42||b===first);
      line.sort((a,b)=>config.read==='rtl'?b.x-a.x:a.x-b.x);
      for(const b of line){multi.push(queued(b));remaining.splice(remaining.indexOf(b),1)}
    }
    toast(n?n+' balon ditambahkan. Periksa urutan baca.':'Tidak ada balon baru. Gunakan Area untuk memilih manual.')
  }else if(box.w===page.w&&box.h===page.h&&config.autoClean)toast('Sisakan sedikit latar di luar kotak sebagai sampel warna.');
  else if(box.w*box.h>1800000)toast('Buat kotak lebih rapat di sekitar tulisan.');
  else multi.push(box);
  sync()
}
function manualRegion(b){
  const l=b.x-b.w/2,t=b.y-b.h/2,r=l+b.w,bot=t+b.h;
  const contains=(x,y)=>x>=l&&y>=t&&x<r&&y<bot;
  let x=Math.max(0,l-16),y=Math.max(0,t-16),w=Math.min(page.w,r+16)-x,h=Math.min(page.h,bot+16)-y;
  const color=Array.from(ctx.getImageData(Math.max(0,l-1),t,1,1).data.slice(0,3));
  return {...b,color,contains,apply(){
    const alpha=new Uint8Array(w*h*4);
    for(let j=t;j<bot;j++)for(let i=l;i<r;i++)alpha[4*((j-y)*w+i-x)+3]=255;
    return Cleaner.repair(ctx,{getImageData:()=>({data:alpha})},{x,y,w,h},'all',0,0,'gradient')
  }}
}

// Optional local practice page. Draw everything at the same resolution used
// for detection. No sample uses imported material or preset data.
function demoMulti(){
  const c=document.createElement('canvas');c.width=1000;c.height=1380;
  const p=c.getContext('2d'),outline='#191c33';
  const bg=p.createLinearGradient(0,0,750,1380);
  bg.addColorStop(0,'#fff1e5');bg.addColorStop(.53,'#dedff9');bg.addColorStop(1,'#252653');
  p.fillStyle=bg;p.fillRect(0,0,1000,1380);
  p.lineWidth=2;p.strokeStyle='#ffffff85';
  for(let i=0;i<26;i++){
    p.beginPath();p.moveTo(i*46-180,0);p.lineTo(i*46+100,1380);p.stroke()
  }
  p.lineJoin='round';p.textAlign='center';p.textBaseline='middle';
  const caption=(text,x,y,size=33)=>{
    p.font=size+'px "Inkora Comic", sans-serif';p.fillStyle=outline;
    for(let [i,line] of text.entries())p.fillText(line,x,y+(i-(text.length-1)/2)*size*1.16)
  };
  function group(draw){
    p.fillStyle='#ffffff';p.strokeStyle=outline;p.lineWidth=10;
    p.beginPath();draw();p.stroke();p.fill()
  }
  group(()=>{p.rect(82,74,456,182);p.rect(464,213,454,167)});
  caption(['Three nights','later...'],310,163);
  caption(['At the observatory.'],691,296,29);
  group(()=>{
    p.ellipse(349,644,191,170,0,0,Math.PI*2);
    p.moveTo(822,607);p.ellipse(645,607,177,181,0,0,Math.PI*2)
  });
  caption(['Did you','see that?'],330,644,35);
  caption(['A shooting','star!'],660,607,35);
  p.save();p.translate(260,1080);p.fillStyle=outline;
  for(let i=0;i<148;i++){
    const t=i*Math.PI/74,d=1.19+.055*Math.cos(i*2.8);
    p.beginPath();
    p.moveTo(153*Math.cos(t-.024),196*Math.sin(t-.024));
    p.lineTo(153*d*Math.cos(t),196*d*Math.sin(t));
    p.lineTo(153*Math.cos(t+.024),196*Math.sin(t+.024));p.fill()
  }
  p.beginPath();p.ellipse(0,0,154,197,0,0,Math.PI*2);p.fillStyle='white';p.fill();p.restore();
  caption(['Make','a wish.'],260,1080,38);
  const blue=p.createLinearGradient(0,942,0,1218);
  blue.addColorStop(0,'#0f5799');blue.addColorStop(.57,'#12a8cb');blue.addColorStop(1,'#95fafa');
  p.fillStyle=blue;p.strokeStyle='#47e6f5';p.lineWidth=6;p.fillRect(510,942,430,276);p.strokeRect(510,942,430,276);
  p.strokeStyle=outline;p.fillStyle='white';p.lineWidth=8;p.font='bold 38px "DM Sans"';
  p.strokeText('WISH SENT',725,1080);p.fillText('WISH SENT',725,1080);
  return {name:'Latihan Multi V5',w:c.width,h:c.height,src:c.toDataURL(),thumb:thumbnail(c),layers:[]}
}
