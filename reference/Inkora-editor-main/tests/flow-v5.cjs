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
const pen=createCanvas(800,600).getContext('2d');
const {fitText,layout,defaults}=makeType(pen,document,undefined);
const text='JANGAN SAMPAI MEREKA MENGETAHUI RENCANA KITA MALAM INI KARENA KITA HARUS PERGI SEKARANG JUGA';
let box={w:500,h:380,shape:'rect'},patterns=new Set();
for(const flow of ['auto','oval','diamond','box','pyramid','reverse','hourglass','manual']){
 let l={...defaults,flow,rowCount:5,text:flow==='manual'?'JANGAN\nSAMPAI MEREKA\nTAHU':text};
 assert(fitText(l,box));let lines=layout(l).lines;
 if(flow==='manual')assert.equal(lines.join('\n'),l.text);
 else{assert.equal(lines.length,5);assert.equal(lines.join(' '),text);patterns.add(lines.join('/'))}
 console.log(flow,l.size,lines.map(s=>s.length).join('-'))
}
assert(patterns.size>=5);
global.Cleaner=require('../cleaner.js');
const ui=fs.readFileSync('repair-ui.js','utf8');
const ink=new Function(ui+';return autoInk')();
const worker=new Function(fs.readFileSync('cleaner.js','utf8').split('const Cleaner=')[0]+ui+';return computeRepair')();
const demo=new Function('thumbnail',fs.readFileSync('multi.js','utf8')+';return demoMulti()')(c=>c).thumb;
const g=demo.getContext('2d');
const scan=B.scan(g,{x:500,y:690,w:1000,h:1380},32);
assert.equal(scan.length,6);
for(let b of scan){
 const mask=createCanvas(1000,1380).getContext('2d');
 const r=ink(b,mask);assert(r,b.kind);
 const x=r.minX-10,y=r.minY-10,w=r.maxX-x+10,h=r.maxY-y+10;
 const alpha=mask.getImageData(x,y,w,h).data,original=g.getImageData(x,y,w,h).data;
 const {pixels,n}=worker({pixels:original.slice(),alpha,w,h,width:1000,options:{method:'auto',repairMode:'all',spread:0}});
 let changed=0;
 for(let i=0;i<alpha.length;i+=4){
   if(!alpha[i+3]){for(let k=0;k<4;k++)assert.equal(pixels[i+k],original[i+k])}
   else if(pixels[i]!==original[i])changed++
 }
 assert(n>0&&changed>0);console.log(b.kind,n,changed)
}
