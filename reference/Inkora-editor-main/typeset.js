'use strict';
const flowNames={auto:'Otomatis',oval:'Oval',box:'Kotak',diamond:'Berlian',pyramid:'Piramida',reverse:'Terbalik',hourglass:'Jam pasir',manual:'Manual'};
const warpNames={none:'Normal',arc:'Busur',wave:'Gelombang',bulge:'Cembung',flag:'Bendera',rise:'Miring',fan:'Kipas',pinch:'Cekung'};
const typeDefaults={rowCount:0,flow:'auto',warp:'none',bend:50,coverage:76};
function typeSettings(l){
  return {
    rowCount:Number.isInteger(l.rowCount)?clamp(l.rowCount,0,16):0,
    flow:Object.hasOwn(flowNames,l.flow)?l.flow:'auto',
    warp:Object.hasOwn(warpNames,l.warp)?l.warp:'none',
    bend:Number.isFinite(l.bend)?clamp(l.bend,-100,100):50,
    coverage:Number.isFinite(l.coverage)?clamp(l.coverage,55,94):typeDefaults.coverage
  }
}
function alphabet(c,str){
  const m=c.measureText(str);
  const left=m.actualBoundingBoxLeft,right=m.actualBoundingBoxRight;
  return {width:Math.max(m.width,(left+right)||0),dx:Number.isFinite(left+right)?(left-right)/2:0,
    up:m.actualBoundingBoxAscent||0,down:m.actualBoundingBoxDescent||0}
}
function opticalLayout(l,c,lines){
  const step=l.size*l.leading/100,metrics=lines.map(t=>alphabet(c,t));
  const ref=c.measureText('Hg');
  let top=Infinity,bottom=-Infinity;
  for(let i=0;i<lines.length;i++){
    const m=metrics[i],blank=!lines[i].trim()||(!m.up&&!m.down);
    const a=blank?(ref.actualBoundingBoxAscent||.77*l.size):m.up;
    const b=blank?(ref.actualBoundingBoxDescent||0):m.down;
    top=Math.min(top,i*step-a);bottom=Math.max(bottom,i*step+b,l.underline?i*step+l.size*.16:-Infinity)
  }
  return {lines,metrics,step,h:Math.max(1,bottom-top),asc:-top,desc:bottom-(lines.length-1)*step}
}
// Width of the narrowest horizontal chord crossed by the proposed line.
// The shape selector controls wrapping; the measured rim is always respected.
function chord(b,d,flow){
  const v=clamp(d,0,1),profile=b.profile;
  let room=1;
  if(profile){
    const r=Math.ceil(v*20);
    room=Math.min(...profile.slice(20-r,21+r))*.01
  }else if(b.shape!=='rect')room=Math.sqrt(Math.max(0,1-v*v));
  let shape=flow==='auto'?(b.shape==='rect'?'box':'oval'):flow;
  if(shape==='diamond')room=Math.min(room,1-.68*v);
  if(shape==='oval')room=Math.min(room,Math.sqrt(Math.max(.01,1-v*v)));
  return room
}
// Minimise uneven lines and very short last lines, subject to word and
// paragraph boundaries. A binary search can grow as well as shrink the type.
function lineWeight(shape,i,rows){
  if(rows<2)return 1;
  const u=i/(rows-1),v=Math.abs(2*u-1);
  if(shape==='pyramid')return .43+.57*u;
  if(shape==='reverse')return 1-.57*u;
  if(rows<3)return 1;
  if(shape==='diamond')return 1-.54*v;
  if(shape==='hourglass')return .48+.52*v;
  if(shape==='oval')return 1-.30*v*v;
  return 1
}
function fitText(l,b){
  if(!b||!(b.w>1&&b.h>1))return false;
  const fill=(l.coverage||76)/100,flow=l.flow||'auto';
  const stroke=l.stroke?l.strokeSize:0;
  const space=Math.max(4,b.w*fill-2*stroke);
  const height=Math.max(4,b.h*(fill-.055)-2*stroke);
  const words=[],stops=[];
  for(const line of l.text.split('\n')){
    words.push(...line.trim().split(/\s+/));stops.push(words.length)
  }
  const n=words.length,hard=new Set(stops),factor=Warp.factor(l);
  const maxPx=Math.min(b.limit||1500,Math.max(4,Math.round(Math.min(b.w*.3,b.h*(b.shape==='rect'?.32:.244))*fill/.8)));
  delete l.rows;
  l.w=Math.floor(space*100)/100;
  if(!l.text.trim()){l.size=Math.min(maxPx,l.preferredSize||l.size);return true}
  function solve(size,want){
    fontSet(pen,l,size);
    const step=size*l.leading/100,ref=alphabet(pen,'Hg');
    const cap=Math.max(size*.77,ref.up+ref.down);
    const maxRows=Math.min(n,24,1+Math.floor((height/factor-cap)/Math.max(1,step)));
    if(maxRows<stops.length||n>140)return null;
    const measure=new Map();
    const width=(i,j)=>{
      const key=i*(n+1)+j;
      if(!measure.has(key))measure.set(key,alphabet(pen,words.slice(i,j).join(' ')).width);
      return measure.get(key)
    };
    let total=0;
    for(let i=0;i<n;i++){const u=width(i,i+1);if(u>space)return null;total+=u}
    let best=null;
    const startRows=Math.max(1,stops.length,Math.ceil(total/space));
    if(want&&(want<startRows||want>maxRows))return null;
    for(let rows=want||startRows;rows<=(want||maxRows);rows++){
      const caps=[],targets=[];
      for(let i=0;i<rows;i++){
        const d=(Math.abs(i*2-rows+1)*step+cap)*factor/b.h;
        const frac=chord(b,d,flow);
        caps.push(Math.max(0,Math.min(space,b.w*frac-b.w*(1-fill)*.79-2*stroke)));
        const shape=flow==='auto'?(b.shape==='rect'?'box':'oval'):flow;
        const target=lineWeight(shape,i,rows);
        targets.push(target);
        if(flow!=='auto'&&flow!=='manual')caps[i]=Math.min(caps[i],space*(.25+.75*target))
      }
      const target=(total+(n-rows)*pen.measureText(' ').width)/targets.reduce((a,v)=>a+v,0);
      let states=new Map([[0,{cost:0,lines:[]}]]);
      for(let line=0;line<rows&&states.size;line++){
        const next=new Map(),end=n-(rows-line-1);
        for(const [start,state] of states){
          for(let j=start+1;j<=end;j++){
            const actual=width(start,j);
            if(actual>caps[line]+.01)break;
            const gap=(actual-target*targets[line])/space;
            const orphan=(flow!=='reverse'&&flow!=='diamond'&&j===n&&n>rows+1&&j===start+1&&actual<target*.55);
            // Prefer natural pauses and avoid stranding short connectors.
            const soft=j<n&&!hard.has(j);
            const phrase=soft&&/[.!?,…:;]["'”’)]*$/u.test(words[j-1])?-.021:0;
            const connector=soft&&/^(di|ke|dari|dan|yang|atau|untuk|dengan|pada|karena|the|of|to|and|a|an)$/i.test(words[j-1])?.041:0;
            const cost=state.cost+gap*gap+(orphan?.19:0)+phrase+connector;
            if(!next.has(j)||cost<next.get(j).cost)next.set(j,{cost,lines:state.lines.concat(words.slice(start,j).join(' '))});
            if(hard.has(j))break
          }
        }
        states=next
      }
      let out=states.get(n);if(!out)continue;
      out.cost+=rows*.04;
      if(!best||out.cost<best.cost)best=out;
      if(best&&rows>=best.lines.length+1)break
    }
    return best?.lines
  }
  let lo=4,hi=maxPx,win=0,lines;
  const requested=flow==='manual'?stops.length:(l.rowCount||0);
  for(const want of requested?[requested,0]:[0]){
    lo=4;hi=maxPx;
    while(lo<=hi){
      let mid=(lo+hi)>>1,got=solve(mid,want);
      if(got){win=mid;lines=got;lo=mid+1}else hi=mid-1
    }
    if(win)break
  }
  if(win){
    l.size=win;l.rows=lines;
    fontSet(pen,l,win);
    // Align non-centred paragraphs as a group around the bubble centre.
    if(l.align!=='center')l.w=Math.min(space,Math.max(...lines.map(s=>alphabet(pen,s).width))+1);
    return true
  }
  // Fallback for an unbroken word or a paragraph longer than the DP limit.
  // Keep every character, even if mid-word breaks become unavoidable.
  lo=4;hi=maxPx;l.w=space*(b.shape==='rect'?1:.87);l.size=4;
  while(lo<=hi){
    const mid=(lo+hi)>>1;l.size=mid;
    const result=layout(l);
    if(result.h*factor<=height&&result.metrics.every(m=>m.width<=l.w)){win=mid;lo=mid+1}else hi=mid-1
  }
  l.size=win||4;return !!win
}
function arrange(l,resize=true,saveBefore=false){
  const saved=l.bubble;
  let b=saved?.manual?saved:region(l.x,l.y);
  if(!b&&saved&&Math.abs(saved.x-l.x)<saved.w/2&&Math.abs(saved.y-l.y)<saved.h/2)b=saved;
  if(!b)return false;
  if(saveBefore)remember();
  l.x=b.x;l.y=b.y;l.bubble=locate(b);l.kind=l.kind||l.bubble.kind;
  if(resize){l.fixed=false;fitText(l,b)}
  return true
}
function arrangePage(){
  const list=page.layers.filter(l=>l.bubble&&l.visible);
  if(!list.length)return toast('Belum ada layer yang terkait dengan balon.');
  ask('Rapikan balon di halaman ini?','Posisi dan ukuran '+list.length+' layer balon akan dihitung ulang. Teks bebas dan gambar tetap utuh. Bisa diurungkan.',()=>{
    remember();let count=0;
    for(let l of list)if(arrange(l,true))count++;
    sync();saveSoon();toast(count+' dari '+list.length+' layer disesuaikan.')
  })
}
let warpPanelOpen=false;
function shapeIcon(kind){
  const paths=[-1,1].map(side=>{
    const points=[];
    for(let i=0;i<=24;i++){
      const [delta,mul]=Warp.column(kind,i/12-1,.85);
      points.push((i?'L':'M')+(3+i*1.75)+' '+(15+delta*15+side*6*mul).toFixed(2))
    }
    return points.join('')
  });
  return '<svg viewBox="0 0 48 30" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" aria-hidden="true"><path d="'+paths.join('')+'"/></svg>'
}
function flowIcon(kind){
  const lines=Array.from({length:5},(_,i)=>{
    const w=kind==='manual'?[32,18,38,24,30][i]:40*lineWeight(kind==='auto'?'oval':kind,i,5);
    return '<rect x="'+(24-w/2)+'" y="'+(3+5.5*i)+'" width="'+w+'" height="3.2" rx="1.4"/>'
  }).join('');
  return '<svg viewBox="0 0 48 30" fill="currentColor" aria-hidden="true">'+lines+'</svg>'
}
function flowGrid(obj,key){
  return '<div class="warpGrid">'+Object.entries(flowNames).map(([k,v])=>'<button class="'+(k===obj[key]?'on':'')+'" aria-pressed="'+(k===obj[key])+'" data-c="'+key+'" data-v="'+k+'">'+flowIcon(k)+v+'</button>').join('')+'</div>'
}
function reflow(l){
  if(l.bubble)return fitText(l,l.bubble);
  // Free layers use their current width and retain their font size when possible.
  const size=l.size,w=l.w;
  const box={w:w/.76,h:Math.max(6*size,Math.min(24,l.text.split(/\s+/).length)*size*l.leading/60),shape:'rect',limit:size};
  fitText(l,box);l.w=w
}
function shapePanel(l){
  return block('<details id="shaping" class="typeStyles" '+(warpPanelOpen?'open':'')+'><summary>'+ic('Type')+'<span>Warp · Pemenggalan</span><small>'+flowNames[l.flow]+'</small>'+ic('ChevronDown')+'</summary>'+
    '<div class="stack">'+flowGrid(l,'flow')+
    (l.flow==='manual'?'<p class="sub">Tekan Enter di kolom teks untuk menentukan setiap baris.</p>':
    '<label class="col"><span class="sub">Jumlah baris</span><select data-field="rowCount">'+Array.from({length:17},(_,i)=>'<option value="'+i+'" '+(l.rowCount===i?'selected':'')+'>'+(i?i+' baris':'Otomatis')+'</option>').join('')+'</select></label>')+
    '<div class="flowPreview" id="flowPreview"></div><p class="sub" id="flowStatus"></p>'+
    '<div class="pair"><button class="outlined" id="editRows">Edit baris</button><button class="outlined" id="joinRows">Gabung baris</button></div>'+
    (l.bubble?range('coverage',l,'Isi balon',55,94,'%'):'')+
    '<button id="applyFlow" class="outlined full">Susun ulang teks</button>'+
    '<details class="typeStyles"><summary><span>Efek lengkung huruf</span><small>'+warpNames[l.warp]+'</small>'+ic('ChevronDown')+'</summary>'+
    '<div class="warpGrid">'+Object.entries(warpNames).map(([k,v])=>'<button class="'+(k===l.warp?'on':'')+'" aria-pressed="'+(k===l.warp)+'" data-c="warp" data-v="'+k+'">'+shapeIcon(k)+v+'</button>').join('')+'</div>'+
    (l.warp==='none'?'':range('bend',l,'Lengkungan',-100,100,'%'))+'</details></div></details>')
}
function flowStatus(l){
  const el=$('flowStatus');if(!el)return;
  const lines=layout(l).lines;
  $('flowPreview').textContent=lines.join('\n');
  $('joinRows').disabled=!l.text.includes('\n');
  const n=lines.length,want=l.flow==='manual'?l.text.split('\n').length:l.rowCount;
  el.textContent=n+' baris • '+l.size+' px'+(want&&want!==n?' · Jumlah yang diminta tidak muat. Periksa kata dan baris manual.':'')
}
function bindShaping(l){
  const section=$('shaping');flowStatus(l);
  section.querySelector('details').open=!!l.warp&&l.warp!=='none';
  $('editRows').onclick=()=>{
    remember();l.text=layout(l).lines.join('\n');l.flow='manual';l.rowCount=0;l.fixed=false;
    reflow(l);sync();saveSoon();$('panel').scrollTop=0;$('content').focus()
  };
  $('joinRows').onclick=()=>{
    remember();l.text=l.text.replace(/\s*\n\s*/g,' ');l.flow='auto';l.rowCount=0;l.fixed=false;
    reflow(l);sync();saveSoon()
  };
  $('applyFlow').onclick=()=>{remember();l.fixed=false;reflow(l);sync();saveSoon()};
  section.ontoggle=()=>{if(section.isConnected)warpPanelOpen=section.open};
  section.oninput=()=>warpPanelOpen=true;
  section.onclick=e=>{if(e.target.closest('button'))warpPanelOpen=true};
  $('fitOne').onclick=()=>{
    if(!arrange(l,true,true))return toast('Geser teks ke dalam balon atau gunakan Multi → Area.');
    sync();saveSoon();toast('Ukuran dan posisi teks disesuaikan.')
  };
  if($('fitPage'))$('fitPage').onclick=arrangePage
}
