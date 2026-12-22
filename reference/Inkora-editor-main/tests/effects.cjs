const assert=require('node:assert/strict');
const Warp=require('../effects.js');
const corners=[[0,0],[1,0],[1,1],[0,1]];
const project=([a,b,c,d,e,f,g,h,i],[x,y])=>[(a*x+b*y+c)/(g*x+h*y+i),(d*x+e*y+f)/(g*x+h*y+i)];
const near=([a,b],[c,d])=>assert(Math.hypot(a-c,b-d)<1e-7);
for(const q of [Warp.square(),[[-.5,-.27],[.5,-.65],[.5,.65],[-.5,.27]],[[-.3,-.5],[.6,-.4],[.5,.7],[-.65,.6]]]){
  assert(Warp.valid(q));let forward=Warp.map(q),back=Warp.inverse(forward);
  for(let i=0;i<4;i++)near(project(forward,corners[i]),q[i]);
  for(let y=0;y<=10;y++)for(let x=0;x<=10;x++){
    let p=[x/10,y/10];near(project(back,project(forward,p)),p)
  }
  assert(Warp.inside(q,0,0));assert(!Warp.inside(q,3,4))
}
assert(!Warp.valid([[0,0],[1,1],[1,0],[0,1]]));
assert(!Warp.valid([[0,0],[1,0],[1,1],[0,0]]));
console.log('OK · 363 inverse projection checks, corners, selection and convexity');
