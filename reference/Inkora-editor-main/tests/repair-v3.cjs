// Grayscale masks with known ground truth. Never pass clean pixels in the mask.
const assert=require('node:assert/strict'),C=require('../cleaner.js');
const w=252,h=199,n=w*h;
function trial(method,fn){
 const d=new Uint8ClampedArray(n*4),alpha=new Uint8Array(n*4),clean=d.slice();
 for(let p=0;p<n;p++){
   let x=p%w,y=Math.floor(p/w),v=fn(x,y),hole=x>=71&&x<=181&&y>=64&&y<=134;
   clean.set([v,v,v,255],4*p);
   d.set(hole?[251,34,11,255]:[v,v,v,255],4*p);
   if(hole)alpha[4*p+3]=255
 }
 let ctx={canvas:{width:w,height:h},getImageData:()=>({data:d}),putImageData(){}};
 const count=C.repair(ctx,{getImageData:()=>({data:alpha})},{x:0,y:0,w,h},'all',24,0,method);
 let err=0;
 for(let i=0;i<n;i++)for(let c=0;c<4;c++){
   const delta=Math.abs(d[i*4+c]-clean[i*4+c]);
   if(c===3||!alpha[i*4+3])assert.equal(delta,0);else err+=delta
 }
 assert.equal(count,111*71);return err/(count*3)
}
for(const [key,signal] of Object.entries({
 slope:(x,y)=>20+x*.2+y*.8,
 line:(x,y)=>Math.abs(3*y-x-170)<7?18:238,
 screen:(x,y)=>(x%11-5)**2+(y%11-5)**2<6?60:212
})){
  const a=trial('auto',signal),b=trial(key==='slope'?'gradient':'line',signal);
  console.log(key,'MAE auto / manual',a.toFixed(3),b.toFixed(3));
  assert(a<1.5&&b<1.5)
}
