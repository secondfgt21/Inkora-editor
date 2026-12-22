// Optional regression, run from source with @napi-rs/canvas available.
const assert=require('node:assert/strict'),fs=require('node:fs');
const {createCanvas,GlobalFonts}=require('@napi-rs/canvas');
const D=process.cwd(),b=require('../bubbles.js');
GlobalFonts.registerFromPath(D+'/fonts/InkoraComic.ttf','Inkora Comic');
GlobalFonts.registerFromPath(D+'/fonts/DMSans_700Bold.ttf','DM Sans');
global.document={createElement:()=>createCanvas(10,10)};
global.Cleaner=require('../cleaner.js');global.thumbnail=c=>c;
const demo=new Function(fs.readFileSync('multi.js','utf8')+';return demoMulti()')().thumb;
for(const res of [1,.68,.44]){
 const c=createCanvas(demo.width*res,demo.height*res),g=c.getContext('2d');
 g.drawImage(demo,0,0,c.width,c.height);
 const scan=b.scan(g,{x:c.width/2,y:c.height/2,w:c.width,h:c.height},32);
 assert.deepEqual(scan.map(o=>o.kind).sort(),['joined','joined','narration','narration','system','thought']);
 const [first,other]=scan.filter(o=>o.kind==='joined');
 const sample=r=>g.getImageData(r.x-r.w*.29,r.y-r.h*.26,r.w*.58,r.h*.52).data;
 const a=sample(first),sibling=sample(other);
 first.apply();
 assert.notDeepEqual(sample(first),a);
 assert.deepEqual(sample(other),sibling);
 for(let region of scan){
   assert.equal(b.find(g,region.x,region.y).kind,region.kind);
   region.apply()
 }
 console.log('OK',res,'· six regions and independent cleanup')
}
