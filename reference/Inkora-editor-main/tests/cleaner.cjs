const C=require(process.cwd()+'/cleaner.js'),assert=require('assert').strict
const W=280,H=210,n=W*H
function pixels(fn){
 let d=new Uint8ClampedArray(n*4)
 for(let j=0;j<H;j++)for(let i=0;i<W;i++){
   let v=fn(i,j);d.set(Array.isArray(v)?v:[v,v,v,255],4*(j*W+i))
 }
 return {canvas:{width:W,height:H},getImageData(){return{data:d.slice()}},putImageData(image){d.set(image.data)},pixel(x,y){return d[4*(y*W+x)]}}
}
function dist(x,y){return Math.hypot((x-140)/98,(y-105)/75)}
for(let [paper,ink] of [[255,0],[217,30],[18,255]]){
  let p=pixels((x,y)=>dist(x,y)>1.05?100:dist(x,y)>1?ink:Math.abs(Math.hypot(x-140,y-105)-6)<2?ink:paper)
  const found=C.bubble(p,140,105); assert(found);assert(Math.abs(found.x-140)<1);assert(Math.abs(found.y-105)<1)
  assert.equal(p.pixel(146,105),ink);found.apply();assert.equal(p.pixel(146,105),paper)
  assert.equal(p.pixel(240,105),ink);assert.equal(p.pixel(255,105),100)
  console.log('OK bubble centre + enclosed O',paper,ink,found.pixels)
}
assert.equal(C.bubble(pixels(()=>255),40,80),null)
assert.equal(C.bubble(pixels((x,y)=>dist(x,y)>1&&dist(x,y)<1.05&&x>58?0:255),140,105),null)
console.log('OK open area rejected')
for(const mode of ['all','dark','light']){
 const ink=mode==='light'?255:0
 const p=pixels((x,y)=>x>=130&&x<136&&y>=90&&y<=115?ink:80+Math.floor(x/3)+Math.floor(y/4))
 const m=pixels((x,y)=>[128,0,0,(mode==='all'?x>=130&&x<136&&y>=90&&y<=115:x>100&&x<170&&y>70&&y<130)?255:0])
 let count=C.repair(p,m,{x:0,y:0,w:W,h:H},mode,25,1)
 assert(count>0);assert(Math.abs(p.pixel(134,103)-149)<6)
 assert.equal(p.pixel(90,110),137)
 console.log('OK',mode,count,p.pixel(134,103))
}
for(const mode of ['outline','outlineBlack']){
 const bg=120,line=mode==='outline'?255:0;
 const p=pixels((x,y)=>{
   let r=Math.max(Math.abs(x-140),Math.abs(y-105));
   return r<10?255-line:r<15?line:bg
 });
 let m=pixels((x,y)=>[0,0,0,Math.abs(x-140)<25&&Math.abs(y-105)<25?255:0]);
 let size=C.repair(p,m,{x:0,y:0,w:W,h:H},mode,30,2,'auto',4);
 assert(size>=29*29);assert.equal(p.pixel(140,105),bg);assert.equal(p.pixel(152,105),bg);
 console.log('OK',mode,'filled interior',size)
}
function dotScreen(x,y){
 const dx=((x+Math.round(3*Math.sin(y/18)))%12)-6,dy=(y%12)-6;
 return Math.floor(158+x/10+y/8-(dx*dx+dy*dy<5?106:0))
}
function benchmark(method){
 const p=pixels(dotScreen),m=pixels((x,y)=>[0,0,0,Math.hypot(x-140,y-105)<24?255:0]);
 const points=[];
 for(let y=0;y<H;y++)for(let x=0;x<W;x++){
    if(Math.hypot(x-140,y-105)<24)points.push([x,y])
 }
 const im=p.getImageData().data;
 for(const [x,y] of points)im.fill(255,(y*W+x)*4,(y*W+x)*4+3);
 p.putImageData({data:im});
 C.repair(p,m,{x:0,y:0,w:W,h:H},'all',42,0,method);
 let abs=0;
 for(const [x,y] of points)abs+=Math.abs(p.pixel(x,y)-dotScreen(x,y));
 for(let y=0;y<H;y++)for(let x=0;x<W;x++)if(Math.hypot(x-140,y-105)>=24)assert.equal(p.pixel(x,y),dotScreen(x,y));
 return abs/points.length
}
const baselineError=benchmark('smooth'),repairedError=benchmark('auto');
assert(repairedError<baselineError);
console.log('OK curved dots · MAE',baselineError.toFixed(2),'to',repairedError.toFixed(2),'· pixels outside selection unchanged')
