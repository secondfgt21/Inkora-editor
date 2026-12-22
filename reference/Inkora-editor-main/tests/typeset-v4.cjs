const fs=require("node:fs"),assert=require("node:assert/strict"),{createCanvas,GlobalFonts}=require("@napi-rs/canvas");
const D=process.cwd();global.document={createElement:()=>createCanvas(3,3)};
for(const [file,fam] of [['InkoraComic','Inkora Comic'],['DMSans_400Regular','DM Sans'],['Lora_400Regular','Lora']])GlobalFonts.registerFromPath(D+'/fonts/'+file+'.ttf',fam);
const types=fs.readFileSync('typeset.js','utf8'),art=fs.readFileSync('effects.js','utf8'),ed=fs.readFileSync('editor.js','utf8');
const cut=(t,u)=>ed.slice(ed.indexOf(t),ed.indexOf(u,ed.indexOf(t)+2));
const makeType=new Function('pen','document','module',`const clamp=(v,a,b)=>Math.min(b,Math.max(a,v));
${art}
${types}
${cut('const extraStyles','const fresh=')}
${cut('function fontString','function redraw')}
return {fitText,paintLayer,layout,warpNames,Warp,defaults};`);
const B=require(D+'/bubbles.js');
const ctx=createCanvas(650,500).getContext('2d');
ctx.fillStyle='#121321';ctx.fillRect(0,0,650,500);
ctx.fillStyle='#fff';ctx.beginPath();
ctx.moveTo(67,100);ctx.quadraticCurveTo(208,135,414,45);
ctx.bezierCurveTo(393,127,484,72,559,58);ctx.quadraticCurveTo(494,200,543,321);
ctx.quadraticCurveTo(501,298,501,333);ctx.lineTo(363,345);ctx.lineTo(289,478);
ctx.lineTo(338,350);ctx.quadraticCurveTo(220,338,124,362);
ctx.quadraticCurveTo(173,238,67,100);ctx.closePath();ctx.fill();
const found=B.find(ctx,265,210,32);
assert(found);
assert.equal(found.kind,'dialog');
assert(Math.abs(found.x-329)<12&&Math.abs(found.y-216)<12,JSON.stringify([found.x,found.y]));
assert.equal(found.profile.length,41);
assert(found.outline.length>=8);
assert(found.contains(455,210));
const p=createCanvas(660,430).getContext('2d');
const {fitText,paintLayer,layout,warpNames,Warp,defaults}=makeType(p,document,undefined);
const area={x:330,y:215,w:297,h:239,shape:'oval'};
const dialog='KITA HARUS PERGI DARI SINI SEKARANG JUGA!';
const l={...defaults,x:area.x,y:area.y,size:9,text:dialog};
function pixels(){
  p.clearRect(0,0,660,430);paintLayer(p,l);
  const d=p.getImageData(0,0,660,430).data;
  let x0=660,x1=-1,y0=430,y1=-1;
  for(let i=0;i<d.length;i+=4)if(d[i+3]>25){
    const x=(i/4)%660,y=Math.floor(i/(660*4));
    x0=Math.min(x0,x);x1=Math.max(x1,x);y0=Math.min(y0,y);y1=Math.max(y1,y)
  }
  assert(x1>x0&&y1>y0,'No visible text');
  return [(x0+x1+1)/2,(y0+y1+1)/2,x1-x0+1,y1-y0+1]
}
assert(fitText(l,area));const first=l.size;
assert(first>16);assert(layout(l).lines.length>=3);
assert.equal(layout(l).lines.join(' '),dialog);
const sizes=[];
for(const warp of Object.keys(warpNames)){
 for(const bend of [-80,80]){
  Object.assign(l,{bend,warp,gradient:true,stroke:true,strokeSize:1,strokeGradient:true,quad:null});
  assert(fitText(l,area));assert.equal(layout(l).lines.join(' '),dialog);
  const [x,y,w,h]=pixels();
  assert(Math.abs(x-area.x)<=2&&Math.abs(y-area.y)<=2,JSON.stringify({warp,x,y}));
  assert(w<=area.w&&h<=area.h);
  l.quad=[[-.5,-.27],[.5,-.65],[.5,.65],[-.5,.27]];pixels();
  sizes.push(l.size)
 }
}
Object.assign(l,{warp:'none',stroke:false,quad:null,text:'SATU\nDUA'});
assert(fitText(l,area));assert.deepEqual(layout(l).lines,['SATU','DUA']);
l.text='TEKS'.repeat(24);
assert(fitText(l,area));assert.equal(layout(l).lines.join(''),l.text);
l.text=dialog;l.size=120;
assert(fitText(l,area));assert.equal(l.size,first);
console.log('OK • One irregular balloon, optical centre, grow/shrink, line breaks, long words and '+sizes.length+' signed warp cases with and without perspective.');
