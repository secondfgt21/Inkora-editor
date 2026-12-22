'use strict';
// Extract a low-resolution silhouette, trace its outer contour and split the
// two sides of a neck. Work in source pixels only for the final ink mask.
const Balloons=(()=>{
  let cache;
  const clamp=(x,a,b)=>Math.max(a,Math.min(b,x));
  // Midpoints of several chords are less sensitive to long tails and flares
  // than either the bounding box or the centroid of all the white pixels.
  function refine(box,contains,step,rect){
    function center(axis){
      const a=axis?'y':'x',b=axis?'x':'y',extent=axis?box.h:box.w,across=axis?box.w:box.h;
      const mids=[];
      for(let j=-12;j<=12;j++){
        const t=box[b]+across*j/40;
        const ok=u=>axis?contains(t,u):contains(u,t);
        if(!ok(box[a]))continue;
        let l=box[a],r=l;
        while(l>box[a]-extent*.65&&ok(l-step))l-=step;
        while(r<box[a]+extent*.65&&ok(r+step))r+=step;
        if(r-l>extent*.48)mids.push((l+r)/2)
      }
      if(mids.length>=7){
        mids.sort((a,b)=>a-b);
        box[a]+=clamp(mids[mids.length>>1]-box[a],-extent*.09,extent*.09)
      }
    }
    if(!rect){center(false);center(true);center(false)}
    // Store the symmetric room available to each line as a compact width
    // profile. This is resolution independent and stays valid after cleaning.
    const profile=[];
    for(let j=-20;j<=20;j++){
      const y=box.y+box.h*j/40;
      let d=0;
      while(d<box.w*.5&&contains(box.x-d,y)&&contains(box.x+d,y))d+=step;
      profile.push(Math.min(100,Math.max(0,Math.round((2*d-step)*100/box.w))))
    }
    if(profile[20]>=40)box.profile=profile
  }
  // Intersect a contour with one half-plane for joined balloons. Keep the
  // actual edge, including tails, independent of the text fitting rectangle.
  function boundary(points,group,ox,oy,step){
    let path=points;
    if(group.tips){
      path=[];
      for(let i=0;i<points.length;i++){
        let p=points[i],q=points[(i+1)%points.length],ok=group.test(...p);
        if(ok)path.push(p);
        if(ok!==group.test(...q))path.push([(p[0]+q[0])/2,(p[1]+q[1])/2])
      }
    }
    const skip=Math.max(1,Math.ceil(path.length/460));
    return path.filter((_,i)=>i%skip===0).map(([x,y])=>[ox+x*step,oy+y*step])
  }
  function analyse(ctx,px,py,tol=32){
    const W=ctx.canvas.width,H=ctx.canvas.height;
    const step=Math.max(1,Math.ceil(W/820)),w=Math.floor(W/step),h=Math.min(Math.floor(H/step),1800);
    const oy=clamp(Math.round(py-h*step/2),0,H-h*step),n=w*h;
    const L=new Uint8Array(n),blue=new Uint8Array(n),paper=new Uint8Array(n),shade=new Uint8Array(n);
    // Read in strips to keep peak memory independent of long page height.
    for(let v=0;v<h;v+=48){
      const m=Math.min(48,h-v),d=ctx.getImageData(0,oy+v*step,w*step,m*step).data;
      for(let j=0;j<m;j++)for(let i=0;i<w;i++){
        let min=255,r=0,g=0,b=0;
        for(let y=0;y<step;y++)for(let x=0;x<step;x++){
          const k=4*((j*step+y)*w*step+i*step+x);
          const a=d[k+3]<145?0:(d[k]+d[k+1]*2+d[k+2])*.25;
          min=Math.min(min,a);r+=d[k];g+=d[k+1];b+=d[k+2]
        }
        const p=(v+j)*w+i,s=step*step;
        L[p]=min;paper[p]=Math.min(r,g,b)>231*s?1:0;shade[p]=(r+g*2+b)/(4*s);
        blue[p]=b-r>31*s&&g-r>12*s&&b>105*s&&g>47*s?1:0
      }
    }
    const all=[],q=new Int32Array(n);
    function components(sys,seal){
      let cutoff=clamp(210-tol,120,206);
      const tag=new Uint8Array(n);
      for(let i=0;i<n;i++)tag[i]=sys?blue[i]:+(L[i]>=cutoff&&(!seal||L[i-1]>=cutoff&&L[i+1]>=cutoff&&L[i-w]>=cutoff&&L[i+w]>=cutoff));
      let tail=0;
      function visit(p){if(tag[p]){tag[p]=0;q[tail++]=p}}
      for(let i=0;i<n;i++){
        if(!tag[i])continue;
        let x0=w,y0=h,x1=0,y1=0;tail=0;visit(i);
        for(let k=0;k<tail;k++){
          const p=q[k],x=p%w,y=p/w|0;
          x0=Math.min(x,x0);x1=Math.max(x,x1);y0=Math.min(y,y0);y1=Math.max(y,y1);
          if(x)visit(p-1);if(x<w-1)visit(p+1);if(y)visit(p-w);if(y<h-1)visit(p+w)
        }
        const a=x1-x0+1,b=y1-y0+1;
        if(x0<1||y0<1||x1>=w-1||y1>=h-1||a<14||b<12||tail<155||tail<a*b*.24||a/b>8||b/a>6)continue;
        if(sys&&(tail<.32*a*b||a<b*.65||a<38))continue;
        const stride=a+2,mask=new Uint8Array(stride*(b+2));
        for(let k=0;k<tail;k++){const p=q[k];mask[((p/w|0)-y0+1)*stride+p%w-x0+1]=1}
        // Clockwise boundary walk. Counters, letters and artwork inside the
        // outline are deliberately ignored, even on a translucent bubble.
        const contour=[],X=[1,0,-1,0],Y=[0,1,0,-1],right=[0,-1,-stride-1,-stride];
        let u=i%w-x0,v=0,dir=0;
        do{
          contour.push([u,v]);
          u+=X[dir];v+=Y[dir];
          const p=(v+1)*stride+u+1;
          if(!mask[p+right[dir]])dir=(dir+1)%4;
          else if(mask[p+right[(dir+3)%4]])dir=(dir+3)%4;
        }while((u!==i%w-x0||v||dir)&&contour.length<tail*4)
        if(contour.length>12*(a+b))continue;
        // A rectangular panel surrounding one large island of artwork is
        // not a speech bubble. Individual letters are much smaller islands.
        const queue=new Int32Array(mask.length);
        function flood(seed,label){
          let t=0;
          function add(p){if(mask[p]===0){queue[t++]=p;mask[p]=label}}
          add(seed);
          for(let j=0;j<t;j++){
            let p=queue[j];if(p%stride)add(p-1);if(p%stride<stride-1)add(p+1);add(p-stride);add(p+stride)
          }
          return t
        }
        flood(0,2);
        if(!sys){
          let largest=0;
          for(let j=0;j<mask.length;j++)if(!mask[j])largest=Math.max(largest,flood(j,3));
          if(largest>a*b*.21)continue
        }
        const groups=partition(contour,a,b,sys,mask,stride);
        // A straight cut through the two concave points can clip an
        // italic glyph. Look for a whitespace gutter between text columns.
        if(groups.length===2&&!groups[0].rect){
          const [A,B]=groups[0].tips;
          if(Math.abs(A[0]-B[0])<a*.18&&Math.abs(A[1]-B[1])>b*.4){
            const u=Math.min(A[1],B[1])+2,v=Math.max(A[1],B[1])-2,mid=(A[0]+B[0])/2;
            let cut=-1,score=Infinity;
            const band=Math.max(2,Math.floor(a*.012)),radius=Math.floor(a*.10);
            const coverage=new Int32Array(a);
            for(let i=Math.max(0,Math.floor(mid-radius-band));i<=Math.min(a-1,mid+radius+band);i++)
              for(let j=u;j<=v;j++)coverage[i]+=shade[(j+y0)*w+i+x0]<190?1:0;
            for(let i=Math.max(band,Math.floor(mid-radius));i<=Math.min(a-band-1,mid+radius);i++){
              let value=Math.abs(i-mid)/a;
              for(let j=-band;j<=band;j++)value+=coverage[i+j];
              if(value<score){cut=i;score=value}
            }
            if(cut>0&&score<.01*(v-u)){
              groups[0].test=x=>x<cut;
              groups[1].test=x=>x>=cut
            }
          }
        }
        for(const g of groups){
          let lo=b,hi=0,left=a,rgt=0,count=0,bright=0,ink=0,spokes=0,samples=0,black=0,pulses=0,seen=0;
          const rows=new Int32Array(b),cols=new Int32Array(a);
          for(let y=0;y<b;y++){
            let l=a,r=-1;
            for(let x=0;x<a;x++){
              if(mask[(y+1)*stride+x+1]!==1||!g.test(x+.5,y+.5))continue;
              l=Math.min(l,x);r=x;
            }
            if(l>r)continue;
            for(let x=l;x<=r;x++)if(g.test(x+.5,y+.5)){
              const p=(y+y0)*w+x+x0;
              count++;cols[x]++;rows[y]++;bright+=paper[p];ink+=shade[p]<115;
              left=Math.min(x,left);rgt=Math.max(x,rgt);lo=Math.min(y,lo);hi=Math.max(hi,y)
            }
            if(y>b*.2&&y<b*.72){
              for(const [j,sign] of [[l,-1],[r,1]]){
                let hits=0;
                for(let k=1;k<=Math.max(5,Math.ceil(a*.07));k++){
                  const x=x0+j+sign*k;if(x<0||x>=w)break;
                  if(L[(y0+y)*w+x]<160)hits++;
                  black+=shade[(y0+y)*w+x]<55;
                  if(k>3){
                    const idx=(y0+y)*w+x;
                    seen++;pulses+=Math.abs(shade[idx]-shade[idx+w])>34
                  }
                }
                samples++;spokes+=hits>=Math.max(4,a*.035)
              }
            }
          }
          if(count<160||(!sys&&bright<count*.31)||count<(hi-lo+1)*(rgt-left+1)*.42)continue;
          if(sys&&count<a*b*.69)continue;
          // Keep a coloured system panel selectable after cleaning. Only
          // erase it if there is still a high-contrast outlined inscription.
          const inscribed=sys&&bright>=count*.008&&ink>=count*.01;
          if(sys&&!inscribed){
            let upper=0,lower=0;
            for(let j=2;j<=8;j++){
              const px=x0+Math.floor(a*j/10);
              upper+=shade[(y0+Math.floor(b*.22))*w+px];
              lower+=shade[(y0+Math.floor(b*.80))*w+px]
            }
            if(count<a*b*.78||Math.abs(upper-lower)<7*38)continue
          }
          const trim=(arr,ratio)=>{
            let max=0;for(let x of arr)max=Math.max(x,max);
            return [arr.findIndex(x=>x>=ratio*max),arr.length-1-Array.from(arr).reverse().findIndex(x=>x>=ratio*max)]
          };
          let [xL,xR]=trim(cols,.28),[yT,yB]=trim(rows,.28);
          const rect=g.rect||count>(hi-lo+1)*(rgt-left+1)*.94;
          const radiating=!sys&&groups.length===1&&!rect&&pulses>seen*.145&&spokes>samples*.56&&black<samples*a*.045;
          if(sys){[xL,xR]=trim(cols,.6);[yT,yB]=trim(rows,.6)}
          if(g.rect)[xL,yT,xR,yB]=g.rect;
          let kind=sys?'system':rect?'narration':groups.length>1?'joined':radiating?'thought':'dialog';
          const ox=x0*step,ot=oy+y0*step;
          const box={kind,shape:sys||rect?'rect':'oval',x:ox+(xL+xR+1)*step/2,y:ot+(yT+yB+1)*step/2,w:(xR-xL+1)*step,h:(yB-yT+1)*step,color:sys?[36,157,198]:[255,255,255]};
          const contains=(x,y)=>{
            const i=Math.floor((x-ox)/step),j=Math.floor((y-ot)/step);
            return i>=0&&j>=0&&i<a&&j<b&&mask[(j+1)*stride+i+1]!==2&&g.test(i+.5,j+.5)
          };
          if(all.some(v=>v.contains(box.x,box.y)&&v.w*v.h>box.w*box.h*1.8))continue;
          if(!sys)refine(box,contains,step,rect);
          const outline=sys?null:boundary(contour,g,ox,ot,step);
          const item={...box,outline,auto:true,contains,inkMask:emit=>{if(!sys||inscribed)clean(ctx,box,contains,step,box,emit)},apply:()=>sys&&!inscribed?0:clean(ctx,box,contains,step)};
          all.push(item)
        }
      }
    }
    components(true,false);components(false,false);
    all.sort((a,b)=>b.w*b.h-a.w*a.h);
    const has=(x,y)=>all.find(v=>v.contains(x,y));
    cache={ctx,oy,height:h*step,W,H,tol,has,all,seal:()=>components(false,true),sealed:false};
    return cache
  }
  function partition(pts,w,h,sys,mask,stride){
    const single=[{test:()=>true}];
    if(sys)return single;
    const cross=(a,b,c)=>(b[0]-a[0])*(c[1]-a[1])-(b[1]-a[1])*(c[0]-a[0]);
    const p=pts.map((t,i)=>[...t,i]).sort((a,b)=>a[0]-b[0]||a[1]-b[1]);
    function half(list){
      let a=[];for(let t of list){while(a.length>=2&&cross(a[a.length-2],a[a.length-1],t)<=0)a.pop();a.push(t)}
      a.pop();return a
    }
    const hull=half(p).concat(half(p.reverse())),defects=[];
    for(let i=0;i<hull.length;i++){
      let A=hull[i],B=hull[(i+1)%hull.length],dist=Math.hypot(B[0]-A[0],B[1]-A[1]);
      if(dist<Math.min(w,h)*.12)continue;
      let depth=0,tip;
      for(let j=A[2];j!==(B[2]);j=(j+1)%pts.length){
        let d=cross(A,B,pts[j])/dist;
        if(d>depth){depth=d;tip=pts[j]}
      }
      if(depth>Math.min(w,h)*.035)defects.push({depth,tip,A,B})
    }
    defects.sort((a,b)=>b.depth-a.depth);defects.length=Math.min(8,defects.length);
    if(defects[0]?.depth>Math.min(w,h)*.62)return [];
    for(const d of defects)for(const e of defects){
      if(d===e)continue;
      const [a,b]=[d.tip,e.tip].sort((s,t)=>s[0]-t[0]);
      const D=Math.hypot(a[0]-b[0],a[1]-b[1]);
      if(D<Math.min(w,h)*.065||D>Math.min(w,h)*.93)continue;
      const [l,r]=[d,e].map(f=>[f.B[0]-f.A[0],f.B[1]-f.A[1]]);
      if(l[0]*r[0]+l[1]*r[1]>-.38*Math.hypot(...l)*Math.hypot(...r))continue;
      let n=0;
      for(let i=0;i<pts.length;i+=3)n+=cross(a,b,pts[i])<0;
      if(n*3<pts.length*.19||n*3>pts.length*.81)continue;
      const sq=[d,e].every(f=>Math.abs(f.tip[0]-f.A[0])<w*.025&&Math.abs(f.tip[1]-f.B[1])<h*.025||Math.abs(f.tip[0]-f.B[0])<w*.025&&Math.abs(f.tip[1]-f.A[1])<h*.025);
      let open=0;
      for(let k=1;k<20;k++){
        const x=Math.floor(a[0]+(b[0]-a[0])*k/20),y=Math.floor(a[1]+(b[1]-a[1])*k/20);
        if(mask[(y+1)*stride+x+1]!==2)open++
      }
      if(open<17)continue;
      // Are there two chambers? Measure complete cross sections on each
      // side of the neck, normal to the direction between its two tips.
      const nx=(a[1]-b[1])/D,ny=(b[0]-a[0])/D,units=Math.min(w,h);
      const zero=Math.ceil(Math.hypot(w,h))+1;
      const bins=new Uint32Array(2*zero+1);
      for(let y=0;y<h;y++)for(let x=0;x<w;x++){
        if(mask[(y+1)*stride+x+1]===2)continue;
        const j=zero+Math.round((x+.5-a[0])*nx+(y+.5-a[1])*ny);
        bins[j]++;
      }
      const peaks=[0,0],per=Math.max(2,Math.floor(units*.025));
      for(let s=-1;s<=1;s+=2){
        for(let offset=per*2;offset<zero-per;offset+=per){
          let span=0;
          for(let k=-per;k<=per;k++)span+=bins[zero+s*offset+k];
          peaks[(s+1)/2]=Math.max(peaks[(s+1)/2],span/(2*per+1))
        }
      }
      // The two chambers must broaden noticeably beyond the proposed cut.
      if(Math.min(...peaks)<D*1.14)return single;
      let boxes=[];
      if(sq){
        let t=Math.min(a[1],b[1]),u=Math.max(a[1],b[1]);
        boxes=a[1]>b[1]?[[0,0,b[0]-1,u-1],[a[0],t,w-1,h-1]]:[[0,t,b[0]-1,h-1],[a[0],0,w-1,u-1]];
      }
      return [-1,1].map(sign=>({tips:[a,b],test:(x,y)=>sign<0?cross(a,b,[x,y])<0:cross(a,b,[x,y])>=0,rect:boxes.find(([l,t,r,u])=>sign*cross(a,b,[(l+r)/2,(t+u)/2])>0)}))
    }
    return single
  }
  function find(ctx,x,y,tol=32){
    if(!cache||ctx!==cache.ctx||tol!==cache.tol||cache.W!==ctx.canvas.width||cache.H!==ctx.canvas.height||y<cache.oy+cache.height*.2&&cache.oy>0||y>cache.oy+cache.height*.8&&cache.oy+cache.height<cache.H-5)analyse(ctx,x,y,tol);
    let b=cache.has(x,y);
    if(!b&&!cache.sealed){cache.sealed=true;cache.seal();b=cache.has(x,y)}
    return b
  }
  function clean(ctx,box,contains,step,whole=box,emit=null){
    const W=ctx.canvas.width,H=ctx.canvas.height,w0=box.w,h0=box.h;
    const x=Math.max(0,Math.floor(box.x-w0*.56)),y=Math.max(0,Math.floor(box.y-h0*.56));
    const w=Math.min(W-x,Math.ceil(w0*1.12)),h=Math.min(H-y,Math.ceil(h0*1.12));
    if(w*h>3000000){
      // Divide exceptionally large pages into overlapping working tiles.
      const horizontal=w>=h,len=horizontal?w0:h0;
      for(const side of [-1,1]){
        const part={...box};
        if(horizontal){part.x+=len*.25*side;part.w=len*.5}
        else{part.y+=len*.25*side;part.h=len*.5}
        clean(ctx,part,contains,step,whole,emit)
      }
      return
    }
    const im=ctx.getImageData(x,y,w,h),d=im.data,sys=box.kind==='system',n=w*h;
    const interior=new Uint8Array(n),ink=new Uint8Array(n);
    const pad=Math.max(2,Math.ceil(step*1.3));
    for(let p=0;p<n;p++){
      let i=x+p%w,j=y+(p/w|0),k=p*4;
      if(!contains(i,j)||!contains(i-pad,j)||!contains(i+pad,j)||!contains(i,j-pad)||!contains(i,j+pad))continue;
      if(sys&&(Math.abs(i-whole.x)>whole.w*.39||Math.abs(j-whole.y)>whole.h*.4))continue;
      interior[p]=1;
      let lum=(d[k]+2*d[k+1]+d[k+2])/4;
      if(sys?(lum<66&&Math.max(d[k],d[k+1],d[k+2])<106||Math.min(d[k],d[k+1],d[k+2])>210):lum<166)ink[p]=1
    }
    const grow=sys?Math.max(4,Math.round(whole.w*.015)):Math.max(2,Math.round(Math.min(w0,h0)*.006));
    const grown=Cleaner.expand(ink,w,h,grow,true);
    if(sys){
      // Span narrow gaps within letters and remove outline halos. Limit
      // expansion to the text zone, excluding the decorative frame.
      const gap=Math.max(2,Math.round(whole.w*.012));
      const solid=Cleaner.expand(Cleaner.expand(grown,w,h,gap,true),w,h,gap,false);
      if(emit)return emit(x,y,w,h,solid,interior);
      let alpha=new Uint8Array(n*4);
      for(let p=0;p<n;p++)if(solid[p]&&interior[p])alpha[p*4+3]=255;
      return Cleaner.repair(ctx,{getImageData:()=>({data:alpha})},{x,y,w,h},'all',0,0,'gradient')
    }
    if(emit)return emit(x,y,w,h,grown,interior);
    const halo=Cleaner.expand(ink,w,h,grow+10,true);
    for(let i=0;i<n;i++)if(interior[i]){
      let k=i*4;
      if(grown[i]||halo[i]&&Math.min(d[k],d[k+1],d[k+2])>210||box.kind==='narration'&&Math.min(d[k],d[k+1],d[k+2])>=248)d[k]=d[k+1]=d[k+2]=255
    }
    ctx.putImageData(im,x,y)
  }
  function scan(ctx,box,tol){
    const step=Math.max(1,Math.ceil(ctx.canvas.width/820)),height=Math.min(ctx.canvas.height,step*1800),top=box.y-box.h/2,bottom=top+box.h;
    const found=[];
    for(let y=top;y<bottom;y+=Math.max(1,height*.6)){
      const a=analyse(ctx,box.x,Math.min(y+height*.3,(y+bottom)/2),tol);
      for(const b of a.all){
        if(Math.abs(b.x-box.x)>box.w/2||Math.abs(b.y-box.y)>box.h/2||b.w*b.h<ctx.canvas.width**2*.0012)continue;
        // Reflections and gaps between hair strands can have a radiating
        // edge. Skip thin slivers during bulk scans, but allow a direct tap.
        if(b.kind==='thought'&&(!b.profile||b.profile.reduce((sum,n)=>sum+n,0)<45*41||
          (b.w>3*b.h&&b.h<ctx.canvas.width*.045)))continue;
        if(!found.some(v=>Math.hypot(b.x-v.x,b.y-v.y)<Math.min(b.w,b.h)*.22))found.push(b)
      }
      if(a.oy+a.height>=bottom-1)break
    }
    return found.filter(b=>!found.some(v=>v!==b&&v.w*v.h>1.8*b.w*b.h&&v.contains(b.x,b.y)))
  }
  return {find,scan,analyse,reset(){cache=null}}
})();
if(typeof module!=='undefined')module.exports=Balloons;
