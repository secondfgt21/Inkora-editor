// Optional regression test. Input stays local. Supply a 674 x 1536 JPEG
// with the original test layout. The package contains no user imagery.
// Install jpeg-js in the test environment only, then run
// node tests/benchmark.cjs path/to/source.jpg
const jpeg=require('jpeg-js'),fs=require('node:fs'),C=require('../cleaner.js');
const src=jpeg.decode(fs.readFileSync(process.argv[2]));
if(src.width!==674||src.height!==1536)throw Error('Expected a 674 x 1536 JPEG.');
const crops=[[420,597,212,275,100,140],[140,755,206,133,100,77],[381,709,270,182,103,100],
  [92,595,155,303,55,221],[444,590,203,280,143,135],[194,719,251,173,134,119]];
const masks={
  disk:(x,y)=>x*x+y*y<=24*24,
  box:(x,y)=>Math.abs(x)<=28.8&&Math.abs(y)<=19.2,
  strokes:(x,y)=>Math.abs(x)<24&&Math.abs(y)<24&&(Math.abs(x-y)<5||Math.abs(y+13)<4||Math.abs(x-13)<4)
};
function evaluate([left,top,w,h,cx,cy],test,method){
  const img=new Uint8ClampedArray(w*h*4),mask=new Uint8ClampedArray(w*h*4);
  for(let j=0;j<h;j++)img.set(src.data.subarray(((j+top)*src.width+left)*4,((j+top)*src.width+left+w)*4),j*w*4);
  const data=img.slice();
  for(let p=0;p<w*h;p++)if(test(p%w-cx,Math.floor(p/w)-cy)){mask[p*4+3]=255;data.fill(255,p*4,p*4+3)}
  let ctx={canvas:{width:w},getImageData:()=>({data}),putImageData(){}};
  const n=C.repair(ctx,{getImageData:()=>({data:mask})},{x:0,y:0,w,h},'all',42,0,method);
  let err=0,sq=0;
  for(let i=0;i<data.length;i++)if(i%4!==3&&mask[i-i%4+3]){
    err+=Math.abs(data[i]-img[i]);sq+=(data[i]-img[i])**2
  }
  return [err/(n*3),10*Math.log10(255**2*n*3/sq)]
}
for(const method of ['gradient','auto','texture']){
  const scores=crops.flatMap(crop=>Object.values(masks).map(m=>evaluate(crop,m,method)));
  const mean=k=>scores.reduce((n,v)=>n+v[k],0)/scores.length;
  console.log(method,'·',scores.length,'trials · mean MAE',mean(0).toFixed(2),'· mean PSNR',mean(1).toFixed(2),'dB')
}
