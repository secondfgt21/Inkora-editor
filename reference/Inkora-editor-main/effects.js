'use strict';
// Project an editable label into a convex quadrilateral. Coordinates relative
// to the unrotated type box let the shape survive font and scale changes.
const Warp=(()=>{
  const square=()=>[[-.5,-.5],[.5,-.5],[.5,.5],[-.5,.5]];
  function valid(q){
    return Array.isArray(q)&&q.length===4&&q.every(p=>Array.isArray(p)&&p.length===2&&p.every(n=>Number.isFinite(n)&&Math.abs(n)<=3))&&q.every(([x,y],i)=>{
      const [a,b]=q[(i+1)%4],[c,d]=q[(i+2)%4];return (a-x)*(d-y)-(b-y)*(c-x)>.04
    })
  }
  function map(q){
    let [[x0,y0],[x1,y1],[x2,y2],[x3,y3]]=q;
    let dx=x0-x1+x2-x3,dy=y0-y1+y2-y3,u=x1-x2,v=y1-y2,p=x3-x2,t=y3-y2;
    let g=(dx*t-dy*p)/(u*t-v*p),h=(u*dy-v*dx)/(u*t-v*p);
    return [x1-x0+g*x1,x3-x0+h*x3,x0,y1-y0+g*y1,y3-y0+h*y3,y0,g,h,1]
  }
  function inverse([a,b,c,d,e,f,g,h,k]){
    return [e*k-f*h,c*h-b*k,b*f-c*e,f*g-d*k,a*k-c*g,c*d-a*f,d*h-e*g,b*g-a*h,a*e-b*d]
  }
  // Local deformation in unit coordinates. Each column is an affine
  // vertical map, so its inverse remains defined at either slider limit.
  function factor(l){
    const a=Math.abs((l.bend??50)/100);
    return 1+a*({arc:.78,wave:.76,bulge:.7,flag:.72,rise:.85,fan:.68,pinch:.64}[l.warp]||0)
  }
  function column(kind,t,a){
    const x=Math.max(-1,Math.min(1,t)),q=x*x;
    switch(kind){
      case 'arc':return [a*.38*(2*q-1),1];
      case 'wave':return [a*.37*Math.sin(Math.PI*x),1];
      case 'bulge':return [0,1+a*.68*(1-q)];
      case 'flag':return [a*.35*Math.cos(Math.PI*(x+.24)),1+a*.15*Math.sin(Math.PI*(x+.24))];
      case 'rise':return [-a*.42*x,1];
      case 'fan':return [0,1+a*.66*x];
      case 'pinch':return [0,1-a*.62*(1-q)];
      default:return [0,1]
    }
  }
  const box=(l,h)=>{
    const pad=3+(l.stroke?l.strokeSize:0)+l.size*.12;
    return [l.w+pad*2,(h+pad*2)*factor(l)]
  };
  function corners(l,h){
    let [w,height]=box(l,h);return (l.quad||square()).map(([u,v])=>[u*w,v*height])
  }
  function inside(q,x,y){
    return q.every(([u,v],i)=>{
      let [a,b]=q[(i+1)%4];return (a-u)*(y-v)-(b-v)*(x-u)>=0
    })
  }
  const cache=new WeakMap();
  function build(l,h,render){
    const [W,total]=box(l,h),fctr=factor(l),H=total/fctr,q=corners(l,h),xs=q.map(p=>p[0]),ys=q.map(p=>p[1]);
    const left=Math.floor(Math.min(...xs)),top=Math.floor(Math.min(...ys));
    const width=Math.max(1,Math.ceil(Math.max(...xs))-left),height=Math.max(1,Math.ceil(Math.max(...ys))-top);
    const scale=Math.min(2.5,Math.sqrt(2400000/(W*H)),8000/W,8000/H);
    const src=document.createElement('canvas'),dst=document.createElement('canvas');
    const sw=src.width=Math.max(2,Math.ceil(W*scale)),sh=src.height=Math.max(2,Math.ceil(H*scale));
    const c=src.getContext('2d');c.translate(sw/2,sh/2);c.scale(sw/W,sh/H);
    render(c,{...l,warp:"none",quad:null,x:0,y:0,angle:0,shadow:false,opacity:100});
    const data=c.getImageData(0,0,sw,sh).data;
    const s=Math.min(1.5,Math.sqrt(2500000/(width*height)),8000/width,8000/height);
    const w=dst.width=Math.ceil(width*s),hh=dst.height=Math.ceil(height*s);
    const out=dst.getContext('2d'),im=out.createImageData(w,hh),pixels=im.data;
    const [a,b,f,d,e,k,g,m,j]=inverse(map(q));
    const warped=fctr!==1;
    const columns=Math.min(8192,Math.max(512,sw));
    const profiles=new Float32Array((columns+1)*2);
    if(warped){
      // Use the width occupied by the letters, not a wide empty text box.
      let xMin=sw,xMax=0;
      for(let p=3;p<data.length;p+=4)if(data[p]>8){
        const px=((p-3)/4)%sw;xMin=Math.min(xMin,px);xMax=Math.max(xMax,px)
      }
      for(let i=0;i<=columns;i++){
        const x=(2*i*sw/columns-xMin-xMax-1)/Math.max(1,xMax-xMin+1);
        const [shift,stretch]=column(l.warp,x,l.bend/100);
        profiles[2*i]=shift*h/H;profiles[2*i+1]=1/stretch
      }
    }
    let x0=w,x1=-1,y0=hh,y1=-1;
    // Backward mapping + premultiplied bilinear sampling avoids triangle seams.
    for(let y=0;y<hh;y++){
      const yy=top+(y+.5)*height/hh;
      for(let x=0;x<w;x++){
        const xx=left+(x+.5)*width/w,z=g*xx+m*yy+j;
        const unit=(a*xx+b*yy+f)/z,u=unit*sw-.5;
        let sy=(d*xx+e*yy+k)/z;
        if(warped&&unit>=0&&unit<1){
          const id=unit*columns,idx=Math.floor(id)*2,r=id-Math.floor(id);
          const shift=profiles[idx]*(1-r)+profiles[idx+2]*r;
          const ratio=profiles[idx+1]*(1-r)+profiles[idx+3]*r;
          sy=.5+((sy-.5)*fctr-shift)*ratio
        }
        const v=sy*sh-.5;
        if(!(u>=0&&v>=0&&u<sw-1&&v<sh-1))continue;
        const ix=u|0,iy=v|0,fx=u-ix,fy=v-iy,i=(iy*sw+ix)*4,t=i+4*sw;
        const A=(1-fx)*(1-fy)*data[i+3],B=fx*(1-fy)*data[i+7],C=(1-fx)*fy*data[t+3],D=fx*fy*data[t+7],alpha=A+B+C+D;
        if(alpha<.5)continue;
        if(alpha>8){x0=Math.min(x,x0);x1=Math.max(x,x1);y0=Math.min(y,y0);y1=Math.max(y,y1)}
        const o=4*(y*w+x);pixels[o+3]=alpha;
        for(let channel=0;channel<3;channel++){
          let r=i+channel,s=t+channel;
          pixels[o+channel]=(A*data[r]+B*data[r+4]+C*data[s]+D*data[s+4])/alpha
        }
      }
    }
    out.putImageData(im,0,0);
    if(warped&&!l.quad&&x1>=x0)return {dst,left:-(x0+x1+1)*width/(2*w),top:-(y0+y1+1)*height/(2*hh),width,height};
    return {dst,left,top,width,height}
  }
  function draw(c,l,h,render){
    const key=JSON.stringify({...l,x:0,y:0,angle:0});
    let saved=cache.get(l);
    if(saved?.key!==key){saved=build(l,h,render);saved.key=key;cache.set(l,saved)}
    c.drawImage(saved.dst,saved.left,saved.top,saved.width,saved.height)
  }
  return {valid,square,map,inverse,box,corners,inside,draw,factor,column}
})();
if(typeof module!=='undefined')module.exports=Warp;

function ramp(c,w,h,from,to,deg){
  let a=deg*Math.PI/180,cos=Math.cos(a),sin=Math.sin(a),size=(w*Math.abs(cos)+h*Math.abs(sin))*.5;
  let r=c.createLinearGradient(-size*cos,-size*sin,size*cos,size*sin);
  r.addColorStop(0,from);r.addColorStop(1,to);return r
}
function showQuad(l,h,z){
  const pts=Warp.corners(l,h).map(([x,y])=>[x*z,y*z]);
  const el=$('quad');el.hidden=false;
  Object.assign(el.style,{left:l.x*z+'px',top:l.y*z+'px',transform:'rotate('+l.angle+'deg)'});
  el.querySelector('polygon').setAttribute('points',pts.map(p=>p.join(',')).join(' '));
  $$('[data-corner]',el).forEach((b,i)=>{b.style.left=pts[i][0]+'px';b.style.top=pts[i][1]+'px'})
}
function dragCorner(l,g,p){
  const a=l.angle*Math.PI/180;
  let dx=(p.u-g.start.u)/view.z,dy=(p.v-g.start.v)/view.z;
  let [w,h]=Warp.box(l,layout(l).h),q=clone(g.original.quad);
  q[g.index][0]+=(dx*Math.cos(a)+dy*Math.sin(a))/w;
  q[g.index][1]+=(-dx*Math.sin(a)+dy*Math.cos(a))/h;
  if(Warp.valid(q))l.quad=q
}
function changeQuad(q){
  const l=active();if(!l)return;
  remember();l.quad=q;sync();saveSoon()
}
function perspectiveUI(l){
  if(!l.quad)return '';
  return '<p class="sub">Tarik tiap titik sudut di kanvas. Geser bagian tengah untuk memindahkan teks.</p>'+
    '<div class="group presets"><button data-warp="left">Kiri</button><button data-warp="top">Atas</button><button data-warp="right">Kanan</button><button data-warp="reset">Reset</button></div>'
}
function bindPerspective(l){
  $('perspective').onclick=()=>changeQuad(l.quad?null:Warp.square());
  const shapes={
    left:[[-.5,-.27],[.5,-.65],[.5,.65],[-.5,.27]],
    right:[[-.5,-.65],[.5,-.27],[.5,.27],[-.5,.65]],
    top:[[-.32,-.58],[.32,-.58],[.6,.58],[-.6,.58]],reset:Warp.square()
  };
  $$('[data-warp]').forEach(b=>b.onclick=()=>changeQuad(shapes[b.dataset.warp]))
}
